package com.shubab.app

import sonic.Sonic
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

internal fun songPlaybackSpeed(requested: Float): Float =
    requested.takeIf(Float::isFinite)?.coerceIn(.5f,2f) ?: 1f

internal fun scaledSongFrames(frames: Int, speed: Float): Int =
    if (frames == 0) 0 else (frames/songPlaybackSpeed(speed).toDouble()).roundToInt().coerceAtLeast(1)

internal fun stretchSong(
    rate: Int, channels: Int, speed: Float, targetFrames: Int, keepPitch: Boolean,
    check: () -> Unit, source: ((FloatArray, Int) -> Unit) -> Unit, sink: (FloatArray, Int) -> Unit,
) {
    if (targetFrames == 0) return
    val sonic = Sonic(rate,channels).apply {
        if (keepPitch) setSpeed(speed) else setRate(speed)
        setPitch(1f)
    }
    val out = FloatArray(4096*channels)
    var written = 0
    fun drain() {
        while (written < targetFrames && sonic.samplesAvailable() > 0) {
            check()
            val n = sonic.readFloatFromStream(out,min(4096,targetFrames-written))
            if (n <= 0) break
            sink(out,n)
            written += n
        }
    }
    source { data, frames ->
        // Sonic accepts float samples but uses an internal 16-bit buffer; do not silently clip before export checks.
        require((0 until frames*channels).all { data[it].isFinite() && abs(data[it]) < 1f }) {
            "클리핑 위험 · 출력 음량을 낮추거나 리미터를 켜세요."
        }
        if (written < targetFrames) {
            sonic.writeFloatToStream(data,frames)
            drain()
        }
    }
    sonic.flushStream()
    drain()
    // Match the frame count declared in WAV/FLAC headers even when overlap-add ends a few frames early.
    out.fill(0f)
    while (written < targetFrames) {
        check()
        val n = min(4096,targetFrames-written)
        sink(out,n)
        written += n
    }
}
