package com.shubab.app

import org.jtransforms.fft.DoubleFFT_1D
import kotlin.math.*

/** Centered STFT with continuous source phase and overlap-add. */
class SpectralFx(private val rate: Int) {
    private val size = if (rate > 64000) 2048 else 1024
    private val hop = size / 4
    private val window = DoubleArray(size) { sqrt(.5 - .5*cos(2*PI*it/size)) }
    private val fft = DoubleFFT_1D(size.toLong())
    private val spectrum = DoubleArray(size * 2)
    private val magnitude = DoubleArray(size / 2 + 1)
    private val envelope = DoubleArray(magnitude.size)
    private val history = DoubleArray(magnitude.size)
    private val broad = DoubleArray(magnitude.size)
    private val prefix = DoubleArray(magnitude.size + 1)
    private val ring = DoubleArray(size * 2)
    private var last = Int.MIN_VALUE
    private var next = 0

    private fun average(input: DoubleArray, output: DoubleArray, radius: Int) {
        for (i in input.indices) prefix[i+1] = prefix[i] + input[i]
        for (i in input.indices) {
            val from = max(0, i-radius)
            val to = min(input.size, i+radius+1)
            output[i] = (prefix[to] - prefix[from]) / (to-from)
        }
    }

    private fun frame(source: Samples, start: Int, blur: Float, form: Float, clean: Float,
                      resynthesis: Boolean, enhanced: Boolean, tone: Float) {
        spectrum.fill(0.0)
        for (i in window.indices) spectrum[2*i] = source.getOrElse(start+i) { 0f } * window[i]
        fft.complexForward(spectrum)
        for (k in magnitude.indices) {
            val real = spectrum[2*k]
            val imaginary = spectrum[2*k+1]
            magnitude[k] = sqrt(real*real + imaginary*imaginary)
        }
        average(magnitude, envelope, 8)
        if (clean > 0f || resynthesis) average(envelope, broad, if (resynthesis && enhanced) 30 else 20)
        for (k in magnitude.indices) {
            val mag = magnitude[k]
            history[k] = history[k]*.82 + mag*.18
            val hz = k.toDouble()*rate/size
            var gain = 1.0
            if (blur > 0f || form > 0f || !resynthesis) {
                val target = (k/(1.0+.65*form)).coerceIn(0.0,size/2.0)
                val lo = target.toInt()
                val frac = target-lo
                val e = envelope[lo]*(1-frac) + envelope[min(lo+1,size/2)]*frac
                val warp = if (form == 0f) 1.0 else
                    ((e+.01)/(envelope[k]+.01)).coerceIn(.15,5.0).pow(form.toDouble())
                gain = ((mag*(1-blur)+history[k]*blur)/(mag+1e-9)*warp).coerceIn(0.0,8.0)
            }
            if (clean > 0f) {
                val flatten = ((broad[k]+.002)/(envelope[k]+.002)).coerceIn(.12,3.0).pow(.85*clean)
                val lp = 1/sqrt(1+(hz/1350).pow(6))
                val transient = (history[k]/(mag+1e-8)).coerceIn(.12,1.0).pow(.65)
                gain *= (flatten*lp*hz/(hz+65)*transient*1.7).coerceIn(0.0,3.0)
            }
            if (resynthesis) {
                val ratio = (broad[k]+.002)/(envelope[k]+.002)
                gain *= if (enhanced) {
                    val cutoff = 3300.0 - 1800.0*tone
                    val body = 1.12 + .35*exp(-((hz-480)/440).pow(2))
                    val flatten = ratio.coerceIn(.24,1.8).pow(1.05 + .3*tone)
                    val articulation = .48 + .52/(1+(hz/1050).pow(2))
                    (flatten*body*articulation/sqrt(1+(hz/cutoff).pow(4))).coerceIn(.025,2.1)
                } else (mag/(mag+1e-9))*ratio.coerceIn(.36,1.8).pow(.65)/sqrt(1+(hz/4550).pow(6))
            }
            spectrum[2*k] *= gain
            spectrum[2*k+1] *= gain
            if (k > 0 && k < size/2) {
                spectrum[2*(size-k)] = spectrum[2*k]
                spectrum[2*(size-k)+1] = -spectrum[2*k+1]
            }
        }
        fft.complexInverse(spectrum, true)
        for (i in window.indices) {
            val sample = start+i
            if (sample > last) ring[Math.floorMod(sample,ring.size)] += spectrum[2*i] * window[i] * .5
        }
    }

    fun sample(source: Samples, frame: Int, blur: Float, form: Float, dry: Float,
               clean: Float = 0f, resynthesis: Boolean = false, enhanced: Boolean = false, tone: Float = 1f): Float {
        if (frame != last+1) {
            ring.fill(0.0)
            history.fill(0.0)
            last = frame-1
            next = frame-size+hop
        }
        while (next <= frame) {
            frame(source,next,blur,form,clean,resynthesis,enhanced,tone)
            next += hop
        }
        val index = frame % ring.size
        val value = ring[index].toFloat()
        ring[index] = 0.0
        last = frame
        val wet = if (resynthesis) 1f else max(clean,max(blur,form))
        return dry*(1-wet) + value*wet
    }
}
