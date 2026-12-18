package com.shubab.app

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

class SourceBassEndsTest {
    private val rate=44100
    private val start=.16
    private val short=.18
    private val second=.80
    private val held=.90
    private val guide=FollowMap(arrayOf(listOf(Strike(start,.9f,33,short),Strike(second,.92f,36,held)),
        emptyList(),emptyList(),emptyList()),doubleArrayOf(),emptyList(),emptyList())
    private val match=SourceMatch(null,null,null,null,SourceBassMatch(9,.31,.5f,.5f,.81f,7.9f),null,null)
    private val rhythm=RhythmSettings(bass=BassSettings(kind=BassKind.B808,mode=FollowMode.SOURCE,
        strength=.73f,long808=true,length=.72f),guide=guide)
    private fun render(s:RhythmSettings):FloatArray {
        val engine=RhythmSynth(rate)
        engine.configure(s)
        return FloatArray(rate*2){engine.sample(it,s)}
    }

    private fun rms(audio:FloatArray,from:Double,to:Double):Double {
        val a=(from*rate).toInt()
        val b=(to*rate).toInt()
        return sqrt((a until b).sumOf { val v=audio[it].toDouble(); v*v }/(b-a))
    }

    @Test fun autoSource808HasDrySilenceAfterShortNoteButRetainsTheHeldOne() {
        val legacy=render(rhythm)
        val fit=render(rhythm.copy(matchSourceBassEnds=true))
        assertTrue(rms(legacy,start+short+.05,start+short+.10)>.001)
        assertEquals(0.0,rms(fit,start+short+.002,start+short+.10),0.0)
        assertEquals(0.0,rms(fit,second+held+.002,second+held+.10),0.0)
        assertTrue(rms(fit,second+.62,second+.72)>.001)
        assertEquals(rms(legacy,start+.045,start+.12),rms(fit,start+.045,start+.12),0.0)
        for(bound in listOf(start+short,second+held)) {
            val i=(bound*rate).toInt()
            assertTrue(abs(fit[i-1]-fit[i])<.004f)
        }
    }

    @Test fun togglingAutoEndMidNoteNeverCutsOrRestartsCurrentNote() {
        val legacy=render(rhythm)
        val fitted=rhythm.copy(matchSourceBassEnds=true)
        val matched=render(fitted)
        val switchAt=((start+short+.06)*rate).toInt()
        val nextEnd=((second+held+.01)*rate).toInt()
        fun transition(first:RhythmSettings,second:RhythmSettings):FloatArray {
            val synth=RhythmSynth(rate)
            synth.configure(first)
            return FloatArray(rate*2){frame->
                if(frame==switchAt) synth.configure(second)
                synth.sample(frame,if(frame<switchAt) first else second)
            }
        }
        val on=transition(rhythm,fitted)
        val off=transition(fitted,rhythm)
        assertArrayEquals(legacy.copyOfRange(switchAt,switchAt+80),on.copyOfRange(switchAt,switchAt+80),0f)
        assertArrayEquals(matched.copyOfRange(switchAt,switchAt+80),off.copyOfRange(switchAt,switchAt+80),0f)
        assertEquals(0f,on[nextEnd],0f)
        assertTrue(rms(off,second+held+.01,second+held+.07)>.001)
    }

    @Test fun sourceNoteEndsAreNotArmedForHomeOnlyOrManualOrImportedGuides() {
        val fx=Fx(rhythm=rhythm,sourceManual=emptySet())
        assertTrue(SourceMatchSelection.matchingBassEnds(fx,guide,match,false))
        assertFalse(SourceMatchSelection.matchingBassEnds(fx,guide,null,false))
        assertFalse(SourceMatchSelection.matchingBassEnds(fx,null,match,false))
        assertFalse(SourceMatchSelection.matchingBassEnds(fx,guide,match,true))
        assertFalse(SourceMatchSelection.matchingBassEnds(fx.copy(sourceManual=setOf("BASS")),guide,match,false))
        val free=fx.copy(rhythm=rhythm.copy(bass=rhythm.bass.copy(mode=FollowMode.FREE)))
        assertFalse(SourceMatchSelection.matchingBassEnds(free,guide,match,false))
        val effectsOnly=StudioEffects(enabled=true,bass=false).applyTo(fx)
        assertTrue(render(effectsOnly.rhythm.copy(matchSourceBassEnds=true)).all{it==0f})
        val other=free.rhythm
        assertArrayEquals(render(other),render(other.copy(matchSourceBassEnds=true)),0f)
    }
}
