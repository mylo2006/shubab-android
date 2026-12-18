package com.shubab.app

import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class NaturalKickPreviewTest {
    private val rate=44100
    private fun map(vararg strikes:Strike)=FollowMap(
        arrayOf(emptyList(),strikes.toList(),emptyList(),emptyList()),doubleArrayOf(),emptyList(),emptyList())
    private fun asset(name:String)=File("src/main/assets",name).inputStream()
    private fun wav(audio:AudioData):AudioData {
        val out=ByteArrayOutputStream()
        encodeMix(out,audio,null,Fx(bypass=true),ExportSpec(ExportFormat.WAV32_FLOAT,audio.sampleRate)){}
        return out.toByteArray().inputStream().use{WavAudio.read(it)}
    }

    @Test fun boundedPlannerAccountsForStereoOverlapAndHotDry() {
        val events=listOf(KickPeakEvent(0,2),KickPeakEvent(1,2),KickPeakEvent(3,1))
        val plan=EventPeakPlanner.build(events,2,.96,3,32,
            base={t,c->when{ t==3L->1.01; c==0->.2; else->-.2}},
            delta={_,_,c->if(c==0) .6 else -.6})!!
        assertEquals(1.0,plan[0],1e-10)
        assertEquals(.16/.6,plan[1],1e-9)
        assertEquals(0.0,plan[2],0.0)
        assertNull(EventPeakPlanner.build(events,2,.96,3,10,{_,_->.2},{_,_,_->.6}))
        assertNull(EventPeakPlanner.build(events.reversed(),2,.96,3,32,{_,_->.2},{_,_,_->.6}))
    }

    @Test fun previewKeepsExactOriginalAndKickTimingWithoutOversOnBothChannels() {
        val size=rate
        val data=Array(2) { ch -> FloatArray(size){ i ->
            .976f*sin(2*PI*i*(if(ch==0) 49 else 74)/rate).toFloat()
        } }
        val source=AudioData(data,rate)
        val guide=map(Strike(.12,.99f),Strike(.22,.92f),Strike(.56,.62f))
        val dry=NaturalKickPreview.prepare(source,guide,0,false,{error("dry preview does not open samples")})
        val wet=NaturalKickPreview.prepare(source,guide,0,true,::asset)
        assertEquals(3,wet.hitCount)
        assertTrue(wet.reducedHits>=1)
        assertEquals(size,wet.audio.frames)
        val savedDry=wav(dry.audio)
        val savedWet=wav(wet.audio)
        var differs=0
        for(ch in 0..1) for(i in 0 until size){
            val expected=.976f*sin(2*PI*i*(if(ch==0)49 else 74)/rate).toFloat()
            assertEquals(expected,data[ch][i],0f)
            assertEquals(expected,dry.audio.samples[ch][i],0f)
            assertEquals(expected,savedDry.samples[ch][i],1e-7f)
            val actual=wet.audio.samples[ch][i]
            assertTrue(actual.isFinite() && abs(actual)<=max(.9880001f,abs(expected)))
            assertEquals(actual,savedWet.samples[ch][i],1e-7f)
            if(i<(.12*rate).toInt()) assertEquals(expected,actual,0f)
            if(abs(expected-actual)>1e-5f) differs++
        }
        assertTrue(differs>500)
        val second=NaturalKickPreview.prepare(source,guide,0,true,::asset).audio
        for(ch in 0..1) for(i in size-1 downTo 0) assertEquals(wet.audio.samples[ch][i],second.samples[ch][i],0f)
    }

    @Test fun optionalPreviewDoesNotClaimUnsupportedOrMissingAnalysis() {
        val rate=48000
        val src=AudioData(arrayOf(FloatArray(rate)),rate)
        assertFalse(NaturalKickPreview.supports(AudioData(arrayOf(FloatArray(2)),32000)))
        assertThrows(IllegalArgumentException::class.java){
            NaturalKickPreview.prepare(src,map(),0,true,::asset)
        }
        val late=AudioData(arrayOf(FloatArray(rate*10)),rate)
        val lateGuide=map(Strike(2.5,.91f))
        assertEquals(rate*7/4,NaturalKickPreview.comparisonStart(late,lateGuide))
        val compared=NaturalKickPreview.prepare(late,lateGuide,rate*2,true,::asset).audio
        assertEquals(rate*NaturalKickPreview.SECONDS,compared.frames)
        assertTrue((rate/2 until rate*3/4).any{abs(compared.samples[0][it])>.01f})
        assertTrue((0 until rate/2).all{compared.samples[0][it]==0f})
    }
}
