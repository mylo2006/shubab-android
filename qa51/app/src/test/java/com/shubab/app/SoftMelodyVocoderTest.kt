package com.shubab.app

import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class SoftMelodyVocoderTest {
    private val rate = 24000

    private fun preset(scene: VoiceScene = VoiceScene.SOFT_MELODY_VOCODER) = scene.apply(Fx(backing=0f))

    private fun render(input: FloatArray, settings: Fx, block: Int): FloatArray {
        val dsp = LiveDsp(AudioData(arrayOf(input), rate))
        val scratch = FloatArray(block)
        return FloatArray(input.size).also { result ->
            for (start in input.indices step block) {
                val n = minOf(block, input.size - start)
                dsp.floatBlock(start,n,settings,scratch)
                scratch.copyInto(result,start,endIndex=n)
            }
        }
    }

    private fun magnitude(signal: FloatArray, hz: Double, start: Double, end: Double): Double {
        var re = 0.0
        var im = 0.0
        for (i in (start * rate).toInt() until (end * rate).toInt()) {
            val phase = 2 * PI * hz * i / rate
            re += signal[i] * cos(phase)
            im += signal[i] * sin(phase)
        }
        return hypot(re,im)
    }

    @Test fun pickingAVoicePresetArmsVoiceButRespectsGlobalBypass() {
        val preset = VoiceScene.SOFT_MELODY_VOCODER
        val off = StudioEffects()
        val (armed, chosen) = off.selectVoicePreset(Fx(bypass=true),preset)
        assertTrue(armed.voice)
        assertFalse(armed.enabled)
        assertEquals(preset.name,chosen.scene)
        assertTrue(armed.applyTo(chosen).bypass)
        val enabled = armed.copy(enabled=true)
        assertFalse(enabled.applyTo(chosen).bypass)
        val (switches, original) = enabled.selectVoicePreset(chosen,null)
        assertTrue(switches.applyTo(original).bypass)
        assertNull(original.scene)
    }

    @Test fun fullWetOutputDoesNotContainTheRawModulatorWaveform() {
        val input = FloatArray(rate / 2) { i ->
            (((.2 * sin(2 * PI * 220 * i / rate)) + (.06 * sin(2 * PI * 880 * i / rate))) *
                (.65 + .3 * cos(2 * PI * 3 * i / rate))).toFloat()
        }
        val fx = preset()
        assertEquals(1f,fx.wet,0f)
        assertFalse(fx.bypass)
        val wet = render(input,fx,256)
        assertTrue(wet.any { abs(it) > .01f })
        assertArrayEquals(wet,render(FloatArray(input.size) { -input[it] },fx,511),2e-6f)
        assertArrayEquals(wet,render(input,fx,511),2e-6f)
        assertTrue(render(FloatArray(input.size),fx,511).all { it == 0f })
    }

    @Test fun carrierFollowsTwoInputNotesInsteadOfTheClassicFixedPitch() {
        val input = FloatArray(rate) { frame ->
            val seconds = frame.toDouble() / rate
            val cycles = if (seconds < .5) 220 * seconds else 110 + 280 * (seconds - .5)
            (.21 * sin(2 * PI * cycles) + .055 * sin(4 * PI * cycles)).toFloat()
        }
        val wet = render(input,preset(),511)
        assertTrue(magnitude(wet,220.0,.25,.45) > 5 * magnitude(wet,280.0,.25,.45))
        assertTrue(magnitude(wet,280.0,.75,.95) > 5 * magnitude(wet,220.0,.75,.95))
        val old = render(input,preset(VoiceScene.CLASSIC),511)
        assertTrue(magnitude(old,155.0,.75,.95) > 5 * magnitude(old,280.0,.75,.95))
    }

    @Test fun upperHarmonicShareIsLowerThanClassicAtTheSamePitch() {
        val input = FloatArray(rate / 2) { frame ->
            val phase = 2 * PI * 220 * frame / rate
            ((1..26).sumOf { sin(it * phase + .2 * cos(it.toDouble())) * .18 / sqrt(it.toDouble()) }).toFloat()
        }
        val soft = render(input,preset(),511)
        val classic = preset(VoiceScene.CLASSIC).let {
            it.copy(conversion=it.conversion.copy(tracking=true))
        }
        val sharp = render(input,classic,511)
        fun upperShare(samples:FloatArray):Double {
            val power = (1..28).map { n -> magnitude(samples,220.0*n,.25,.45).pow(2) }
            return power.drop(12).sum()/power.sum()
        }
        val softShare = upperShare(soft)
        val sharpShare = upperShare(sharp)
        assertTrue("soft upper harmonic share=$softShare; classic=$sharpShare",softShare < sharpShare * .65)
    }
}
