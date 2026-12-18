package com.shubab.app

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class VocalMuffleTest {
    private val rate = 24000
    private val frames = 2*rate
    private fun voice() = AudioData(arrayOf(FloatArray(frames) {
        (.22*sin(2*PI*180*it/rate) + .17*sin(2*PI*6000*it/rate)).toFloat()
    }),rate)
    private fun fx(warm: VocalMuffleSettings) = Fx(bypass=true,backing=1f,post=PostSettings(
        muffle=warm,target=FxTarget.BACKING,
    ))
    private fun render(v:AudioData,b:AudioData?,fx:Fx,step:Int=512,reference:Boolean=false):FloatArray {
        val dsp=LiveDsp(v,b)
        val out=FloatArray(dsp.frames*dsp.channels)
        val temp=FloatArray(step*dsp.channels)
        for(i in 0 until dsp.frames step step) {
            val count=minOf(step,dsp.frames-i)
            dsp.floatBlock(i,count,fx,temp,reference)
            temp.copyInto(out,i*dsp.channels,0,count*dsp.channels)
        }
        return out
    }

    private fun amplitude(data:FloatArray,hz:Int,first:Int,last:Int):Double {
        var x=0.0; var y=0.0
        for(i in first until last) {
            val t=2*PI*hz*i/rate
            x+=data[i]*sin(t)
            y+=data[i]*cos(t)
        }
        return 2*hypot(x,y)/(last-first)
    }

    @Test fun wholeSongSoftensUpperVocalSpectrumWithoutLosingItsPitchOrBody() {
        val v=voice()
        val dry=render(v,null,fx(VocalMuffleSettings()))
        val medium=render(v,null,fx(VocalMuffleSettings(enabled=true)))
        val dark=render(v,null,fx(VocalMuffleSettings(enabled=true,amount=1f)))
        fun at(samples:FloatArray,f:Int)=amplitude(samples,f,rate/2,rate*3/2)
        assertTrue(at(dark,180) >= .88*at(dry,180))
        assertTrue(at(dark,6000) < .11*at(dry,6000))
        assertTrue(at(dark,6000) < at(medium,6000) && at(medium,6000)<at(dry,6000))
        val zero=render(v,null,fx(VocalMuffleSettings(enabled=true,amount=0f)))
        assertArrayEquals(dry,zero,0f)
    }

    @Test fun fivePositionsProgressivelyDarkenTheSameVoice() {
        val v=voice()
        val ratios=(0..4).map { mark ->
            val samples=render(v,null,fx(VocalMuffleSettings(enabled=true,amount=mark/4f)))
            amplitude(samples,6000,rate/2,rate*3/2) /
                amplitude(samples,180,rate/2,rate*3/2)
        }
        assertTrue(ratios.zipWithNext().all { (less,more) -> less > more })
        assertTrue(ratios[2] < ratios[0]*.25)
        assertTrue(ratios[4] < ratios[2]*.10)
    }

    @Test fun bothTakeLayersStayDarkWhenTheEffectsOverlap() {
        val v=voice()
        val dark=fx(VocalMuffleSettings(enabled=true,amount=1f))
        val overdub=VocalDoubleSettings(enabled=true,amount=1f)
        val combined=render(v,null,dark.copy(post=dark.post.copy(doubleTrack=overdub)))
        val doubled=render(v,null,fx(VocalMuffleSettings()).let { it.copy(post=it.post.copy(doubleTrack=overdub)) })
        val muffled=render(v,null,dark)
        assertTrue(amplitude(combined,6000,rate/2,rate*3/2) < .04*amplitude(doubled,6000,rate/2,rate*3/2))
        assertTrue((rate/2 until rate*3/2).count { abs(combined[it]-muffled[it])>.02f } > rate/8)
    }

    @Test fun bridgeUsesAbsoluteSourceTimeAndSoftEdgesAcrossVaryingBlockSizes() {
        val v=voice()
        val dry=render(v,null,fx(VocalMuffleSettings()))
        val warm=VocalMuffleSettings(enabled=true,amount=1f,sectionOnly=true,startSeconds=.5,endSeconds=1.5)
        val bridge=render(v,null,fx(warm))
        assertArrayEquals(bridge,render(v,null,fx(warm),step=237),0f)
        val start=rate/2
        val end=rate*3/2
        assertArrayEquals(dry.copyOfRange(0,start+1),bridge.copyOfRange(0,start+1),0f)
        assertArrayEquals(dry.copyOfRange(end,frames),bridge.copyOfRange(end,frames),0f)
        assertTrue(abs(dry[start+1]-bridge[start+1]) < .00005f)
        assertTrue(abs(dry[end-1]-bridge[end-1]) < .00005f)
        assertTrue(amplitude(bridge,6000,rate*3/4,rate*5/4) < .11*amplitude(dry,6000,rate*3/4,rate*5/4))
        val invalid=listOf(warm.copy(startSeconds=null),warm.copy(endSeconds=null),
            warm.copy(startSeconds=1.5),warm.copy(startSeconds=Double.NaN),warm.copy(startSeconds=-1.0))
        for(p in invalid) assertArrayEquals(dry,render(v,null,fx(p)),0f)
    }

    @Test fun isolatedOnlyAndOfflineExportMatchLiveWithOrWithoutBacking() {
        val v=voice()
        val b=AudioData(arrayOf(FloatArray(frames) { (.12*cos(2*PI*4500*it/rate)).toFloat() }),rate)
        val p=fx(VocalMuffleSettings(enabled=true,amount=.9f,sectionOnly=true,startSeconds=.23,endSeconds=1.1))
        val dry=render(v,b,fx(VocalMuffleSettings()))
        val wet=render(v,b,p)
        val foreground=render(v,null,p)
        val normalVocal=render(v,null,p.copy(wholeMixInput=true))
        assertArrayEquals(v.samples[0].let { a -> FloatArray(v.frames) { a[it] } },normalVocal,0f)
        assertArrayEquals(dry,render(v,b,p,reference=true),1e-6f)
        assertArrayEquals(dry,render(v,b,p.copy(post=p.post.copy(wet=0f))),0f)
        for(i in wet.indices) assertEquals(foreground[i]+b.samples[0][i],wet[i],1e-6f)
        fun export(spec:ExportSpec):FloatArray {
            val result=FloatArray(frames)
            var pointer=0
            MixRender(v,b,p,spec).blocks({}) { block,n ->
                block.copyInto(result,pointer,0,n)
                pointer+=n
            }
            assertEquals(frames,pointer)
            return result
        }
        assertArrayEquals(wet,export(ExportSpec()),0f)
        assertArrayEquals(foreground,export(ExportSpec(vocalOnly=true)),0f)
        assertArrayEquals(FloatArray(b.frames) { b.samples[0][it] },export(ExportSpec(backingOnly=true)),0f)
        assertArrayEquals(normalVocal,export(ExportSpec(vocalOnly=true,originalStem=true)),0f)
    }
}
