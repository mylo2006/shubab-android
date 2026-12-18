package com.shubab.app

import kotlin.math.*

/**
 * JVM port of the mono filterbank/envelope kernel of voclib 1.1
 * (Philip Bennefall, commit ffccd73b84e2a41b1f06d85ea703fd481ae8c9bb,
 * MIT-0 / Unlicense). Unmodified C source and license retained in research/voclib.
 *
 * 44.1/48 kHz default coefficients and equal attack/release match upstream.
 * App adaptations: independent attack/release, optional brightness, Nyquist-safe
 * center limit on low sample rates. No source-PCM leakage, no per-sample allocations.
 */
internal class VoclibBank(private val rate: Int, private val bands: Int, private val stages: Int = 4) {
    init { require(rate in 8000..192000 && bands in 4..96 && stages in 1..8) }
    private val coefficients = Array(bands) { FloatArray(5) }
    private val analysis = Array(bands) { Array(stages) { Section() } }
    private val synthesis = Array(bands) { Array(stages) { Section() } }
    private val envelope = Array(bands) { FloatArray(4) }
    private val tilt = FloatArray(bands)
    private val hz = FloatArray(bands)
    private var attackMs = Float.NaN
    private var releaseMs = Float.NaN
    private var brightness = Float.NaN
    private var attack = 0f
    private var release = 0f
    init {
        val maxHz = min(12000.0, rate * .46)
        val step = (maxHz/80.0).pow(1.0/bands)
        var last = 0.0
        for (i in 0 until bands) {
            val prior = last
            last = if (last > 0.0) last * step else 80.0
            val bandwidth = ((last * step - prior) / last).toFloat()
            hz[i] = last.toFloat()
            // Float operations mirror upstream's RBJ biquad coefficient calculation.
            val omega = (2.0 * PI * hz[i] / rate).toFloat()
            val sn = sin(omega.toDouble()).toFloat()
            val cs = cos(omega.toDouble()).toFloat()
            val alpha = sn * sinh(ln(2.0) / 2 * bandwidth * omega / sn).toFloat()
            val a0 = 1f + alpha
            val c = coefficients[i]
            c[0] = alpha/a0; c[1] = 0f; c[2] = -alpha/a0
            c[3] = -2f*cs/a0; c[4] = (1f-alpha)/a0
        }
        configure(30f,30f,0f)
    }
    fun configure(attackMs: Float, releaseMs: Float, brightness: Float) {
        val a = attackMs.takeIf { it.isFinite() }?.coerceIn(2f,2000f) ?: 30f
        val r = releaseMs.takeIf { it.isFinite() }?.coerceIn(2f,2000f) ?: 30f
        val b = brightness.takeIf { it.isFinite() }?.coerceIn(-1f,1f) ?: 0f
        if (a != this.attackMs) { this.attackMs = a; attack = .01.pow(1.0/(a*.001*rate)).toFloat() }
        if (r != this.releaseMs) { this.releaseMs = r; release = .01.pow(1.0/(r*.001*rate)).toFloat() }
        if (b != this.brightness) {
            this.brightness = b
            for (i in tilt.indices) tilt[i] = 1f + b * hz[i]/(hz[i]+1500f)
        }
    }
    fun sample(modulator: Float, carrier: Float): Float {
        var sum = 0f
        for (i in 0 until bands) {
            var a = modulator
            var s = carrier
            val c = coefficients[i]
            for (j in 0 until stages) {
                a = analysis[i][j].sample(a,c)
                s = synthesis[i][j].sample(s,c)
            }
            val e = envelope[i]
            var v = abs(a)
            for (j in 0..3) {
                val coef = if(v > e[j]) attack else release
                e[j] = (1f-coef)*v + coef*e[j]
                v = e[j]
            }
            sum += s * v * tilt[i]
        }
        return sum
    }
    fun reset() {
        for(i in 0 until bands) {
            for(j in 0 until stages) { analysis[i][j].reset(); synthesis[i][j].reset() }
            envelope[i].fill(0f)
        }
    }
    private class Section {
        var x1=0f; var x2=0f; var y1=0f; var y2=0f
        fun sample(x: Float,c: FloatArray): Float {
            val y = c[0]*x + c[1]*x1 + c[2]*x2 - c[3]*y1 - c[4]*y2
            x2=x1; x1=x; y2=y1; y1=y
            return y
        }
        fun reset() { x1=0f; x2=0f; y1=0f; y2=0f }
    }
}

/** Level-matching adaptation, bounded and slow; source only contributes envelope power. */
internal class VoclibMakeup(rate: Int) {
    private val alpha = (1.0-exp(-1.0/(rate*.08))).toFloat()
    private val gainAlpha = (1.0-exp(-1.0/(rate*.12))).toFloat()
    private var dryPower=0f
    private var wetPower=0f
    private var gain=4f
    fun sample(dry: Float,wet: Float): Float {
        dryPower += alpha*(dry*dry-dryPower)
        wetPower += alpha*(wet*wet-wetPower)
        val goal = (sqrt(max(dryPower,0f)/(max(wetPower,0f)+1e-8f))*.85f).coerceIn(.5f,8f)
        gain += gainAlpha*(goal-gain)
        return (wet*gain).coerceIn(-.95f,.95f)
    }
    fun reset() { dryPower=0f; wetPower=0f; gain=4f }
}
