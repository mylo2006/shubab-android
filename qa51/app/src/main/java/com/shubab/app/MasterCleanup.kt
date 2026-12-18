package com.shubab.app

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max

/** Linked dynamics on two overlapping-but-distinct frequency bands, before the width and peak stages. */
internal class MasterCleanup(rate: Int, private val channels: Int) {
    private val harshBand = Array(channels) { Biquad().apply { setup(rate,3200f,1.8,"band") } }
    private val essBand = Array(channels) { Biquad().apply { setup(rate,7000f,2.1,"band") } }
    private val harsh = FloatArray(channels)
    private val ess = FloatArray(channels)
    private val attack = (1-exp(-1.0/(rate*.0025))).toFloat()
    private val release = (1-exp(-1.0/(rate*.050))).toFloat()
    private val strengthRamp = (1-exp(-1.0/(rate*.010))).toFloat()
    private var wideEnv = 0f
    private var harshEnv = 0f
    private var essEnv = 0f
    private var harshAmount = 0f
    private var essAmount = 0f

    private fun follow(before: Float, peak: Float) =
        before + (peak-before)*(if (peak > before) attack else release)

    private fun reduction(band: Float, wide: Float, amount: Float, maxCut: Float): Float {
        val aboveFloor = ((band-.012f)/.065f).coerceIn(0f,1f)
        val prominence = ((band/(wide+1e-5f)-.20f)/.55f).coerceIn(0f,1f)
        return maxCut*amount*aboveFloor*prominence
    }

    /** Returns false once both controls have settled at zero so the unused state can be released. */
    fun sample(frame: FloatArray, deEss: Float, deHarsh: Float): Boolean {
        essAmount += (deEss-essAmount)*strengthRamp
        harshAmount += (deHarsh-harshAmount)*strengthRamp
        if (deEss == 0f && deHarsh == 0f && essAmount+harshAmount < .0001f) return false
        var widePeak = 0f
        var harshPeak = 0f
        var essPeak = 0f
        for (ch in 0 until channels) {
            val x = frame[ch]
            harsh[ch] = harshBand[ch].sample(x)
            ess[ch] = essBand[ch].sample(x)
            widePeak = max(widePeak,abs(x))
            harshPeak = max(harshPeak,abs(harsh[ch]))
            essPeak = max(essPeak,abs(ess[ch]))
        }
        wideEnv = follow(wideEnv,widePeak)
        harshEnv = follow(harshEnv,harshPeak)
        essEnv = follow(essEnv,essPeak)
        val harshCut = reduction(harshEnv,wideEnv,harshAmount,.66f)
        val essCut = reduction(essEnv,wideEnv,essAmount,.72f)
        for (ch in 0 until channels) frame[ch] -= harsh[ch]*harshCut + ess[ch]*essCut
        return true
    }
}
