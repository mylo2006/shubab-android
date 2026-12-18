package com.shubab.app

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class OriginalBoostMixerTest {
    private val rate=8000
    private val n=8000
    private fun signal(hz:Int,level:Double)=FloatArray(n) { (level*cos(2*PI*it*hz/rate)).toFloat() }
    private fun audio(data:FloatArray)=AudioData(arrayOf(data),rate)
    private val bass=signal(55,.10)
    private val drums=signal(205,.14)
    private val rest=signal(731,.16)
    private val source=audio(FloatArray(n){ bass[it]+drums[it]+rest[it] })
    private val inputs=OriginalRhythmInputs(audio(bass),audio(drums))
    private fun render(fx:Fx, reference:Boolean=false, dry:AudioData=source):FloatArray {
        val out=FloatArray(n)
        LiveDsp(dry).floatBlock(0,n,fx,out,reference)
        return out
    }
    private fun coefficient(data:FloatArray, hz:Int) =
        abs(data.indices.sumOf { data[it]*cos(2*PI*it*hz/rate) }*2/n)

    @Test fun boostSwitchesAreIndependentOfEachOtherAndManualControlGates() {
        val editable=Fx(bypass=true,wholeMixInput=true,originalRhythm=inputs,
            originalBoost=OriginalBoostSettings(true,8f,true,7f),
            rhythm=RhythmSettings(bass=BassSettings(strength=.6f),beat=BeatSettings(strength=.4f)))
        val automatic=StudioEffects(enabled=true).applyTo(editable)
        val both=render(automatic)
        assertEquals(8.0,20*log10(coefficient(both,55)/.1),.002)
        assertEquals(7.0,20*log10(coefficient(both,205)/.14),.002)
        assertEquals(.16,coefficient(both,731),.00001)
        val onlyDrums=render(automatic.copy(originalBoost=automatic.originalBoost.change(true,false)))
        assertEquals(.1,coefficient(onlyDrums,55),.00001)
        assertEquals(coefficient(both,205),coefficient(onlyDrums,205),.00001)
        val disabled=StudioEffects(enabled=false,bass=true,beat=true,quality=true).applyTo(editable)
        assertArrayEquals(render(Fx(bypass=true)),render(disabled),1e-6f)
        assertArrayEquals(render(Fx(bypass=true)),render(automatic,true),1e-6f)
        val staged=StudioEffects(enabled=true,bass=true,beat=true,quality=true).applyTo(editable)
        assertEquals(automatic.originalBoost,staged.originalBoost)
        assertEquals(.6f,staged.rhythm.bass.strength,.0f)
        assertEquals(.4f,staged.rhythm.beat.strength,.0f)
        val restart=Presets.decode(Presets.encode(editable))
        assertEquals(editable.originalBoost,restart.originalBoost)
        assertNull(restart.originalRhythm.bass)
    }

    @Test fun importedLayerDoesNotLeakToSoloVocalAndLimiterKeepsMusicalGain() {
        val hot=audio(FloatArray(n){ 3*(bass[it]+drums[it]+rest[it]) })
        val fx=Fx(bypass=true,wholeMixInput=true,originalRhythm=inputs,
            originalBoost=OriginalBoostSettings(true,12f,true,12f),master=MasterSettings(limiter=true))
        val limited=render(fx,dry=hot)
        val ordinary=render(fx.copy(originalBoost=OriginalBoostSettings()),dry=hot)
        assertTrue(limited.maxOf { abs(it) }<=.971f)
        assertTrue(coefficient(limited,55)/coefficient(limited,731) > 1.6*coefficient(ordinary,55)/coefficient(ordinary,731))
        assertTrue(coefficient(limited,205)/coefficient(limited,731) > 1.6*coefficient(ordinary,205)/coefficient(ordinary,731))
        val soloSpec=ExportSpec(vocalOnly=true)
        val solo=mutableListOf<Float>()
        MixRender(hot,null,fx,soloSpec).blocks({}) { data, count -> repeat(count){solo+=data[it]} }
        assertArrayEquals(ordinary,solo.toFloatArray(),1e-6f)
    }
}
