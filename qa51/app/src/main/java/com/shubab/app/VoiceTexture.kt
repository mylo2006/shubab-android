package com.shubab.app

import kotlin.math.*
import org.jtransforms.fft.DoubleFFT_1D

/**
 * Reshapes the spectral envelope while retaining source phase and timing.
 * Resynthesis uses the relative strength and phase of existing vocal partials.
 */
internal class VoiceTexture(private val rate: Int) {
    private val size = (rate * 0.045).roundToInt().let(Integer::highestOneBit).coerceAtLeast(512) * 2
    private val hop = size / 4
    private val fft = DoubleFFT_1D(size.toLong())
    private val window = DoubleArray(size) { sqrt(0.5 - 0.5 * cos(2 * PI * it / size)) }
    private val fftData = DoubleArray(size * 2)
    private val prefix = DoubleArray(size / 2 + 2)
    private val ring = DoubleArray(size * 2)
    private var next = 0
    private var last = Int.MIN_VALUE
    private var smooth = 0f

    private fun envelope(bin: Int, width: Int): Double {
        val left = max(0, bin - width)
        val right = min(size / 2, bin + width)
        return (prefix[right + 1] - prefix[left]) / (right - left + 1)
    }

    private fun frame(source: Samples, start: Int, pitch: Double?, fx: Fx) {
        for (i in 0 until size) fftData[i] = source.getOrElse(start + i) { 0f } * window[i]
        fft.realForwardFull(fftData)
        for (bin in 0..size / 2) {
            prefix[bin + 1] = prefix[bin] + hypot(fftData[bin * 2], fftData[bin * 2 + 1])
        }
        val localWidth = (165.0 * size / rate).roundToInt().coerceAtLeast(2)
        val broadWidth = (780.0 * size / rate).roundToInt()
        val cutoff = 4000 - 2300 * fx.softness
        for (bin in 0..size / 2) {
            val hz = bin.toDouble() * rate / size
            val local = envelope(bin, localWidth)
            val broad = envelope(bin, broadWidth)
            val flatten = ((broad + 0.04) / (local + 0.04)).coerceIn(0.22, 2.6)
            val formant = flatten.pow(fx.suppression.toDouble() * 1.5)
            val harmonic = if (pitch != null && hz >= pitch * 0.6) {
                val distance = abs(hz / pitch - round(hz / pitch)) * pitch
                val width = max(1.4 * rate / size, 0.033 * pitch)
                val focus = exp(-0.5 * (distance / width).pow(2))
                val rolloff = 1.0 / sqrt(1 + (hz / cutoff).pow(4))
                1.0 + fx.resynthesis * (focus * rolloff * 1.32 - 1)
            } else {
                1.0 - 0.55 * fx.resynthesis * (hz / (hz + 1300))
            }
            val soft = 1.0 / sqrt(1 + (hz / cutoff).pow(4))
            val hybrid = 1.0 + fx.hybrid * (soft * (0.8 + 0.2 * flatten) - 1)
            val gain = formant * harmonic * hybrid
            fftData[2 * bin] *= gain
            fftData[2 * bin + 1] *= gain
            if (bin > 0 && bin < size / 2) {
                fftData[2 * (size - bin)] = fftData[2 * bin]
                fftData[2 * (size - bin) + 1] = -fftData[2 * bin + 1]
            }
        }
        fft.complexInverse(fftData, true)
        for (i in 0 until size) {
            val index = start + i
            if (index > last) ring[Math.floorMod(index, ring.size)] += fftData[2 * i] * window[i] * 0.5
        }
    }

    fun sample(source: Samples, index: Int, legacy: Float, pitch: Double?, fx: Fx): Float {
        if (index != last + 1) {
            ring.fill(0.0)
            last = index - 1
            next = index - size + hop
            smooth = 0f
        }
        while (next <= index) {
            frame(source, next, pitch, fx)
            next += hop
        }
        val slot = Math.floorMod(index, ring.size)
        val transformed = ring[slot].toFloat()
        ring[slot] = 0.0
        last = index
        val sourceSample = source.getOrElse(index) { 0f }
        val mixed = transformed + (legacy - sourceSample) * (1 - 0.55f * fx.hybrid)
        val alpha = 1f - fx.softness * 0.82f
        smooth += alpha * (mixed - smooth)
        return smooth
    }
}
