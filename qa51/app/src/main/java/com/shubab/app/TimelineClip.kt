package com.shubab.app

import kotlin.math.floor
import kotlin.math.min

/** Positions and trim are in seconds, independent of either source sample rate. */
data class TimelineClip(
    val id: Long,
    val name: String,
    val audio: AudioData,
    val start: Double,
    val duration: Double = audio.frames.toDouble()/audio.sampleRate,
    val gain: Float = .5f,
    val pan: Float = 0f,
    val fadeIn: Double = .01,
    val fadeOut: Double = .01,
    val loop: Boolean = false,
    val enabled: Boolean = false,
    val source: String? = null,
    val sourceOffset: Double = 0.0,
    val speed: Double = 1.0, val semitones: Double = 0.0,
) {
    private val pitchRatio = Math.pow(2.0, semitones / 12.0)

    /** Splitting inside an active fade would change its envelope; reject that edit. */
    fun canSplitAt(cut: Double): Boolean = cut > .01 && cut < duration - .01 &&
        cut >= fadeIn && duration - cut >= fadeOut

    fun splitAt(cut: Double, newId: Long): Pair<TimelineClip, TimelineClip> {
        require(canSplitAt(cut))
        return copy(duration=cut, fadeOut=0.0) to copy(id=newId, start=start+cut,
            duration=duration-cut, sourceOffset=sourceOffset+cut*speed, fadeIn=0.0)
    }

    fun sample(seconds: Double, channel: Int, channels: Int): Float {
        val elapsed = seconds - start
        if (!enabled || elapsed < 0.0 || elapsed >= duration || audio.frames == 0) return 0f
        val sourceTime = elapsed*speed + sourceOffset
        val position = sourceTime * audio.sampleRate
        if (!loop && position >= audio.frames) return 0f
        val samples = audio.samples[min(channel,audio.channels-1)]
        fun read(at: Double): Float {
            val length = audio.frames
            if (!loop && (at < 0 || at >= length)) return 0f
            val wrapped = (at % length + length) % length
            val index = wrapped.toInt()
            val next = if (loop) (index+1) % length else min(index+1,length-1)
            return mix(samples[index],samples[next],(wrapped-index).toFloat())
        }
        // Two overlapping Hann grains follow the source playhead while their
        // internal read rates set pitch independently of transport speed.
        val value = if (pitchRatio == speed) read(position) else {
            val hop = .024
            val clock = sourceTime/speed
            val phase = clock/hop - floor(clock/hop)
            val offset = (pitchRatio-speed)*hop*audio.sampleRate
            val weight = (.5-.5*Math.cos(Math.PI*phase)).toFloat()
            mix(read(position+offset*(phase+1)),read(position+offset*phase),weight)
        }
        val ramp = min(if (fadeIn > 0) (elapsed/fadeIn).coerceIn(0.0,1.0) else 1.0,
            if (fadeOut > 0) ((duration-elapsed)/fadeOut).coerceIn(0.0,1.0) else 1.0)
        val side = when {
            channels < 2 -> 1f
            channel == 0 -> 1f-pan.coerceAtLeast(0f)
            else -> 1f+pan.coerceAtMost(0f)
        }
        return value * gain * ramp.toFloat() * side
    }
}
