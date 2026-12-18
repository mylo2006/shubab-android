package com.shubab.app

import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class OriginalRhythmTest {
    private val rate = 44100
    private fun map(bass:List<Strike> = emptyList(), kick:List<Strike> = emptyList(),
        snare:List<Strike> = emptyList(), hat:List<Strike> = emptyList()) =
        FollowMap(arrayOf(bass,kick,snare,hat),doubleArrayOf(),emptyList(),kick)
    private fun amplitude(s:Samples,hz:Double,a:Double,b:Double):Double {
        val start=(rate*a).roundToInt()
        val end=(rate*b).roundToInt()
        var sin=0.0;var cos=0.0
        for(i in start until end) {
            val phase=2*PI*hz*i/rate
            sin+=s[i]*kotlin.math.sin(phase)
            cos+=s[i]*kotlin.math.cos(phase)
        }
        return 2*hypot(sin,cos)/(end-start)
    }
    private fun rms(s:Samples,a:Double,b:Double):Double {
        val start=(rate*a).roundToInt()
        val end=(rate*b).roundToInt()
        return sqrt((start until end).sumOf { s[it]*s[it].toDouble() } / (end-start))
    }

    @Test fun bassPreservesAlignedFundamentalButNotUnrelatedLowPartOrOutsideNote() {
        val hz=noteFrequency(40)
        val interference=126.0
        val samples=FloatArray(rate) { i ->
            (.21*sin(2*PI*hz*i/rate)+.11*sin(4*PI*hz*i/rate)+.16*sin(2*PI*interference*i/rate)).toFloat()
        }
        val audio=AudioData(arrayOf(samples, FloatArray(rate){-samples[it]*.6f}),rate)
        val out=OriginalRhythm.extract(audio,map(bass=listOf(Strike(.25,1f,40,.5))),null,true)
        assertEquals(audio.frames,out.frames)
        assertEquals(2,out.channels)
        assertTrue(amplitude(out.samples[0],hz,.32,.69)>.133)
        assertTrue(amplitude(out.samples[0],interference,.32,.69)<.010)
        assertTrue(rms(out.samples[0],.00,.16)<1e-6)
        assertTrue(rms(out.samples[0],.85,.97)<1e-6)
        for(i in 0 until rate step 77) assertEquals(-out.samples[0][i]*.6,out.samples[1][i].toDouble(),1e-6)
    }

    @Test fun drumRejectsStationaryToneEvenAtHitAndKeepsActualTransient() {
        val bed=FloatArray(rate) { i -> (.12*sin(2*PI*985*i/rate)).toFloat() }
        val random=java.util.Random(12)
        val hitBed=FloatArray(rate) { i ->
            val t=i.toDouble()/rate-.4
            bed[i]+(if(t in 0.0..0.13) (2*random.nextDouble()-1)*.45*exp(-t/.030) else 0.0).toFloat()
        }
        val guide = map(snare=listOf(Strike(.4,1f)))
        val steady=OriginalRhythm.extract(AudioData(arrayOf(bed),rate),guide,null,false).samples[0]
        val transient=OriginalRhythm.extract(AudioData(arrayOf(hitBed),rate),guide,null,false).samples[0]
        assertTrue(rms(steady,.40,.44)<.004)
        assertTrue(rms(transient,.40,.44)>.030)
        assertTrue(rms(transient,.05,.30)<1e-6)
        assertTrue(rms(transient,.63,.91)<1e-6)
        assertTrue(rms(transient,.40,.44) > rms(transient,.45,.49)*2)
    }

    @Test fun cancellableWithoutAllocatingSilentMissingLane() {
        var checks=0
        val audio=AudioData(arrayOf(FloatArray(rate)),rate)
        val silent=OriginalRhythm.extract(audio,map(),null,true){checks++}
        assertEquals(audio.frames,silent.frames)
        assertEquals(0f,silent.samples[0][rate-1])
        assertEquals(1,checks)
        assertThrows(IllegalStateException::class.java) {
            OriginalRhythm.extract(audio,map(kick=listOf(Strike(.2,1f))),null,false) {
                check(++checks<4)
            }
        }
    }
}
