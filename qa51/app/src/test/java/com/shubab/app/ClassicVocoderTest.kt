package com.shubab.app

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class ClassicVocoderTest {
    private val rate = 44100
    private val input = FloatArray(12000) { i ->
        val t = i.toDouble() / rate
        (.16*sin(2*PI*227*t) + .08*sin(2*PI*703*t)) .toFloat() * (if (i % 2300 < 1100) 1f else .3f)
    }
    private val settings = Fx(conversion = VoiceSettings(engine = VoiceEngine.CLASSIC, wave = ExternalCarrier.PULSE))
    private fun render(samples: FloatArray, fx: Fx, block: Int = 256): FloatArray {
        val dsp = LiveDsp(AudioData(arrayOf(samples), rate))
        return FloatArray(samples.size).also { out ->
            val buffer = FloatArray(block)
            for (start in out.indices step block) {
                val size = minOf(block, out.size - start)
                dsp.floatBlock(start, size, fx, buffer)
                buffer.copyInto(out, start, endIndex = size)
            }
        }
    }

    @Test fun fixedWetSignalDependsOnEnvelopeNotModulatorPolarity() {
        for (shape in ExternalCarrier.entries) {
            val fx = settings.copy(conversion = settings.conversion.copy(wave = shape))
            val wet = render(input, fx)
            assertTrue(wet.any { abs(it) > .005f })
            assertArrayEquals(wet, render(FloatArray(input.size) { -input[it] }, fx, 511), 2e-7f)
            assertTrue(render(FloatArray(input.size), fx).all { it == 0f })
        }
    }

    @Test fun strengthAndWetActOnDifferentPaths() {
        val dry = render(input, settings.copy(wet = 0f))
        assertArrayEquals(input, dry, 0f)
        val broadband = settings.copy(conversion = settings.conversion.copy(strength = 0f))
        val weak = render(input, broadband)
        assertArrayEquals(weak, render(FloatArray(input.size) { -input[it] }, broadband), 2e-7f)
        val full = render(input, settings)
        assertTrue(full.indices.any { abs(full[it] - weak[it]) > .01f })
        val half = render(input, settings.copy(wet = .5f))
        for (i in half.indices) assertEquals((input[i] + full[i]) * .5f, half[i], 1e-6f)
    }

    @Test fun switchingToFullWetImmediatelyRemovesDryPolarity() {
        fun tail(samples: FloatArray): FloatArray {
            val dsp = LiveDsp(AudioData(arrayOf(samples), rate))
            val out = FloatArray(4096)
            dsp.floatBlock(0, out.size, settings.copy(wet = .25f), out)
            dsp.floatBlock(out.size, out.size, settings, out)
            return out
        }
        assertArrayEquals(tail(input), tail(FloatArray(input.size) { -input[it] }), 2e-7f)
    }
    @Test fun disablingOriginalMonitorDoesNotLeakIntoClassicOutput() {
        fun tail(samples: FloatArray): FloatArray {
            val dsp = LiveDsp(AudioData(arrayOf(samples), rate))
            val out = FloatArray(4096)
            dsp.floatBlock(0, out.size, settings, out, reference = true)
            dsp.floatBlock(out.size, out.size, settings, out)
            return out
        }
        assertArrayEquals(tail(input), tail(FloatArray(input.size) { -input[it] }), 2e-7f)
    }

    @Test fun fixedAndTrackedCarrierFollowDifferentPitchSources() {
        val sine = FloatArray(rate / 2) { (.24 * sin(2 * PI * 220 * it / rate)).toFloat() }
        val fx = settings.copy(conversion = settings.conversion.copy(wave = ExternalCarrier.ADDITIVE))
        val fixed = render(sine, fx)
        val tracked = render(sine, fx.copy(conversion = fx.conversion.copy(tracking = true)))
        fun magnitude(pcm: FloatArray, hz: Double): Double {
            var cosSum = 0.0
            var sinSum = 0.0
            for (i in rate / 4 until pcm.lastIndex - rate / 20) {
                val theta = 2 * PI * hz * i / rate
                cosSum += pcm[i] * cos(theta)
                sinSum += pcm[i] * sin(theta)
            }
            return hypot(cosSum, sinSum)
        }
        assertTrue(magnitude(fixed, 155.0) > 5 * magnitude(fixed, 220.0))
        assertTrue(magnitude(tracked, 220.0) > 5 * magnitude(tracked, 155.0))
    }

}
