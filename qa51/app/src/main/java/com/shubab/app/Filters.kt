package com.shubab.app

import kotlin.math.*

val eqFrequencies = listOf(31, 63, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)

data class TrackSettings(
    val eq: List<Float> = List(10) { 0f },
    val highPass: Float = 0f,
    val lowPass: Float = 0f,
)

internal class Biquad {
    private var b0 = 1.0
    private var b1 = 0.0
    private var b2 = 0.0
    private var a1 = 0.0
    private var a2 = 0.0
    private var z1 = 0.0
    private var z2 = 0.0
    private var active = false

    fun setup(rate: Int, hz: Float, q: Double, type: String, gain: Float = 0f) {
        active = hz > 0 && hz < rate / 2f && (type != "peak" || gain != 0f)
        if (!active) {
            z1 = 0.0
            z2 = 0.0
            return
        }
        val w = 2 * PI * hz / rate
        val c = cos(w)
        val alpha = sin(w) / (2 * q)
        val a = 10.0.pow(gain / 40.0)
        val a0 = 1 + if (type == "peak") alpha / a else alpha
        a1 = -2 * c / a0
        a2 = (2 - a0) / a0
        when (type) {
            "peak" -> { b0 = 1 + alpha * a; b1 = -2 * c; b2 = 1 - alpha * a }
            "band" -> { b0 = alpha; b1 = 0.0; b2 = -alpha }
            "high" -> { b0 = (1 + c) / 2; b1 = -2 * b0; b2 = b0 }
            else -> { b0 = (1 - c) / 2; b1 = 2 * b0; b2 = b0 }
        }
        b0 /= a0
        b1 /= a0
        b2 /= a0
    }

    fun magnitude(rate:Int, hz:Double): Double {
        if (!active) return 1.0
        val w=2*PI*hz/rate
        val c=cos(w); val s=sin(w); val c2=cos(2*w); val s2=sin(2*w)
        return hypot(b0+b1*c+b2*c2,b1*s+b2*s2) / hypot(1+a1*c+a2*c2,a1*s+a2*s2).coerceAtLeast(1e-12)
    }

    fun sample(x: Float): Float {
        if (!active) return x
        val y = b0 * x + z1
        z1 = b1 * x - a1 * y + z2
        z2 = b2 * x - a2 * y
        return y.toFloat()
    }
}

internal class TrackFilter(private val rate: Int) {
    private val bands = Array(12) { Biquad() }
    private var active = false
    private var current: TrackSettings? = null

    fun configure(settings: TrackSettings) {
        if (current == settings) return
        current = settings
        active = settings.highPass > 0f || settings.lowPass > 0f || settings.eq.any { it != 0f }
        eqFrequencies.forEachIndexed { i, hz -> bands[i].setup(rate, hz.toFloat(), 1.4, "peak", settings.eq[i]) }
        bands[10].setup(rate, settings.highPass, 0.707, "high")
        bands[11].setup(rate, min(settings.lowPass, rate * 0.48f), 0.707, "low")
    }

    fun responseDb(hz:Double) = bands.sumOf { 20*log10(it.magnitude(rate,hz).coerceAtLeast(1e-12)) }

    fun sample(input: Float): Float {
        if (!active) return input
        var signal = input
        for (band in bands) signal = band.sample(signal)
        return signal
    }
}

enum class Carrier { SINE, TRIANGLE, SAW }

internal class Vocoder(private val rate: Int) {
    private var count = 0
    private var phase = 0.0
    private var pitch = 0.0
    private var tracked = 0.0
    private var waveform = Carrier.SINE
    private var envelopeAlpha = 0.01f
    private val analysis = List(64) { Biquad() }
    private val synthesis = List(64) { Biquad() }
    private val envelopes = FloatArray(64)
    private val gains = FloatArray(64)
    private val table = FloatArray(1024)
    private var tableHarmonics = 0

    fun configure(fx: Fx, fundamental: Double?) {
        if (count != fx.bands) {
            count = fx.bands
            val ratio = (min(9000.0, rate * 0.44) / 75).pow(1.0 / count)
            val q = sqrt(ratio) / (ratio - 1)
            var center = 75 * sqrt(ratio)
            repeat(count) {
                analysis[it].setup(rate, center.toFloat(), q, "band")
                synthesis[it].setup(rate, center.toFloat(), q, "band")
                center *= ratio
            }
            envelopes.fill(0f)
            gains.fill(0f)
        }
        tracked = fundamental ?: tracked
        if (pitch == 0.0) pitch = tracked
        val harmonics = min(32, (rate * 0.45 / tracked.coerceAtLeast(65.0)).toInt()).coerceAtLeast(1)
        if (waveform != fx.carrier || tableHarmonics != harmonics) {
            waveform = fx.carrier
            tableHarmonics = harmonics
            for (i in table.indices) {
                val angle = 2 * PI * i / table.size
                table[i] = when (waveform) {
                    Carrier.SINE -> sin(angle)
                    Carrier.TRIANGLE -> (1..harmonics step 2).sumOf { n ->
                        sin(n * angle) * (if (n % 4 == 1) 1 else -1) / (n * n)
                    } * 8 / (PI * PI)
                    Carrier.SAW -> (1..harmonics).sumOf { n ->
                        sin(n * angle) * (if (n % 2 == 0) -1 else 1) / n
                    } * 2 / PI
                }.toFloat()
            }
        }
        envelopeAlpha = (1 - exp(-1.0 / (rate * (0.008 + fx.softness * 0.028)))).toFloat()
    }

    fun sample(input: Float): Float {
        pitch += 0.003 * (tracked - pitch)
        phase = (phase + pitch / rate) % 1.0
        val carrier = table[(phase * table.size).toInt()]
        var sum = 0f
        var direct = 0f
        for (i in 0 until count) {
            val source = analysis[i].sample(input)
            val tone = synthesis[i].sample(carrier)
            envelopes[i] += envelopeAlpha * (abs(source) - envelopes[i])
            gains[i] += envelopeAlpha * (abs(tone) - gains[i])
            sum += tone * envelopes[i] / max(gains[i], 0.08f)
            direct += source
        }
        val scale = if (count >= 32) 1.4f else 1.1f
        return (sum * 0.8f + direct * 0.2f) * scale
    }
}
