package com.shubab.app

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtException
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.File
import java.io.RandomAccessFile
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.math.*
import org.jtransforms.fft.DoubleFFT_1D

object Separation {
    private const val modelUrl = "https://github.com/TRvlvr/model_repo/releases/download/all_public_uvr_models/Kim_Vocal_2.onnx"
    private const val modelHash = "ce74ef3b6a6024ce44211a07be9cf8bc6d87728cc852a68ab34eb8e58cde9c8b"
    private const val modelBytes = 66759214L
    private const val rate = 44100
    private const val size = 7680
    private const val hop = 1024
    private const val bins = 3072
    private enum class Segment(val columns: Int, val overlap: Int, val hash: String) {
        STANDARD(128, 24576, "a449481d8763e49dcfd7444aa7c8370e3a0e9e1601df854d005b940361ff62fa"),
        LOW_MEMORY(64, 12288, "5ec4a2ec054fc066a93efdda15bfde12bb6eca3915de314f96ca1b2eaea80887");

        val nameOnDisk get() = "Kim_Vocal_2-$columns.onnx"
    }

    // Final byte of the original time dimension varint for each verified tensor shape.
    private val timeDimensionOffsets = longArrayOf(66_759_163, 66_759_209)

    fun model(directory: File, check: () -> Unit, progress: (Int) -> Unit): File {
        val destination = File(directory, "Kim_Vocal_2.onnx")
        if (destination.exists() && digest(destination) == modelHash) return destination
        val partial = File.createTempFile("kim-vocal-", ".download", directory)
        try {
            val connection = URL(modelUrl).openConnection()
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.getInputStream().use { input ->
                partial.outputStream().use { out ->
                    val data = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        check()
                        val count = input.read(data)
                        if (count == -1) break
                        total += count
                        require(total <= modelBytes) { "모델 크기 오류 / Unexpected model size" }
                        out.write(data, 0, count)
                        progress((total * 100 / modelBytes).toInt())
                    }
                }
            }
            require(digest(partial) == modelHash) { "모델 검증 실패 / Model checksum mismatch" }
            check(partial.renameTo(destination)) { "모델 저장 실패 / Could not save model" }
            return destination
        } finally {
            partial.delete()
        }
    }

    private fun digest(file: File): String {
        val sha = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val block = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(block)
                if (count < 0) break
                sha.update(block, 0, count)
            }
        }
        return sha.digest().joinToString("") { "%02x".format(it) }
    }

    private fun compactModel(model: File, cache: File, segment: Segment, check: () -> Unit): File {
        val destination = File(cache, segment.nameOnDisk)
        if (destination.isFile && digest(destination) == segment.hash) return destination
        val partial = File.createTempFile("kim-vocal-compact-", ".download", cache)
        try {
            model.inputStream().use { input ->
                partial.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        check()
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                    }
                }
            }
            require(digest(partial) == modelHash) { "모델 검증 실패 / Model checksum mismatch" }
            // This fully convolutional graph accepts the shorter shape without changing any learned weights.
            RandomAccessFile(partial, "rw").use { file ->
                for (position in timeDimensionOffsets) {
                    file.seek(position - 1)
                    require(file.readUnsignedShort() == 0x8002)
                    file.seek(position - 1)
                    // Keep the protobuf field length fixed, including the 64-column variant.
                    file.writeByte(0x80 or (segment.columns and 0x7f))
                    file.writeByte(segment.columns ushr 7)
                }
            }
            require(digest(partial) == segment.hash) { "분리 모델 변환 오류 / Invalid compact model" }
            check(partial.renameTo(destination)) { "모델 저장 실패 / Could not save model" }
            return destination
        } finally {
            partial.delete()
        }
    }

    fun split(
        input: AudioData,
        model: File,
        cache: File = model.absoluteFile.parentFile!!,
        check: () -> Unit = {},
        lowMemory: Boolean = false,
        progress: (Int) -> Unit = {},
    ): Pair<AudioData, AudioData> {
        require(input.frames.toLong() <= 300L * input.sampleRate) {
            "분리는 최대 5분 / Separation supports up to 5 minutes"
        }
        if (lowMemory) return infer(input, model, cache, Segment.LOW_MEMORY, check, progress)
        try {
            return infer(input, model, cache, Segment.STANDARD, check, progress)
        } catch (e: OrtException) {
            val message = e.message.orEmpty().lowercase()
            if (listOf("failed to allocate", "out of memory", "bad_alloc", "not enough memory")
                    .none { it in message }) throw e
        } catch (_: OutOfMemoryError) {
            // Retry with a smaller model input after the first session and its tensors close.
        }
        check()
        progress(0)
        return infer(input, model, cache, Segment.LOW_MEMORY, check, progress)
    }

    private fun infer(input: AudioData, model: File, cache: File, segment: Segment,
        check: () -> Unit, progress: (Int) -> Unit): Pair<AudioData, AudioData> {
        val compact = compactModel(model, cache, segment, check)
        val columns = segment.columns
        val overlap = segment.overlap
        val length = hop * (columns - 1)
        val step = length - size - overlap
        val mono = input.channels == 1
        val source = resample(input, rate, 2, cache, check)
        val isolated = Array(input.channels) { SampleBuffer.allocate(cache, source.frames, check) }
        val fft = DoubleFFT_1D(size.toLong())
        val window = DoubleArray(size) { 0.5 - 0.5 * cos(2 * PI * it / size) }
        val spectrum = DoubleArray(size * 2)
        val windowSquared = FloatArray(size) { (window[it] * window[it]).toFloat() }
        val shape = longArrayOf(1, 4, bins.toLong(), columns.toLong())
        fun tensorBuffer() = ByteBuffer.allocateDirect(4 * bins * columns * Float.SIZE_BYTES)
            .order(ByteOrder.nativeOrder()).asFloatBuffer()
        val slab = tensorBuffer()
        val prediction = tensorBuffer()
        val scratch = FloatArray(length)
        val norm = FloatArray(length)
        val env = OrtEnvironment.getEnvironment()
        OrtSession.SessionOptions().use { options ->
            options.setIntraOpNumThreads(1)
            options.setMemoryPatternOptimization(false)
            options.setCPUArenaAllocator(false)
            options.addConfigEntry("session.disable_prepacking", "1")
            env.createSession(compact.absolutePath, options).use { session ->
                OnnxTensor.createTensor(env, slab, shape).use { inputTensor ->
                    OnnxTensor.createTensor(env, prediction, shape).use { outputTensor ->
                        val inputs = mapOf(session.inputNames.single() to inputTensor)
                        val outputs = mapOf(session.outputNames.single() to outputTensor)
                        for (start in 0 until source.frames step step) {
                            check()
                            val offset = start - size / 2
                            for (channel in 0..1) for (t in 0 until columns) {
                                val center = offset + t * hop
                                for (i in 0 until size) {
                                    var position = center + i - size / 2
                                    if (position < offset) position = 2 * offset - position
                                    if (position >= offset + length) position = 2 * (offset + length - 1) - position
                                    spectrum[i] = source.samples[channel].getOrElse(position) { 0f } * window[i]
                                }
                                fft.realForwardFull(spectrum)
                                for (bin in 0 until bins) {
                                    val index = (2 * channel * bins + bin) * columns + t
                                    slab.put(index, if (bin < 3) 0f else spectrum[2 * bin].toFloat())
                                    slab.put(index + bins * columns, if (bin < 3) 0f else spectrum[2 * bin + 1].toFloat())
                                }
                            }
                            session.run(inputs, outputs).use {
                                for (channel in 0..1) {
                                    check()
                                    scratch.fill(0f)
                                    norm.fill(0f)
                                    for (t in 0 until columns) {
                                        val position = t * hop - size / 2
                                        spectrum.fill(0.0)
                                        for (bin in 0 until bins) {
                                            val index = (2 * channel * bins + bin) * columns + t
                                            val re = prediction.get(index).toDouble()
                                            val im = prediction.get(index + bins * columns).toDouble()
                                            spectrum[2 * bin] = re
                                            spectrum[2 * bin + 1] = if (bin == 0) 0.0 else im
                                            if (bin > 0) {
                                                spectrum[2 * (size - bin)] = re
                                                spectrum[2 * (size - bin) + 1] = -im
                                            }
                                        }
                                        fft.complexInverse(spectrum, true)
                                        for (i in max(0, -position) until min(size, length - position)) {
                                            val j = position + i
                                            scratch[j] += (spectrum[2 * i] * window[i]).toFloat()
                                            norm[j] += windowSquared[i]
                                        }
                                    }
                                    val target = isolated[if (mono) 0 else channel]
                                    val end = min(start + step + overlap, source.frames)
                                    for (i in start until end) {
                                        val position = i - offset
                                        val fadeIn = if (start == 0) 1f else ((i - start).toFloat() / overlap).coerceAtMost(1f)
                                        val fadeOut = if (start + step >= source.frames) 1f else
                                            ((start + step + overlap - i).toFloat() / overlap).coerceAtMost(1f)
                                        val value = scratch[position] / norm[position].coerceAtLeast(0.001f)
                                        target[i] = target.samples[i] + value * fadeIn * fadeOut * if (mono) 0.5045f else 1.009f
                                    }
                                }
                            }
                            progress(((start.toLong() + step) * 100 / source.frames).toInt().coerceAtMost(100))
                        }
                    }
                }
            }
        }
        val vocal = resample(AudioData(Array(input.channels) { isolated[it].samples }, rate),
            input.sampleRate, input.channels, cache, check, input.frames)
        val backing = AudioData(Array(input.channels) { channel ->
            val mix = input.samples[channel]
            val voice = vocal.samples[channel]
            object : Samples(input.frames) {
                override fun get(index: Int) = mix[index] - voice[index]
            }
        }, input.sampleRate)
        return vocal to backing
    }

    private fun resample(audio: AudioData, rate: Int, channels: Int, cache: File, check: () -> Unit,
        frames: Int = (audio.frames.toDouble() * rate / audio.sampleRate).roundToInt()): AudioData {
        if (rate == audio.sampleRate && frames == audio.frames) {
            return if (channels == audio.channels) audio else AudioData(Array(channels) { audio.samples[0] }, rate)
        }
        val ratio = audio.sampleRate.toDouble() / rate
        val cutoff = min(1.0, 1 / ratio)
        val radius = (12 / cutoff).roundToInt()
        val phases = 256
        val kernel = Array(phases) { phase ->
            DoubleArray(radius * 2) { tap ->
                val x = tap - radius + 1 - phase.toDouble() / phases
                val angular = PI * x * cutoff
                val sinc = if (abs(angular) < 1e-8) 1.0 else sin(angular) / angular
                sinc * cutoff * (0.5 + 0.5 * cos(PI * x / radius))
            }
        }
        val result = Array(min(channels, audio.channels)) { channel ->
            val src = audio.samples[min(channel, audio.channels - 1)]
            val output = SampleBuffer.allocate(cache, frames, check)
            for (index in 0 until frames) {
                if (index % 4096 == 0) check()
                val position = index * ratio
                val base = position.toInt()
                val weights = kernel[((position - base) * phases).toInt().coerceIn(0, phases - 1)]
                var value = 0.0
                for (tap in weights.indices) value += src.getOrElse(base + tap - radius + 1) { 0f } * weights[tap]
                output[index] = value.toFloat()
            }
            output.samples
        }
        return AudioData(Array(channels) { result[min(it, result.lastIndex)] }, rate)
    }
}
