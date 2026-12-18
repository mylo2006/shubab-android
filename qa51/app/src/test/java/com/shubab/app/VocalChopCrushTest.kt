package com.shubab.app

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class VocalChopCrushTest {
    private val rate=8000
    private val frames=12000

    @Test fun chopFollowsBeatPhaseAndDivisionWithRampedEdges() {
        val p=PostSettings(chopOn=true,chop=1f,chopDivision=2,chopGate=.40f)
        val dsp=VocalPost(rate,2)
        dsp.configureChopTiming(120,.11)
        val phase=880 // eighth-note cycle starts .11 s into source
        val out=FloatArray(frames)
        for(i in out.indices) {
            out[i]=dsp.chopAndCrush(.6f,i,0,p)
            assertEquals(out[i],dsp.chopAndCrush(.6f,i,1,p),.0000001f)
        }
        for (i in 0..3) {
            val beat=phase+i*2000
            assertEquals(.6f,out[beat+220],.001f)
            assertTrue(out[beat+960]<.0001f)
        }
        assertTrue(((1 until out.size).maxOf { abs(out[it]-out[it-1]) }) < .04f)
        val four=VocalPost(rate,1).also { it.configureChopTiming(120,.11) }
        val alt=FloatArray(frames) { four.chopAndCrush(.6f,it,0,p.copy(chopDivision=4)) }
        assertTrue(out[phase+1160] < .001f)
        assertEquals(.6f,alt[phase+1160],.001f)
        val seek=VocalPost(rate,1).also { it.configureChopTiming(120,.11) }
        assertEquals(.6f,seek.chopAndCrush(.6f,phase+220,0,p),.001f)
        assertEquals(0f,seek.chopAndCrush(.6f,phase+960,0,p),.001f)
    }

    @Test fun crusherUsesBothQuantizationAndSampleHold() {
        val input=FloatArray(2048) { (.71*sin(2*PI*it/71)).toFloat() }
        val fx=VocalCrush(rate,1)
        val raw=FloatArray(input.size) { fx.sample(input[it],it,0,true,1f,4,6) }
        assertTrue(raw.all { it.isFinite() && abs(it) <= 1f })
        assertTrue(raw.indices.filter { it % 6 != 0 }.all { raw[it]==raw[it-1] })
        assertTrue(raw.all { abs(it*7-(it*7).roundToInt()) < .00001f })
        assertTrue(raw.indices.count { abs(raw[it]-input[it])>.025f }>1000)
        val dry=VocalCrush(rate,1)
        assertArrayEquals(input,FloatArray(input.size) { dry.sample(input[it],it,0,false,1f,4,6) },0f)
    }

    @Test fun dedicatedEffectsIgnoreGeneralTargetAndNeverTouchCompleteMixOrBacking() {
        val input=FloatArray(frames){ (.3*sin(2*PI*it/63)).toFloat() }
        val behind=FloatArray(frames){ (.16*cos(2*PI*it/127)).toFloat() }
        val song=AudioData(arrayOf(input),rate)
        val bed=AudioData(arrayOf(behind),rate)
        val p=PostSettings(chopOn=true,chop=.85f,chopDivision=4,chopGate=.51f,
            crushOn=true,crush=.77f,crushBits=5,crushHold=7,target=FxTarget.BACKING)
        val fx=Fx(bypass=true,vocal=1f,backing=1f,post=p,rhythm=RhythmSettings(bpm=137,startSeconds=.114))
        fun live(f:Fx, accompaniment:AudioData?=null, reference:Boolean=false):FloatArray {
            val dsp=LiveDsp(song,accompaniment)
            val out=FloatArray(frames)
            val buffer=FloatArray(512)
            for(frame in 0 until frames step 512) {
                val n=minOf(512,frames-frame)
                dsp.floatBlock(frame,n,f,buffer,reference)
                buffer.copyInto(out,frame,0,n)
            }
            return out
        }
        val dry=live(fx.copy(post=PostSettings()),bed)
        val wet=live(fx,bed)
        val foreground=live(fx)
        assertTrue(wet.indices.count { abs(wet[it]-dry[it])>.03f }>2000)
        for(i in wet.indices) assertEquals(foreground[i]+behind[i],wet[i],1e-6f)
        assertArrayEquals(dry,live(fx,bed,true),1e-6f)
        assertArrayEquals(input,live(fx.copy(wholeMixInput=true)),0f)
        val mixed=mutableListOf<Float>()
        MixRender(song,bed,fx,ExportSpec()).blocks({}) { samples,size ->
            repeat(size){ mixed+=samples[it] }
        }
        assertArrayEquals(wet,mixed.toFloatArray(),0f)
        val exportedVocal=mutableListOf<Float>()
        MixRender(song,bed,fx,ExportSpec(vocalOnly=true)).blocks({}) { samples,size ->
            repeat(size){ exportedVocal+=samples[it] }
        }
        assertArrayEquals(foreground,exportedVocal.toFloatArray(),0f)
        val exportedBacking=mutableListOf<Float>()
        MixRender(song,bed,fx,ExportSpec(backingOnly=true)).blocks({}) { samples,size ->
            repeat(size){ exportedBacking+=samples[it] }
        }
        assertArrayEquals(behind,exportedBacking.toFloatArray(),0f)
        assertEquals(p,Presets.decode(Presets.encode(fx)).post)
    }
}
