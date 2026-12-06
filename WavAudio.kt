package com.shubab.app

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.tanh

data class AudioData(val samples: Array<FloatArray>, val sampleRate: Int) {
    val channels: Int get() = samples.size
    val frames: Int get() = samples.firstOrNull()?.size ?: 0
}

object WavAudio {
    fun read(input: InputStream): AudioData {
        val bytes = input.use { it.readBytes() }
        require(bytes.size >= 44) { "WAV 파일이 너무 짧습니다." }
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF" &&
                String(bytes, 8, 4, Charsets.US_ASCII) == "WAVE") {
            "현재는 PCM WAV 파일만 지원합니다."
        }

        var channels = 0
        var sampleRate = 0
        var bits = 0
        var format = 0
        var dataOffset = -1
        var dataSize = 0
        var p = 12
        while (p + 8 <= bytes.size) {
            val id = String(bytes, p, 4, Charsets.US_ASCII)
            val size = bb.getInt(p + 4).coerceAtLeast(0)
            val start = p + 8
            if (start + size > bytes.size) break
            when (id) {
                "fmt " -> {
                    format = bb.getShort(start).toInt() and 0xffff
                    channels = bb.getShort(start + 2).toInt() and 0xffff
                    sampleRate = bb.getInt(start + 4)
                    bits = bb.getShort(start + 14).toInt() and 0xffff
                }
                "data" -> { dataOffset = start; dataSize = size; break }
            }
            p = start + size + (size and 1)
        }
        require(format == 1) { "PCM 형식 WAV만 지원합니다. (압축/float WAV는 아직 미지원)" }
        require(channels in 1..2) { "모노 또는 스테레오 WAV만 지원합니다." }
        require(sampleRate in 8000..192000) { "지원하지 않는 샘플레이트입니다." }
        require(bits == 16 || bits == 24 || bits == 32) { "16/24/32-bit PCM WAV만 지원합니다." }
        require(dataOffset >= 0 && dataSize > 0) { "WAV 데이터 영역을 찾지 못했습니다." }

        val bytesPerSample = bits / 8
        val frames = dataSize / (channels * bytesPerSample)
        val result = Array(channels) { FloatArray(frames) }
        var offset = dataOffset
        for (i in 0 until frames) {
            for (ch in 0 until channels) {
                val value = when (bits) {
                    16 -> (bb.getShort(offset).toInt() / 32768f).also { offset += 2 }
                    24 -> {
                        var v = (bytes[offset].toInt() and 0xff) or
                                ((bytes[offset + 1].toInt() and 0xff) shl 8) or
                                ((bytes[offset + 2].toInt()) shl 16)
                        if (v and 0x800000 != 0) v = v or -0x1000000
                        offset += 3
                        v / 8388608f
                    }
                    else -> (bb.getInt(offset) / 2147483648f).also { offset += 4 }
                }
                result[ch][i] = value.coerceIn(-1f, 1f)
            }
        }
        return AudioData(result, sampleRate)
    }

    fun writePcm16(audio: AudioData): ByteArray {
        val channels = audio.channels
        val dataSize = audio.frames * channels * 2
        val out = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        fun putAscii(s: String) = out.put(s.toByteArray(Charsets.US_ASCII))
        putAscii("RIFF"); out.putInt(36 + dataSize); putAscii("WAVE")
        putAscii("fmt "); out.putInt(16); out.putShort(1); out.putShort(channels.toShort())
        out.putInt(audio.sampleRate); out.putInt(audio.sampleRate * channels * 2)
        out.putShort((channels * 2).toShort()); out.putShort(16)
        putAscii("data"); out.putInt(dataSize)
        for (i in 0 until audio.frames) for (ch in 0 until channels) {
            val v = (audio.samples[ch][i].coerceIn(-1f, 1f) * 32767f).toInt()
            out.putShort(v.toShort())
        }
        return out.array()
    }
}

/**
 * Experimental vocal-oriented effect chain.
 * It preserves timing and the source's main pitch contour. It is not source separation
 * or a neural voice-conversion model.
 */
object VocalDsp {
    fun process(input: AudioData, synth: Float, grain: Float, ring: Float): AudioData {
        val n = input.frames
        if (n == 0) return input
        val s = synth.coerceIn(0f, 1f)
        val g = grain.coerceIn(0f, 1f)
        val r = ring.coerceIn(0f, 1f)
        val output = Array(input.channels) { FloatArray(n) }

        for (ch in 0 until input.channels) {
            val src = input.samples[ch]
            val dst = output[ch]
            val delayMax = (input.sampleRate * 0.012).toInt().coerceAtLeast(2)
            val delay = FloatArray(delayMax + 2)
            var write = 0
            var phase = 0.0
            var hold = 0f
            val holdEvery = (1 + (g * 90f).toInt()).coerceAtLeast(1)
            for (i in 0 until n) {
                val x = src[i]
                phase += 2.0 * PI * (42.0 + 38.0 * s) / input.sampleRate
                if (phase > 2.0 * PI) phase -= 2.0 * PI
                val carrier = sin(phase).toFloat()

                delay[write] = x
                val lfo = (0.5 + 0.5 * sin(2.0 * PI * (0.18 + 1.6 * s) * i / input.sampleRate)).toFloat()
                val readDelay = (2 + lfo * delayMax).toInt().coerceIn(1, delayMax)
                val readIndex = (write - readDelay + delay.size) % delay.size
                val modulated = delay[readIndex]

                if (i % holdEvery == 0) hold = x
                val granular = x * (1f - g) + hold * g

                val ringed = x * (1f - r) + (x * carrier) * r
                val colored = ringed * (1f - s * 0.42f) + modulated * (s * 0.42f)
                val mixed = colored * (1f - g * 0.25f) + granular * (g * 0.25f)
                dst[i] = (tanh(mixed * (1f + s * 1.4f)) / tanh(1f + s * 1.4f)).toFloat()
                write = (write + 1) % delay.size
            }
        }
        return AudioData(output, input.sampleRate)
    }
}
