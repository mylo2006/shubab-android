package com.shubab.app

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.PlaybackParams
import java.io.DataOutputStream
import java.io.OutputStream
import kotlinx.coroutines.*
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.min

internal data class PlaybackLoop(val start: Int, val end: Int) {
    init { require(start >= 0 && end > start) }
}

/** Maps a continuously increasing AudioTrack clock onto the shared source timeline. */
internal class PlaybackClock(initial: Int) {
    private data class Span(val outputFrame: Long, val sourceFrame: Int)
    private val spans = ArrayDeque<Span>().apply { add(Span(0,initial)) }

    fun jump(outputFrame: Long, sourceFrame: Int) {
        if (spans.last().outputFrame == outputFrame) spans.removeLast()
        spans.add(Span(outputFrame,sourceFrame))
    }

    fun at(outputFrame: Long, length: Int): Int {
        while (spans.size > 1 && spans[1].outputFrame <= outputFrame) spans.removeFirst()
        val current = spans.first()
        return (current.sourceFrame + (outputFrame-current.outputFrame).coerceAtLeast(0))
            .coerceIn(0,length.toLong()).toInt()
    }
}

internal class AudioPlayer(
    private val scope: CoroutineScope,
    private val onPlaybackPcm: ((FloatArray, Int) -> Unit)? = null,
) {
    @Volatile var settings = Fx()
    @Volatile var position = 0
    @Volatile var playing = false
        private set
    @Volatile var repeat = false
    @Volatile var loop: PlaybackLoop? = null
    @Volatile var compareOriginal = false
    private val seekRequest = AtomicReference<Int>()
    private var playback: Job? = null

    fun seek(frame: Int) {
        position = frame.coerceAtLeast(0)
        if (playing) seekRequest.set(position)
    }

    fun stop() {
        playing = false
        seekRequest.set(null)
        playback?.cancel()
    }

    fun start(vocal: AudioData, backing: AudioData?, original: AudioData? = null, error: (String) -> Unit) {
        val previous = playback
        stop()
        val channels = maxOf(vocal.channels, backing?.channels ?: 1)
        val frames = mixFrames(vocal, backing)
        if (frames == 0) return
        if (position >= frames) position = 0
        playing = true
        playback = scope.launch(Dispatchers.IO) {
            var track: AudioTrack? = null
            var blocks = 0
            var maximumWork = 0L
            var totalWork = 0L
            var overBudget = 0
            try {
                previous?.join()
                ensureActive()
                val rate = vocal.sampleRate
                val mask = if (channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
                val encoding = AudioFormat.ENCODING_PCM_FLOAT
                val minimum = AudioTrack.getMinBufferSize(rate, mask, encoding)
                require(minimum > 0) { "지원하지 않는 재생 형식" }
                val frameBytes = channels * Float.SIZE_BYTES
                val minimumFrames = (minimum + frameBytes - 1) / frameBytes
                val initialFrames = maxOf((minimumFrames*1.20f).toInt()+1, rate/6, 2048)
                val capacity = maxOf(initialFrames, rate*35/100)
                val audio = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
                    .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setChannelMask(mask)
                        .setEncoding(encoding).build())
                    .setBufferSizeInBytes(capacity*frameBytes)
                    .setTransferMode(AudioTrack.MODE_STREAM).build()
                track = audio
                audio.setBufferSizeInFrames(initialFrames)
                val blockFrames = 512
                val buffer = FloatArray(blockFrames * channels)
                val fadeFrames = (rate / 200).coerceAtLeast(1)
                var fadeIn = 0
                var dsp = LiveDsp(vocal, backing, original)
                var cursor = position
                var clock = PlaybackClock(cursor)
                var queuedFrames = 0L
                var started = false
                var sampleOffset = 0
                var sampleCount = 0
                var blockEnd = cursor
                var prefill = minOf(rate*65/1000, audio.bufferSizeInFrames-blockFrames).coerceAtLeast(blockFrames)
                var lastUnderruns = 0
                var drainStart = 0L
                var lastRequestedSpeed = 1f
                var lastPitch = 1f

                fun head(): Long = audio.playbackHeadPosition.toLong() and 0xffffffffL
                fun setPosition() {
                    if (started && seekRequest.get() == null) position = clock.at(head(),frames)
                }
                fun flushTo(target: Int) {
                    audio.pause()
                    audio.flush()
                    started = false
                    drainStart = 0L
                    cursor = target
                    clock = PlaybackClock(target)
                    queuedFrames = 0
                    sampleOffset = 0
                    sampleCount = 0
                    fadeIn = fadeFrames
                    dsp = LiveDsp(vocal,backing,original)
                }

                while (isActive) {
                    seekRequest.getAndSet(null)?.let { flushTo(it.coerceIn(0,frames-1)) }
                    val region = loop?.takeIf { it.end <= frames }
                    val limit = region?.end ?: frames
                    if (sampleOffset == sampleCount) {
                        if (cursor >= limit) {
                            if (region != null || repeat) {
                                cursor = region?.start ?: 0
                                clock.jump(queuedFrames,cursor)
                                dsp = LiveDsp(vocal,backing,original)
                                fadeIn = fadeFrames
                            } else {
                                if (!started || head() >= queuedFrames || (drainStart != 0L && System.nanoTime()-drainStart > 2_000_000_000L)) {
                                    if (seekRequest.get() == null) position = frames
                                    break
                                }
                                if (drainStart == 0L) drainStart = System.nanoTime()
                                setPosition()
                                delay(5)
                                continue
                            }
                        }
                        val count = min(blockFrames,limit-cursor)
                        val mark = System.nanoTime()
                        dsp.floatBlock(cursor,count,settings,buffer,compareOriginal)
                        for (frame in 0 until count) {
                            val inGain = if (fadeIn > 0) 1f - fadeIn--.toFloat()/fadeFrames else 1f
                            val outGain = if (region != null || repeat)
                                ((limit-cursor-frame).toFloat()/fadeFrames).coerceAtMost(1f) else 1f
                            for (channel in 0 until channels) {
                                val i = frame*channels+channel
                                buffer[i] = (buffer[i]*inGain*outGain).coerceIn(-1f,1f)
                            }
                        }
                        val elapsed = System.nanoTime()-mark
                        blocks++
                        totalWork += elapsed
                        if (elapsed*rate > count*1_000_000_000L) overBudget++
                        maximumWork = maxOf(maximumWork,elapsed)
                        sampleOffset = 0
                        sampleCount = count*channels
                        blockEnd = cursor+count
                    }
                    if (seekRequest.get() != null) continue
                    val written = audio.write(buffer,sampleOffset,sampleCount-sampleOffset,AudioTrack.WRITE_NON_BLOCKING)
                    check(written >= 0) { "AudioTrack $written" }
                    sampleOffset += written
                    queuedFrames += written/channels
                    if (!started && (queuedFrames >= prefill || sampleOffset == sampleCount && blockEnd >= limit)) {
                        audio.play()
                        started = true
                    }
                    if (started) {
                        val speed = if (compareOriginal) 1f else songPlaybackSpeed(settings.songSpeed)
                        val pitch = if (settings.songKeepPitch) 1f else speed
                        if (speed != lastRequestedSpeed || pitch != lastPitch) {
                            lastPitch = pitch
                            lastRequestedSpeed = speed
                            try {
                                audio.playbackParams = PlaybackParams().allowDefaults().setPitch(pitch).setSpeed(speed)
                                    .setAudioFallbackMode(PlaybackParams.AUDIO_FALLBACK_MODE_FAIL)
                            } catch (_: IllegalArgumentException) {
                                withContext(Dispatchers.Main) { error("이 기기에서 선택한 속도로 미리 듣지 못했어요.") }
                            } catch (_: IllegalStateException) {
                                withContext(Dispatchers.Main) { error("재생 속도를 바꾸지 못했어요. 다시 재생해 주세요.") }
                            }
                        }
                    }
                    if (sampleOffset == sampleCount) {
                        onPlaybackPcm?.invoke(buffer,sampleCount)
                        cursor = blockEnd
                    }
                    setPosition()
                    val underruns = audio.underrunCount
                    if (started && underruns >= lastUnderruns+3) {
                        val current = audio.bufferSizeInFrames
                        val target = minOf(audio.bufferCapacityInFrames, current+blockFrames)
                        if (target > current) {
                            val applied = audio.setBufferSizeInFrames(target)
                            if (applied > current) prefill = minOf(applied-blockFrames, prefill+applied-current)
                        }
                        lastUnderruns = underruns
                    }
                    if (written == 0) delay(2)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { error(e.message ?: e.javaClass.simpleName) }
            } finally {
                track?.let {
                    if (blocks > 0) android.util.Log.i("ShubabPlayback",
                        "blocks=$blocks meanDspUs=${totalWork / blocks / 1000} maxDspUs=${maximumWork / 1000} underruns=${it.underrunCount} overBudget=$overBudget bufferFrames=${it.bufferSizeInFrames}")
                    it.release()
                }
                if (isActive) playing = false
            }
        }
    }
}

internal fun mixFrames(vocal: AudioData, backing: AudioData?): Int {
    if (backing == null) return vocal.frames
    val frames = (backing.frames.toLong() * vocal.sampleRate + backing.sampleRate - 1) / backing.sampleRate
    return maxOf(vocal.frames, frames.toInt())
}

internal fun exportWav(
    stream: OutputStream, vocal: AudioData, backing: AudioData?, settings: Fx, check: () -> Unit,
) {
    val dsp = LiveDsp(vocal, backing)
    val out = DataOutputStream(stream.buffered())
    fun le(value: Int) = out.writeInt(Integer.reverseBytes(value))
    fun sh(value: Int) = out.writeShort(java.lang.Short.reverseBytes(value.toShort()).toInt())
    val size = dsp.frames * dsp.channels * 2
    out.writeBytes("RIFF"); le(size + 36); out.writeBytes("WAVEfmt ")
    le(16); sh(1); sh(dsp.channels); le(dsp.rate); le(dsp.rate * dsp.channels * 2)
    sh(dsp.channels * 2); sh(16); out.writeBytes("data"); le(size)
    val buffer = ShortArray(512 * dsp.channels)
    for (i in 0 until dsp.frames step 512) {
        check()
        val count = minOf(512, dsp.frames - i)
        dsp.block(i, count, settings, buffer)
        for (j in 0 until count * dsp.channels) sh(buffer[j].toInt())
    }
    out.flush()
}
