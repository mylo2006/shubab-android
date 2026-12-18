package com.shubab.app

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow

/** Times are measured on the source (before tempo or output sample-rate conversion). */
data class VocalMuffleSettings(
    val enabled: Boolean = false,
    val amount: Float = .45f,
    val sectionOnly: Boolean = false,
    val startSeconds: Double? = null,
    val endSeconds: Double? = null,
) {
    fun hasValidSection(): Boolean {
        val start = startSeconds ?: return false
        val end = endSeconds ?: return false
        return start.isFinite() && end.isFinite() && start >= 0.0 && end > start
    }

    internal fun isAudible(): Boolean = enabled && amount.isFinite() && amount > 0f &&
        (!sectionOnly || hasValidSection())
}

/** Three damped low-pass poles: soft high-frequency rolloff without resonance, noise, or distortion. */
internal class VocalMuffle(private val rate: Int, channels: Int) {
    private val s1 = FloatArray(channels)
    private val s2 = FloatArray(channels)
    private val s3 = FloatArray(channels)
    private val primed = BooleanArray(channels)
    private val slew = (1.0 - exp(-1.0 / (rate * .018))).toFloat()
    private var lastSettings: VocalMuffleSettings? = null
    private var nextFrame = -1
    private var coefficient = 0f
    private var targetCoefficient = 0f
    private var blend = 0f
    private var targetBlend = 0f
    private var start = 0.0
    private var end = 0.0
    private var fadeFrames = 1.0
    private var section = false

    fun prepare(settings: VocalMuffleSettings, isolatedVocal: Boolean, frame: Int): Boolean {
        if (!isolatedVocal || !settings.isAudible()) {
            nextFrame = -1
            return false
        }
        if (settings != lastSettings) {
            val strength = settings.amount.coerceIn(0f,1f)
            val cutoff = min(rate*.44, 12000.0 * (650.0/12000.0).pow(strength.toDouble()))
            targetCoefficient = (1.0 - exp(-2*PI*cutoff/rate)).toFloat()
            targetBlend = (strength*2f).coerceAtMost(1f)
            section = settings.sectionOnly
            if (section) {
                start = requireNotNull(settings.startSeconds)*rate
                end = requireNotNull(settings.endSeconds)*rate
                fadeFrames = min(rate*.035,(end-start)*.25)
            }
            lastSettings=settings
        }
        if (frame != nextFrame) {
            // A fresh play/seek/loop must not carry filter memory from a different source position.
            primed.fill(false)
            coefficient=targetCoefficient
            blend=targetBlend
        }
        return true
    }

    fun frameWeight(frame: Int): Float {
        nextFrame=frame+1
        coefficient += (targetCoefficient-coefficient)*slew
        blend += (targetBlend-blend)*slew
        if (!section) return blend
        if (frame <= start || frame >= end) return 0f
        val x=(min(frame-start,end-frame)/fadeFrames).coerceIn(0.0,1.0).toFloat()
        return blend*x*x*(3f-2f*x)
    }

    fun sample(input: Float, channel: Int, weight: Float): Float {
        if (!primed[channel]) {
            primed[channel]=true
            s1[channel]=input
            s2[channel]=input
            s3[channel]=input
            return input
        }
        s1[channel] += (input-s1[channel])*coefficient
        s2[channel] += (s1[channel]-s2[channel])*coefficient
        s3[channel] += (s2[channel]-s3[channel])*coefficient
        if (weight == 0f) return input
        return input + (s3[channel]-input)*weight
    }
}
