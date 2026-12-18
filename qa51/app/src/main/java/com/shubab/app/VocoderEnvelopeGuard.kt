package com.shubab.app

import kotlin.math.*

/**
 * Experimental causal amplitude matching after carrier coloration: control envelope
 * only, never feed dry PCM into the wet path. Per-lane instance preserves independent
 * mixes. Coefficients are selected on a private 12.5 s train slice and checked on its
 * held-out remainder; musical quality still needs separate review.
 */
internal class VocoderEnvelopeGuard(rate: Int) {
    private val powerAlpha=(1.0-exp(-1.0/(rate*.006))).toFloat()
    private val gainAlpha=(1.0-exp(-1.0/(rate*.005))).toFloat()
    private var dryPower=0f
    private var wetPower=0f
    private var gain=0f
    private var last=Int.MIN_VALUE
    fun sample(frame: Int,dry: Float,wet: Float): Float {
        if(last!=Int.MIN_VALUE && frame!=last+1) reset()
        last=frame
        dryPower+=powerAlpha*(dry*dry-dryPower)
        wetPower+=powerAlpha*(wet*wet-wetPower)
        val dryLevel=sqrt(max(0f,dryPower))
        val gate=((dryLevel-.0015f)/.008f).coerceIn(0f,1f)
        val target=(.65f*sqrt(max(0f,dryPower)/(max(0f,wetPower)+1e-7f))).coerceIn(.12f,2.2f)*gate
        gain+=gainAlpha*(target-gain)
        return (wet*gain).coerceIn(-.95f,.95f)
    }
    fun reset() { dryPower=0f;wetPower=0f;gain=0f;last=Int.MIN_VALUE }
}
