package com.shubab.app

import kotlin.math.*

/** Research vocoder: matched two-section Butterworth banks and independent excitation. */
internal class ClassicVocoder(private val rate: Int, channels: Int) {
    private val filters = Array(BANDS) { band(rate, edge(rate, it), edge(rate, it + 1)) }
    private val analysis = Array(channels) { Modulator(filters, rate) }
    private val output = Array(channels) { lowPass(rate, min(7100.0, rate * .45)) }
    private val synthesis = Array(BANDS) { Cascade(filters[it]) }
    private val oscillator = CarrierOscillator(rate)
    private val veil = Array(channels) { DictionEnvelope(rate) }
    private var veilActive = false
    private val half = (rate * .025).roundToInt().coerceAtLeast(1)
    private val length = 2 * half + 1
    private val bankNormalization = sqrt(BANDS.toDouble())
    private val carrierHistory = Array(BANDS + 1) { DoubleArray(length) }
    private val power = DoubleArray(BANDS)
    private val carrier = DoubleArray(BANDS)
    private val tilt = DoubleArray(BANDS)
    private var rawCarrier = 0.0
    private var slot = 0
    private var nextFrame = -1
    private var strength = 1.0
    private var current = VoiceSettings()
    private val controlSpeed = 1 - exp(-1.0 / (rate * .012))

    fun configure(settings: VoiceSettings, pitch: Double?) {
        val updateTilt = nextFrame < 0 || current.brightness != settings.brightness
        if (veilActive != settings.dictionVeil) {
            veilActive = settings.dictionVeil
            if (veilActive) veil.forEach { it.reset() }
            else if (nextFrame >= 0) analysis.forEach { it.reset(nextFrame,settings) }
        }
        current = settings
        oscillator.configure(settings, pitch)
        if (updateTilt) for (i in 0 until BANDS) {
            val hz = sqrt(edge(rate, i) * edge(rate, i + 1))
            tilt[i] = 1 + settings.brightness * hz / (hz + 1500)
        }
    }

    fun advance(frame: Int) {
        if (nextFrame != frame) {
            oscillator.alignPhase(frame)
            if (veilActive) veil.forEach { it.reset() }
            analysis.forEach { it.reset(frame, current) }
            output.forEach { it.clear() }
            synthesis.forEach { it.clear() }
            power.fill(0.0)
            slot = 0
            strength = current.strength.toDouble()
            for (i in half until length) push(i)
            for (band in 0..BANDS) {
                val history = carrierHistory[band]
                for (i in 0 until half) {
                    val value = history[2 * half - 1 - i]
                    history[i] = value
                    if (band < BANDS) power[band] += value * value
                }
            }
        } else {
            for (band in 0 until BANDS) {
                val old = carrierHistory[band][slot]
                power[band] -= old * old
            }
            push(slot)
            if (++slot == length) slot = 0
        }
        nextFrame = frame + 1
        val center = (slot + half) % length
        for (band in 0 until BANDS)
            carrier[band] = carrierHistory[band][center] / sqrt(max(.01, power[band] / length)) * tilt[band]
        rawCarrier = carrierHistory[BANDS][center]
        strength += controlSpeed * (current.strength - strength)
    }

    private fun push(index: Int) {
        val input = oscillator.sample().toDouble()
        carrierHistory[BANDS][index] = input
        for (band in 0 until BANDS) {
            val filtered = synthesis[band].sample(input)
            carrierHistory[band][index] = filtered
            power[band] += filtered * filtered
        }
    }

