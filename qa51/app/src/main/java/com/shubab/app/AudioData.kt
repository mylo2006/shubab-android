package com.shubab.app

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteOrder
import java.nio.channels.FileChannel

class AudioData(val samples: Array<Samples>, val sampleRate: Int) {
    constructor(samples: Array<FloatArray>, sampleRate: Int) :
        this(Array(samples.size) { Samples.wrap(samples[it]) }, sampleRate)

    val channels: Int get() = samples.size
    val frames: Int get() = samples.firstOrNull()?.size ?: 0
}

abstract class Samples internal constructor(val size: Int) : Iterable<Float> {
    val indices get() = 0 until size
    abstract operator fun get(index: Int): Float
    inline fun getOrElse(index: Int, fallback: (Int) -> Float): Float =
        if (index >= 0 && index < size) get(index) else fallback(index)
    override fun iterator(): Iterator<Float> = indices.asSequence().map { get(it) }.iterator()

    companion object {
        internal fun wrap(samples: FloatArray) = object : Samples(samples.size) {
            override fun get(index: Int) = samples[index]
        }
    }
}

internal abstract class SampleBuffer(val samples: Samples) {
    abstract operator fun set(index: Int, value: Float)

    companion object {
        fun allocate(directory: File?, frames: Int, check: () -> Unit): SampleBuffer {
            if (directory == null || frames == 0) {
                val data = FloatArray(frames)
                return object : SampleBuffer(Samples.wrap(data)) {
                    override fun set(index: Int, value: Float) { data[index] = value }
                }
            }
            val file = File.createTempFile("pcm-", ".cache", directory)
            try {
                // Reserve storage before mapping so disk exhaustion is reported as an I/O error.
                val zeroes = ByteArray(64 * 1024)
                file.outputStream().use { output ->
                    var remaining = frames.toLong() * Float.SIZE_BYTES
                    while (remaining > 0) {
                        check()
                        val count = minOf(remaining, zeroes.size.toLong()).toInt()
                        output.write(zeroes, 0, count)
                        remaining -= count
                    }
                }
                val buffer = RandomAccessFile(file, "rw").use {
                    it.channel.map(FileChannel.MapMode.READ_WRITE, 0, frames.toLong() * Float.SIZE_BYTES)
                        .order(ByteOrder.nativeOrder()).asFloatBuffer()
                }
                // Android/Linux keep this private mapping valid until its last reference is released.
                val samples = object : Samples(frames) {
                    override fun get(index: Int) = buffer.get(index)
                }
                return object : SampleBuffer(samples) {
                    override fun set(index: Int, value: Float) { buffer.put(index, value) }
                }
            } finally {
                file.delete()
            }
        }
    }
}
