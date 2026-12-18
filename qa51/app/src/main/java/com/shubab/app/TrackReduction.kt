package com.shubab.app

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min

data class TrackReductionSettings(
    val drum: Float = 0f,
    val bass: Float = 0f,
    val kick: Float = 1f,
    val snare: Float = 1f,
    val hat: Float = 1f,
    val bassHz: Float = 125f,
    val attackMs: Float = 2f,
    val sustainMs: Float = 37f,
    val threshold: Float = .025f,
    val ratio: Float = 3f,
    val releaseMs: Float = 52f,
    val bandwidth: Float = 1.2f,
)

/** Band-dependent transient and low-band attenuation for the backing track. */
internal class TrackReduction(private val rate: Int) {
    private val low = Biquad()
    private val bands = Array(3) { Biquad() }
    private val fast = FloatArray(3)
    private val slow = FloatArray(3)
    private val duck = FloatArray(3)
    private var bassEnvelope = 0f
    private var appliedDrum = 0f
    private var appliedBass = 0f
    private var current: TrackReductionSettings? = null
    private var attack = 0f
    private var sustain = 0f
    private var release = 0f
    private val fade = coefficient(8f)
    private val centers = floatArrayOf(68f, 1850f, 7400f)
    private val amounts = FloatArray(3)

    private fun coefficient(ms: Float) = (1 - exp(-1000.0/(rate*ms.coerceAtLeast(.1f)))).toFloat()

    fun configure(settings: TrackReductionSettings) {
        if (settings == current) return
        val prior = current
        current = settings
        if (prior?.bassHz != settings.bassHz) low.setup(rate, min(settings.bassHz*.72f, rate*.43f), .62, "band")
        if (prior?.bandwidth != settings.bandwidth) {
            for (i in centers.indices) bands[i].setup(rate,min(centers[i],rate*.43f),settings.bandwidth.toDouble(),"band")
        }
        attack = coefficient(settings.attackMs)
        sustain = coefficient(settings.sustainMs)
        release = coefficient(settings.releaseMs)
        amounts[0] = settings.kick
        amounts[1] = settings.snare
        amounts[2] = settings.hat
    }

    fun sample(input: Float, settings: TrackReductionSettings): Float {
        appliedBass += fade * (settings.bass - appliedBass)
        appliedDrum += fade * (settings.drum - appliedDrum)
        var cut = 0f
        if (appliedBass > .0001f) {
            val band = low.sample(input)
            val level = abs(band)
            bassEnvelope += (if (level > bassEnvelope) sustain else release) * (level - bassEnvelope)
            val gain = (1f - settings.threshold / bassEnvelope.coerceAtLeast(settings.threshold)).coerceAtLeast(0f)
            cut += band * gain * appliedBass * .82f
        }
        if (appliedDrum > .0001f) {
            for (i in bands.indices) {
                val band = bands[i].sample(input)
                val level = abs(band)
                fast[i] += attack * (level - fast[i])
                slow[i] += sustain * (level - slow[i])
                val excess = fast[i] - slow[i]
                val target = ((excess - settings.threshold) / (fast[i] + settings.threshold))
                    .coerceIn(0f, 1f) * (1f - 1f/settings.ratio)
                duck[i] += (if (target > duck[i]) attack else release) * (target - duck[i])
                cut += band * duck[i] * amounts[i] * appliedDrum
            }
        }
        return input - cut
    }
}
