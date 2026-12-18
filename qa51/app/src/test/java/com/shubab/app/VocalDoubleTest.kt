package com.shubab.app

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class VocalDoubleTest {
    private val rate=24000
    private val frames=rate*2
    private val voice=FloatArray(frames) {
        (.30*sin(2*PI*191*it/rate)+.17*sin(2*PI*629*it/rate)+.09*sin(2*PI*2751*it/rate)).toFloat()
    }

    private fun settings(p:VocalDoubleSettings,wet:Float=1f,muffle:VocalMuffleSettings=VocalMuffleSettings()) =
        Fx(bypass=true,backing=1f,post=PostSettings(target=FxTarget.BACKING,wet=wet,doubleTrack=p,muffle=muffle))
    private fun render(v:AudioData,b:AudioData?,settings:Fx,step:Int=512):FloatArray {
        val dsp=LiveDsp(v,b)
        val temp=FloatArray(step*dsp.channels)
        val result=FloatArray(dsp.frames*dsp.channels)
        for(i in 0 until dsp.frames step step) {
            val n=minOf(dsp.frames-i,step)
            dsp.floatBlock(i,n,settings,temp)
            temp.copyInto(result,i*dsp.channels,0,n*dsp.channels)
        }
        return result
    }

    @Test fun stereoDoubleKeepsLeadAndDoesNotCreatePeaksOrAChangeInOriginalMix() {
        val input=AudioData(arrayOf(voice,voice.copyOf()),rate)
        val state=VocalDoubleSettings(enabled=true,amount=1f)
        val f=settings(state)
        val dry=render(input,null,settings(VocalDoubleSettings()))
        val dual=render(input,null,f)
        val half=render(input,null,settings(state,wet=.5f))
        assertTrue(dual.all { it.isFinite() && abs(it)<=.561f })
        assertTrue(dual.indices.count { abs(dual[it]-dry[it])>.02f }>rate)
        assertTrue((0 until frames).count { abs(dual[it*2]-dual[it*2+1])>.015f }>rate/2)
        assertTrue(dual.indices.all { abs(half[it]-(dual[it]+dry[it])*.5f)<2e-7f })
        assertArrayEquals(dual,render(input,null,f,step=237),0f)
        assertArrayEquals(dry,render(input,null,f.copy(wholeMixInput=true)),0f)
        assertArrayEquals(dry,render(input,null,settings(state,wet=0f)),0f)
        assertArrayEquals(dry,render(input,null,settings(state.copy(amount=0f))),0f)
    }

    @Test fun fivePositionsIncreaseStereoSeparationWithoutRepeatedEchoes() {
        val dry=AudioData(arrayOf(voice,voice.copyOf()),rate)
        val spread=(0..4).map { mark ->
            val stereo=render(dry,null,settings(VocalDoubleSettings(enabled=true,amount=mark/4f)))
            val sum=(rate/2 until rate*3/2).sumOf { i ->
                val side=(stereo[2*i]-stereo[2*i+1]).toDouble()
                side*side
            }
            sqrt(sum/rate)
        }
        assertEquals(0.0,spread.first(),0.0)
        assertTrue(spread.zipWithNext().all { (less,more) -> less < more })
        assertTrue(spread.last() > spread[2]*1.6)
        val impulseIndex=rate/4
        val impulse=FloatArray(frames).also { it[impulseIndex]=.5f }
        val doubled=render(AudioData(arrayOf(impulse),rate),null,
            settings(VocalDoubleSettings(enabled=true,amount=1f)))
        assertTrue((impulseIndex+rate/100 until impulseIndex+rate/16).maxOf { abs(doubled[it]) }>.03f)
        assertTrue((impulseIndex+rate/14 until frames).all { abs(doubled[it])<1e-7f })
    }

    @Test fun doubleCanBeUsedOnlyOnABridgeWithOrWithoutMuffling() {
        val input=AudioData(arrayOf(voice),rate)
        val p=VocalDoubleSettings(enabled=true,amount=1f,sectionOnly=true,startSeconds=.5,endSeconds=1.5)
        val muffle=VocalMuffleSettings(enabled=true,amount=.55f)
        val base=render(input,null,settings(p.copy(enabled=false),muffle=muffle))
        val both=render(input,null,settings(p,muffle=muffle))
        val sectionStart=rate/2
        val sectionEnd=3*rate/2
        assertArrayEquals(base.copyOfRange(0,sectionStart+1),both.copyOfRange(0,sectionStart+1),0f)
        assertArrayEquals(base.copyOfRange(sectionEnd,frames),both.copyOfRange(sectionEnd,frames),0f)
        assertTrue(abs(both[sectionStart+1]-base[sectionStart+1])<.00001f)
        assertTrue(abs(both[sectionEnd-1]-base[sectionEnd-1])<.00002f)
        assertTrue((rate*3/4 until rate*5/4).count { abs(both[it]-base[it])>.015f }>rate/8)
        for(bad in listOf(p.copy(startSeconds=null),p.copy(endSeconds=.3),p.copy(endSeconds=Double.NaN))) {
            assertArrayEquals(base,render(input,null,settings(bad,muffle=muffle)),0f)
        }
    }

    @Test fun doubleUsesTheSameSourceTimeInLiveAndExportAndNeverTouchesTheAccompaniment() {
        val v=AudioData(arrayOf(voice),rate)
        val backing=FloatArray(frames) { (.11*cos(2*PI*4520*it/rate)).toFloat() }
        val b=AudioData(arrayOf(backing),rate)
        val fx=settings(VocalDoubleSettings(enabled=true,amount=.65f,sectionOnly=true,startSeconds=.29,endSeconds=1.39))
        val mix=render(v,b,fx)
        val lead=render(v,null,fx)
        for(i in mix.indices) assertEquals(lead[i]+backing[i],mix[i],1e-6f)
        fun export(spec:ExportSpec):FloatArray {
            val out=FloatArray(frames)
            var offset=0
            MixRender(v,b,fx,spec).blocks({}) { block,n ->
                block.copyInto(out,offset,0,n)
                offset+=n
            }
            assertEquals(frames,offset)
            return out
        }
        assertArrayEquals(mix,export(ExportSpec()),0f)
        assertArrayEquals(lead,export(ExportSpec(vocalOnly=true)),0f)
        assertArrayEquals(backing,export(ExportSpec(backingOnly=true)),0f)
        assertArrayEquals(voice,export(ExportSpec(vocalOnly=true,originalStem=true)),0f)
    }
}
