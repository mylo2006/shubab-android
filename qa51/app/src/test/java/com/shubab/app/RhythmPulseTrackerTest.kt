package com.shubab.app

import kotlin.math.abs
import kotlin.math.roundToInt
import org.junit.Assert.*
import org.junit.Test

class RhythmPulseTrackerTest {
    private fun flux(times: List<Double>, strong: (Int) -> Boolean, end: Double = times.last()+.3,
        offbeats:List<Double> = emptyList(), fps:Double=50.0): List<Double> {
        val input=MutableList((end*fps).roundToInt()+1){0.0}
        times.forEachIndexed{i,t->input[(t*fps).roundToInt()]=if(strong(i)) 4.0 else 1.0}
        offbeats.forEach{t->input[(t*fps).roundToInt()]=.38}
        return input
    }
    private fun assertMatched(expected:List<Double>, matched:List<Double>, tolerance:Double) {
        assertEquals(expected.size,matched.size)
        for(i in expected.indices) assertTrue("beat "+i+": "+matched[i]+" vs "+expected[i],
            abs(expected[i]-matched[i])<=tolerance)
    }

    @Test fun pickupIsNotFirstDownbeat() {
        val times=List(25){.12+it*.5}
        val result=RhythmPulseTracker.track(flux(times,{(it-1)%4==0}),50.0,120)!!
        assertMatched(times,result.beats,.012)
        assertEquals(120,result.bpm)
        assertEquals(4,result.beatsPerBar)
        assertEquals(1,result.downbeatIndex)
        assertFalse(result.varying)
    }

    @Test fun keepsRealAnchorsAcrossFasterAndSlowerPhrases() {
        val points=List(30){ .12+minOf(it,12)*.5+maxOf(0,it-12)*.625 }
        val result=RhythmPulseTracker.track(flux(points,{it%4==0}),50.0,120)!!
        assertMatched(points,result.beats,.013)
        assertTrue(result.varying)
        assertTrue(result.bpm in 95..100)
    }

    @Test fun weakerSyncopationsAreNotClockAnchors() {
        val points=List(21){.22+it*.50}
        val off=points.dropLast(1).mapIndexed{i,t->t+if(i%2==0) .32 else .18}
        val result=RhythmPulseTracker.track(flux(points,{false},offbeats=off),50.0,120)!!
        assertMatched(points,result.beats,.012)
        assertNull(result.beatsPerBar)
        assertNull(result.downbeatIndex)
    }

    @Test fun silenceAndSparsePicksDoNotFabricateABeatMap() {
        assertNull(RhythmPulseTracker.track(List(400){0.0},50.0,120))
        val points=listOf(.25,.58,2.87,4.03,8.41)
        assertNull(RhythmPulseTracker.track(flux(points,{false}),50.0,null))
    }
}
