package com.shubab.app

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class FollowTimelineTest {
    private val rate = 44100
    private val onset = rate / 10
    private val steps = List(16) { if (it == 0) 3 else 0 }

    private fun render(nextBeat: Double, bass: Boolean): FloatArray {
        val map = FollowMap(Array(4) { emptyList() }, doubleArrayOf(.1, nextBeat, 1.6), emptyList(), emptyList())
        val fx = RhythmSettings(bpm = 120, guide = map,
            bass = BassSettings(kind = BassKind.B808, custom = steps,
                mode = FollowMode.GRID, strength = if (bass) .7f else 0f),
            beat = BeatSettings(kickSteps = steps, snareSteps = List(16) { 0 }, hatSteps = List(16) { 0 },
                mode = FollowMode.GRID, strength = if (bass) 0f else .7f))
        val synth = RhythmSynth(rate)
        synth.configure(fx)
        return FloatArray(rate/4) { synth.sample(it, fx) }
    }

    @Test fun gridBassSoundDoesNotWarpWithBeatSpacing() {
        val faster = render(.48, true)
        assertTrue(faster.take(onset).all { it == 0f })
        assertTrue(faster.any { abs(it) > .01f })
        assertArrayEquals(faster, render(.78, true), 1e-6f)
    }

    @Test fun gridKickAttackAndDecayDoNotWarpWithBeatSpacing() {
        val faster = render(.48, false)
        assertTrue(faster.take(onset).all { it == 0f })
        assertTrue(faster.any { abs(it) > .01f })
        assertArrayEquals(faster, render(.78, false), 1e-6f)
    }

    @Test fun sourceCatchUpAndBackwardSeekSelectOneStrike() {
        val strikes = listOf(Strike(.10, .9f), Strike(.37, .8f), Strike(.64, .7f))
        val cursor = FollowCursor()
        assertNull(cursor.at(strikes,.099))
        assertSame(strikes[0],cursor.at(strikes,.1))
        assertSame(strikes[0],cursor.at(strikes,.2))
        assertSame(strikes[2],cursor.at(strikes,.7))
        assertSame(strikes[1],cursor.at(strikes,.4))
        assertNull(cursor.at(strikes,.08))
        assertSame(strikes[0],cursor.at(strikes,.1))
    }

    @Test fun pickupDoesNotBecomeDownbeatAndTailNeverKeepsClockRunning() {
        val map = FollowMap(Array(4) { emptyList() }, doubleArrayOf(.1,.6,1.24,1.86), emptyList(),emptyList(),1,4)
        val fx = RhythmSettings(bpm=120,guide=map,beat=BeatSettings(mode=FollowMode.GRID,
            strength=.8f,kickSteps=steps,snareSteps=List(16){0},hatSteps=List(16){0}))
        val synth=RhythmSynth(rate)
        synth.configure(fx)
        val data=FloatArray(rate*4){synth.sample(it,fx)}
        assertTrue(data.take((rate*.599).toInt()).all { it==0f })
        assertTrue(data.slice((rate*.602).toInt()..(rate*.68).toInt()).any { abs(it)>.01f })
        assertTrue(data.drop((rate*2.1).toInt()).all { it==0f })
        assertEquals(12,displayedBeatStep(fx,map,.1))
        assertEquals(0,displayedBeatStep(fx,map,.6))
        assertEquals(2,displayedBeatStep(fx,map,.94))
        assertEquals(-1,displayedBeatStep(fx,map,1.87))
    }

    @Test fun productionPcmAnalysisDoesNotCreateExtraTempoBeats() {
        val times = ArrayList<Double>()
        var current = .12
        repeat(30) { i -> times+=current; current += if(i<12) .5 else .625 }
        val input = FloatArray(((times.last()+.4)*rate).toInt())
        fun hit(time: Double, gain: Double) {
            val begin=(time*rate).toInt()
            for (i in 0 until (rate*.026).toInt()) {
                val t=i.toDouble()/rate
                input[begin+i] += (gain*kotlin.math.sin(2*Math.PI*123*t)*kotlin.math.exp(-t*130)).toFloat()
            }
        }
        times.forEachIndexed { i, t ->
            hit(t,if(i%4==1) .8 else .46)
            if(i<times.lastIndex) hit(t+.174,.12)
        }
        val source=AudioData(arrayOf(input),rate)
        val result = requireNotNull(TrackRhythmFeatures.analyze(source,120))
        assertTrue(result.varying)
        assertEquals(times.size,result.beats.size)
        times.zip(result.beats).forEach { (actual, found) -> assertEquals(actual,found,.011) }
    }

    @Test fun sourceReanalysisKeepsARejectedClockSeparateFromLegacyStandaloneAnalysis() {
        val silence=AudioData(arrayOf(FloatArray(rate*4)),rate)
        val song=MusicAnalysis.analyzeSource(silence,silence,hasRhythmSource=true)
        val solo=MusicAnalysis.analyzeSource(silence,silence,hasRhythmSource=false)
        assertTrue(song.rhythmClockAnalyzed)
        assertNull(song.rhythmPulse)
        assertFalse(solo.rhythmClockAnalyzed)
        assertEquals(solo.notes,song.notes)
        assertEquals(solo.chords,song.chords)
        assertFalse(MidiExportTiming.forSource(song).fromSource)
    }
}
