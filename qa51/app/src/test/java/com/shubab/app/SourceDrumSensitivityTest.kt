package com.shubab.app
import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class SourceDrumSensitivityTest {
    private val rate=44100
    private fun guide(lane:Int, events: List<Strike>) =
        FollowMap(Array(4) { if(it==lane) events else emptyList() }, doubleArrayOf(), emptyList(), emptyList())
    private fun set(lane:Int, events:List<Strike>, threshold:Float) =
        RhythmSettings(guide=guide(lane,events),beat=BeatSettings(strength=.5f,mode=FollowMode.SOURCE,
            kick=if(lane==1) 1f else 0f,snare=if(lane==2) 1f else 0f,hat=if(lane==3) 1f else 0f,
            bus=InstrumentFx(sensitivity=threshold)))
    private fun render(fx:RhythmSettings,start:Int=0):FloatArray {
        val synth=RhythmSynth(rate)
        synth.configure(fx)
        return FloatArray(rate/2) { i->synth.sample(i+start,fx) }
    }

    @Test fun rejectedHitDoesNotChokeAnEarlierAudibleHit() {
        for(lane in 1..3) {
            val loud=Strike(.10,.9f)
            val weak=Strike(.14,.15f)
            val kept=Strike(.32,.8f)
            val control=set(lane,listOf(loud,kept),.55f)
            val probe=set(lane,listOf(loud,weak,kept),.55f)
            for(start in listOf(0,(rate*.143).roundToInt())) {
                val x=render(control,start)
                assertTrue(x.any { abs(it)>.001f })
                assertArrayEquals("lane $lane at $start",x,render(probe,start),0f)
            }
            assertTrue("weak event should be available at zero threshold",
                !render(control).contentEquals(render(set(lane,listOf(loud,weak,kept),0f))))
        }
    }
}