    fun sample(source: Samples, frame: Int, channel: Int): Float {
        if (veilActive) {
            val (body, diction) = veil[channel].sample(source.getOrElse(frame) { 0f }, current)
            // The input never enters this signal path as PCM. Retain only a broad
            // vowel envelope; the slight bank movement adds color, not articulation.
            val warm = carrier[2]*.58 + carrier[3]*.28 + carrier[4]*.14
            return output[channel].sample(
                body * diction * (rawCarrier*(1-.17*strength)+warm*.17*strength) * 1.06
            ).toFloat()
        }
        val modulator = analysis[channel]
        val fraction = modulator.advance(source, frame, current)
        var sum = 0.0
        for (i in 0 until BANDS) sum += carrier[i] * modulator.envelope(i, fraction)
        val classic = sum / bankNormalization
        val broadband = rawCarrier * modulator.envelope(BANDS, fraction)
        return output[channel].sample(broadband + (classic - broadband) * strength).toFloat()
    }

    private class DictionEnvelope(private val rate: Int) {
        private val articulationLow = lowPass(rate, min(1450.0, rate*.36))
        private val chest = lowPass(rate, min(780.0, rate*.25))
        private var bodyPower = 0.0
        private var edgePower = 0.0
        private var envPower = 0.0
        private var gate = 1.0
        private var lastAttack = -1f
        private var lastRelease = -1f
        private var attack = 0.0
        private var release = 0.0
        private val detector = 1 - exp(-1.0/(rate*.009))
        private val fadeDown = 1 - exp(-1.0/(rate*.004))
        private val fadeUp = 1 - exp(-1.0/(rate*.014))

        fun reset() {
            articulationLow.clear(); chest.clear()
            bodyPower=0.0; edgePower=0.0; envPower=0.0; gate=1.0
        }

        fun sample(input: Float, settings: VoiceSettings): DictionEnvelope {
            if (settings.attack != lastAttack) {
                lastAttack=settings.attack
                attack=1-exp(-1.0/(rate*lastAttack.coerceAtLeast(5f)*.001))
            }
            if (settings.release != lastRelease) {
                lastRelease=settings.release
                release=1-exp(-1.0/(rate*lastRelease.coerceAtLeast(16f)*.001))
            }
            val lower=articulationLow.sample(input.toDouble())
            val lowerBody=chest.sample(lower)
            // Two smooth low-band paths make sibilant/noisy peaks poor modulators.
            val high=input-lower
            val lowPower=.28*lower*lower+.72*lowerBody*lowerBody
            bodyPower+=detector*(lowPower-bodyPower)
            edgePower+=detector*(high*high-edgePower)
            val normal=bodyPower/(bodyPower+edgePower+1e-12)
            val gain=.075+.925*((normal-.12)/.52).coerceIn(0.0,1.0)
            gate+=(if(gain<gate) fadeDown else fadeUp)*(gain-gate)
            envPower+=(if(lowPower>envPower) attack else release)*(lowPower-envPower)
            return this
        }
        operator fun component1() = sqrt(max(0.0,envPower))
        operator fun component2() = gate
    }

    private class Modulator(filters: Array<Array<Section>>, private val rate: Int) {
        private val bank = Array(BANDS) { Cascade(filters[it]) }
        private val previous = DoubleArray(BANDS + 1)
        private val following = DoubleArray(BANDS + 1)
        private val power = DoubleArray(BANDS + 1)
        private val hop = (64.0 * rate / 44100).roundToInt().coerceAtLeast(2)
        private val halfHop = hop / 2
        private var anchor = 0
        private var read = 0
        private var started = false
        private var attackMs = 0f
        private var releaseMs = 0f
        private var attack = 0.0
        private var release = 0.0

        fun reset(frame: Int, settings: VoiceSettings) {
            anchor = frame
            read = frame
            bank.forEach { it.clear() }
            previous.fill(0.0)
            following.fill(0.0)
            started = false
            coefficients(settings)
        }

        fun advance(source: Samples, frame: Int, settings: VoiceSettings): Double {
            coefficients(settings)
            if (!started) {
                // The first centered RMS window reflects the first half-block.
                measure(source, hop - halfHop, hop - halfHop)
                following.copyInto(previous)
                if (anchor + hop < source.size) measure(source, hop, hop)
                started = true
            } else if (frame - anchor == hop) {
                anchor = frame
                following.copyInto(previous)
                if (anchor + hop < source.size) measure(source, hop, hop)
            }
            return (frame - anchor).toDouble() / hop
        }

