package com.shubab.app

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class SlowPhaseRecoveryTest {
    private val fps=100.0
    private fun signal(n:Int)=List(n){.004}.toMutableList()
    private fun beat(x:MutableList<Double>,at:Double,strength:Double) {
        val i=(fps*at).roundToInt()
        for(j in -2..2) if(i+j in x.indices) x[i+j]+=strength*(1-abs(j)/3.0)
    }

    @Test fun measuredSlowBeatPhaseDoesNotJumpToOffbeats() {
        val full=signal(9000);val body=signal(9000)
        val steps=100
        val times=ArrayList<Double>()
        var t=.30
        for(i in 0 until steps) {
            times+=t
            val dur=60/68.0
            val strength=if(i%4==0).70 else .42
            beat(full,t,strength)
            beat(body,t,strength)
            beat(full,t+dur*.53,.56)
            if(i%4 in 1..2){beat(full,t+dur*.71,.20);beat(body,t+dur*.71,.10)}
            t+=dur
        }
        val found=requireNotNull(SlowPhaseRecovery.recover(full,body.toDoubleArray(),fps,136){})
        assertTrue(found.bpm in 67..69)
        val misses=times.count { time-> found.beats.none{abs(it-time)<=.050} }
        println("independent onset fixture: ${times.size-misses}/${times.size} within 50ms; ${found.beats.size} returned")
        assertTrue("Missed $misses",misses<=7)
        assertTrue(found.beats.count{b->times.none{abs(it-b)<=.050}}<=6)
        assertNull(found.downbeatIndex)
        assertNull(found.beatsPerBar)
    }

    @Test fun noRhythmDoesNotCreateAClockFromTempoHint() {
        val random=Random(447)
        val full=signal(9500);val body=signal(9500)
        repeat(160) {
            val t=random.nextDouble(0.03,94.8)
            beat(full,t,.2+random.nextDouble()*.6)
            beat(body,t,.2+random.nextDouble()*.6)
        }
        assertNull(SlowPhaseRecovery.recover(full,body.toDoubleArray(),fps,136){})
        assertNull(SlowPhaseRecovery.recover(signal(9500),DoubleArray(9500),fps,136){})
    }

    @Test fun equallyStrongAlternatePhasesAreNotDeclaredSlow() {
        val full=signal(9100);val body=signal(9100)
        repeat(100){i-> for(half in 0..1) {
            val t=.20+(i+half*.5)*60/68
            beat(full,t,.65);beat(body,t,.65)
        }}
        assertNull(SlowPhaseRecovery.recover(full,body.toDoubleArray(),fps,136){})
        assertNull(SlowPhaseRecovery.recover(full,body.toDoubleArray(),fps,85){})
    }

    @Test fun quieterAlternatingSnareStillDefinesTheFastBeat() {
        val body=signal(6500)
        val slower=List(69){.24+it*(60/67.5)}
        for (t in slower) {
            beat(body,t,1.40)
            beat(body,t+60/135.0,.60)
            beat(body,t+30/135.0,.11)
        }
        val initial=RhythmPulse(slower,68,.84,4,0,false)
        val clock=RhythmPulseTracker.resolveHalfTime(initial,body.toDoubleArray(),fps)
        assertEquals(135,clock.bpm)
        assertEquals(137,clock.beats.size)
        assertTrue(clock.beats.withIndex().all{(i,t)->abs(t-(.24+i*60/135.0))<.025})
    }
}
