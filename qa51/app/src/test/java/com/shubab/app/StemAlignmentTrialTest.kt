package com.shubab.app

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*
import kotlin.random.Random

class StemAlignmentTrialTest {
    private val rate=16000
    private fun track(seed:Int)=FloatArray(rate*16).also{a->
        val rng=Random(seed)
        for(i in a.indices) {
            val step=(i/rate.toDouble()*3.15)
            val position=step-floor(step)
            a[i]=(rng.nextFloat()-.5f)*exp(-position*12).toFloat()
        }
    }
    private fun audio(x:FloatArray)=AudioData(arrayOf(x),rate)

    @Test fun recognisesSameWaveformInOtherMusicAndRejectsShiftDriftAndDifferentSong() {
        val aligned=track(23)
        val mix=FloatArray(aligned.size){i->.47f*aligned[i]+.08f*sin(i*.063).toFloat()}
        val source=audio(mix)
        fun assess(a:FloatArray)=StemAlignmentTrial.assess(source,audio(a))
        val delayed=FloatArray(mix.size){aligned.getOrElse(it-rate/5){0f}}
        val drifting=FloatArray(mix.size){aligned.getOrElse((it*1.008).toInt()){0f}}
        assertEquals(StemAlignmentTrial.Verdict.ALIGNED,assess(aligned))
        assertEquals(StemAlignmentTrial.Verdict.OFFSET_OR_DRIFT,assess(delayed))
        assertNotEquals(StemAlignmentTrial.Verdict.ALIGNED,assess(drifting))
        assertEquals(StemAlignmentTrial.Verdict.INCONCLUSIVE,assess(track(98)))
        assertEquals(StemAlignmentTrial.Verdict.INCONCLUSIVE,assess(FloatArray(mix.size)))
    }

    @Test fun doesNotAssertAlignmentForIdenticalRepeatedMaterialWithEquivalentOffsets() {
        val loop=FloatArray(rate/3){i->(sin(i*.16)*exp(-i*.001)).toFloat()}
        val repeated=FloatArray(rate*16){loop[it%loop.size]}
        assertEquals(StemAlignmentTrial.Verdict.INCONCLUSIVE,
            StemAlignmentTrial.assess(audio(repeated),audio(repeated)))
    }

    @Test fun retainsOriginalWhenTheActualDrumStemChangesTempo() {
        var cursor=.027
        val changing=RhythmPulse(List(64){i->
            cursor.also {cursor+=if(i<32) .4 else .368}
        },150,.89,4,0,true)
        val draft=changing.copy(beats=changing.beats.mapIndexed{i,t->if(i>=33)t+.185 else t})
        assertSame(draft,AlignedStemClockTrial.resolve(draft,changing))
    }
}