        private fun coefficients(settings: VoiceSettings) {
            if (attackMs != settings.attack) {
                attackMs = settings.attack
                attack = exp(-hop / (rate * attackMs.coerceAtLeast(1f) * .001))
            }
            if (releaseMs != settings.release) {
                releaseMs = settings.release
                release = exp(-hop / (rate * releaseMs.coerceAtLeast(1f) * .001))
            }
        }

        private fun measure(source: Samples, count: Int, divisor: Int) {
            power.fill(0.0)
            repeat(count) {
                val raw = source.getOrElse(read++) { 0f }.toDouble()
                power[BANDS] += raw * raw
                for (i in 0 until BANDS) {
                    val value = bank[i].sample(raw)
                    power[i] += value * value
                }
            }
            for (i in 0..BANDS) {
                val rms = sqrt(power[i] / divisor)
                val factor = if (rms > following[i]) attack else release
                following[i] = factor * following[i] + (1 - factor) * rms
            }
        }

        fun envelope(band: Int, fraction: Double) =
            previous[band] + (following[band] - previous[band]) * fraction
    }

    private class Cascade(coefficients: Array<Section>) {
        private val low = coefficients[0].copy()
        private val high = coefficients[1].copy()
        fun sample(x: Double): Double = high.sample(low.sample(x))
        fun clear() { low.clear(); high.clear() }
    }

    private data class Section(val b0: Double, val b1: Double, val b2: Double,
                               val a1: Double, val a2: Double) {
        private var z1 = 0.0
        private var z2 = 0.0
        fun sample(x: Double): Double {
            val y = b0 * x + z1
            z1 = b1 * x - a1 * y + z2
            z2 = b2 * x - a2 * y
            return y
        }
        fun clear() { z1 = 0.0; z2 = 0.0 }
    }

    companion object {
        const val BANDS = 16

        private fun edge(rate: Int, index: Int): Double {
            val lo = ln(1 + .00437 * 105)
            val hi = ln(1 + .00437 * min(7600.0, rate * .45))
            return expm1(lo + (hi - lo) * index / BANDS) / .00437
        }

        private fun lowPass(rate: Int, hz: Double): Section {
            val k = tan(PI * hz / rate)
            val scale = 1 / (1 + sqrt(2.0) * k + k * k)
            val b = k * k * scale
            return Section(b, 2 * b, b, 2 * (k * k - 1) * scale, (1 - sqrt(2.0) * k + k * k) * scale)
        }

        private fun band(rate: Int, low: Double, high: Double): Array<Section> {
            // Analog order-2 Butterworth prototype, low-pass to band-pass, then bilinear.
            val l = tan(PI * low / rate)
            val h = tan(PI * high / rate)
            val bw = h - l
            val center = l * h
            val rootReal = -4 * center
            val rootImag = -bw * bw
            val magnitude = hypot(rootReal, rootImag)
            val imaginary = -sqrt((magnitude - rootReal) / 2)
            val real = rootImag / (2 * imaginary)
            val angle = 2 * atan(sqrt(center))
            return Array(2) { index ->
                val sign = if (index == 0) 1 else -1
                val pr = (-bw / sqrt(2.0) + sign * real) / 2
                val pi = (bw / sqrt(2.0) + sign * imaginary) / 2
                val denominator = (1 - pr) * (1 - pr) + pi * pi
                val a1 = -2 * (1 - pr * pr - pi * pi) / denominator
                val a2 = ((1 + pr) * (1 + pr) + pi * pi) / denominator
                val b1 = -2.0 * sign
                val denominatorMagnitude = hypot(1 + a1 * cos(angle) + a2 * cos(2 * angle),
                    a1 * sin(angle) + a2 * sin(2 * angle))
                val numeratorMagnitude = abs(2 * cos(angle) + b1)
                val gain = denominatorMagnitude / numeratorMagnitude
                Section(gain, b1 * gain, gain, a1, a2)
            }
        }
    }
}
