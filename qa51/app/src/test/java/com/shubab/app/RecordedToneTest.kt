package com.shubab.app

import java.io.File
import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class RecordedToneTest {
    private fun kit(): RecordedKit {
        RecordedKit.prepare { File("src/main/assets",it).inputStream() }
        return requireNotNull(RecordedKit.active)
    }
    private fun rms(x: FloatArray): Double = sqrt(x.sumOf { it.toDouble()*it } / x.size)
    private fun correlation(a: FloatArray, b: FloatArray): Double =
        a.indices.sumOf { a[it].toDouble()*b[it] } / (rms(a)*rms(b)*a.size)
    private fun bassFraction(x: FloatArray, limit: Double): Double {
        val a = (1-exp(-2*PI*limit/44100)).toFloat()
        var low = 0f
        return rms(FloatArray(x.size) { i -> low += a*(x[i]-low); low }) / rms(x)
    }

    @Test fun playingSoftChangesRecordedTimbreAtEqualRms() {
        val bank=kit()
        val style=DrumCharacter.of(BeatPattern.ROCK)
        for (lane in 0..2) {
            val ghost=FloatArray(3800) { bank.drumSample(lane,style,.33f,it.toDouble()) }
            val hard=FloatArray(3800) { bank.drumSample(lane,style,1f,it.toDouble()) }
            assertTrue(rms(ghost)>.008 && rms(hard)>.008)
            assertTrue("lane=$lane corr=${correlation(ghost,hard)}",
                abs(correlation(ghost,hard))<.97)
        }
    }

    @Test fun deepKickHasMoreBodyAndNaturalCymbalTailsRemain() {
        val bank=kit()
        val deep=DrumCharacter.of(BeatPattern.HOUSE)
        val rock=DrumCharacter.of(BeatPattern.ROCK)
        val jazz=DrumCharacter.of(BeatPattern.JAZZ)
        fun render(style: DrumCharacter,lane: Int,start:Int=0) =
            FloatArray(8820) { bank.drumSample(lane,style,1f,(it+start).toDouble()) }
        assertTrue(bassFraction(render(deep,0),115.0)>bassFraction(render(rock,0),115.0))
        assertTrue(rms(render(rock,1,1800))>.023)
        assertTrue(rms(render(rock,2,1550))>.02)
        assertTrue(rms(render(jazz,2,10000))>rms(render(rock,2,10000))+.001)
    }

    @Test fun bassSupportRetainsAttackAndPreservesPitch() {
        val bank=kit()
        val note=36
        val recorded=bank.bass(bank.root(note,false),false)
        val pos=180
        assertEquals(RecordedKit.at(recorded,pos.toDouble()),
            bank.playBass(recorded,pos.toDouble(),pos/44100.0,false,1f), 1e-7f)
        val late=FloatArray(8820) { i -> val j=i+35280; bank.playBass(recorded,j.toDouble(),j/44100.0,false,.78f) }
        val unsupported=recorded.copyOfRange(35280,44100)
        fun frequency(x: FloatArray): Int {
            val w = DoubleArray(x.size) { .5-.5*cos(2*PI*it/(x.size-1)) }
            return (55..77).maxBy { f ->
                val r=x.indices.sumOf { x[it]*w[it]*cos(2*PI*f*it/44100) }
                val j=x.indices.sumOf { x[it]*w[it]*sin(2*PI*f*it/44100) }
                r*r+j*j
            }
        }
        assertTrue(rms(late)>1.6*rms(unsupported))
        assertEquals(65,frequency(late))
        assertEquals(frequency(unsupported),frequency(late))
    }
}
