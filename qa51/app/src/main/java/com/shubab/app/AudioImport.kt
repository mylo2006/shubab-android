package com.shubab.app

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import net.sourceforge.jaad.aac.Decoder
import org.jflac.FLACDecoder

internal fun displayName(context: Context, uri: Uri): String =
    context.contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Audio"

internal object AudioImport {
    fun read(context: Context, uri: Uri, check: () -> Unit): AudioData {
        val name = displayName(context,uri)
        val flac = name.endsWith(".flac",true) || context.contentResolver.getType(uri) == "audio/flac"
        val mp4 = name.endsWith(".m4a",true) || name.endsWith(".mp4",true)
        if (name.endsWith(".wav",true)) {
            try {
                return requireNotNull(context.contentResolver.openInputStream(uri)).use {
                    WavAudio.read(it,context.cacheDir,check)
                }
            } catch (_: IllegalArgumentException) { /* For other WAV layouts, try the platform decoder. */ }
        }
        val pcm = File.createTempFile("decoded-", ".pcm", context.cacheDir)
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        try {
            var channels = 0
            var rate = 0
            var written = 0L
            pcm.outputStream().buffered(128*1024).use { file ->
                val bytes = ByteBuffer.allocate(64*1024).order(ByteOrder.LITTLE_ENDIAN)
                fun push(sample: Float) {
                    bytes.putFloat(if (sample.isFinite()) sample else 0f)
                    written += 4
                    require(written <= 512L*1024*1024) { "디코딩 한도 512 MiB / Decode limit 512 MiB" }
                    if (!bytes.hasRemaining()) { file.write(bytes.array()); bytes.clear() }
                }
                fun append(buffer: ByteBuffer, encoding: Int) {
                    buffer.order(ByteOrder.LITTLE_ENDIAN)
                    while (buffer.hasRemaining()) {
                        val sample = when (encoding) {
                            AudioFormat.ENCODING_PCM_FLOAT -> buffer.float
                            AudioFormat.ENCODING_PCM_8BIT -> ((buffer.get().toInt() and 255)-128)/128f
                            AudioFormat.ENCODING_PCM_16BIT -> buffer.short/32768f
                            AudioFormat.ENCODING_PCM_24BIT_PACKED ->
                                ((buffer.get().toInt() and 255) or ((buffer.get().toInt() and 255) shl 8) or
                                    (buffer.get().toInt() shl 16))/8388608f
                            AudioFormat.ENCODING_PCM_32BIT -> buffer.int/2147483648f
                            else -> error("지원하지 않는 PCM / Unsupported decoder PCM: $encoding")
                        }
                        push(sample)
                    }
                }
                if (flac) {
                    requireNotNull(context.contentResolver.openInputStream(uri)).buffered(128*1024).use { input ->
                        val reader = FLACDecoder(input)
                        reader.readMetadata()
                        val info = requireNotNull(reader.streamInfo)
                        rate = info.sampleRate
                        channels = info.channels
                        require(channels in 1..8 && info.bitsPerSample in 4..24)
                        val scale = (1 shl (info.bitsPerSample-1)).toFloat()
                        while (true) {
                            check()
                            val frame = reader.readNextFrame() ?: break
                            val data = reader.channelData
                            for (i in 0 until frame.header.blockSize) for (ch in 0 until channels)
                                push(data[ch].output[i]/scale)
                        }
                        require(reader.badFrames == 0 && (info.totalSamples == 0L || written == info.totalSamples*channels*4)) {
                            "FLAC 프레임이 손상되었습니다 / Invalid FLAC frames"
                        }
                    }
                } else {
                    extractor.setDataSource(context,uri,null)
                    val track = (0 until extractor.trackCount).firstOrNull {
                        extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
                    } ?: error("오디오 트랙 없음 / No audio track")
                    extractor.selectTrack(track)
                    val source = extractor.getTrackFormat(track)
                    val mime = requireNotNull(source.getString(MediaFormat.KEY_MIME))
                    channels = source.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    rate = source.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    val csd = source.getByteBuffer("csd-0")?.duplicate()
                    if (mime == MediaFormat.MIMETYPE_AUDIO_AAC && mp4 && csd != null) {
                        val header = ByteArray(csd.remaining()).also { csd.get(it) }
                        val decoder = requireNotNull(Decoder.create(header))
                        val packet = ByteBuffer.allocate(64*1024)
                        val durationUs = if (source.containsKey(MediaFormat.KEY_DURATION)) source.getLong(MediaFormat.KEY_DURATION) else 0L
                        while (true) {
                            check()
                            packet.clear()
                            val length = extractor.readSampleData(packet,0)
                            if (length < 0) break
                            require(length <= packet.capacity()) { "AAC 프레임 크기 오류 / AAC frame exceeds buffer" }
                            val timeUs = extractor.sampleTime
                            val frame = packet.array().copyOf(length)
                            decoder.decodeFrame(frame) { data, frames, sampleRate ->
                                if (written == 0L) { channels = data.size; rate = sampleRate }
                                require(channels == data.size && rate == sampleRate && channels in 1..8)
                                val skip = (maxOf(-timeUs,0L)*rate/1_000_000L).coerceAtMost(frames.toLong()).toInt()
                                val left = if (durationUs > 0) (durationUs*rate/1_000_000L-written/(4*channels))
                                    .coerceIn(0L,(frames-skip).toLong()).toInt() else frames-skip
                                for (i in skip until skip+left) for (ch in 0 until channels) {
                                    val samples = data[ch]
                                    push(samples[samples.size*i/frames]/32768f)
                                }
                            }
                            extractor.advance()
                        }
                    } else if (mime == MediaFormat.MIMETYPE_AUDIO_RAW) {
                        val chunk = ByteBuffer.allocate(1024*1024)
                        while (true) {
                            check()
                            chunk.clear()
                            val size = extractor.readSampleData(chunk,0)
                            if (size < 0) break
                            chunk.position(0); chunk.limit(size)
                            append(chunk,source.integerOr(MediaFormat.KEY_PCM_ENCODING,AudioFormat.ENCODING_PCM_16BIT))
                            extractor.advance()
                        }
                    } else {
                        // Decode in the platform codec's native PCM format. Some older
                        // OMX codecs fail natively when asked for PCM float explicitly.
                        val codec = MediaCodec.createDecoderByType(mime)
                        decoder = codec
                        codec.configure(source,null,null,0)
                        codec.start()
                        var sentEnd = false
                        var encoding = AudioFormat.ENCODING_PCM_16BIT
                        val info = MediaCodec.BufferInfo()
                        var lastProgress = System.nanoTime()
                        while (true) {
                            check()
                            if (!sentEnd) {
                                val i = codec.dequeueInputBuffer(10_000)
                                if (i >= 0) {
                                    val input = requireNotNull(codec.getInputBuffer(i))
                                    val size = extractor.readSampleData(input,0)
                                    sentEnd = size < 0
                                    codec.queueInputBuffer(i,0,size.coerceAtLeast(0),if (sentEnd) 0 else extractor.sampleTime,
                                        if (sentEnd) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                                    if (!sentEnd) extractor.advance()
                                    lastProgress = System.nanoTime()
                                }
                            }
                            when (val output = codec.dequeueOutputBuffer(info,10_000)) {
                                MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                                    val format = codec.outputFormat
                                    val nextChannels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                                    val nextRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                                    require(written == 0L || (nextRate == rate && nextChannels == channels)) {
                                        "오디오 형식이 중간에 바뀝니다 / Audio format changes mid-stream"
                                    }
                                    channels = nextChannels; rate = nextRate
                                    encoding = format.integerOr(MediaFormat.KEY_PCM_ENCODING,AudioFormat.ENCODING_PCM_16BIT)
                                }
                                else -> if (output >= 0) {
                                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                                        val data = requireNotNull(codec.getOutputBuffer(output))
                                        data.position(info.offset); data.limit(info.offset+info.size)
                                        append(data,encoding)
                                    }
                                    codec.releaseOutputBuffer(output,false)
                                    lastProgress = System.nanoTime()
                                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                                }
                            }
                            check(System.nanoTime()-lastProgress < 15_000_000_000L) { "디코더 시간 초과 / Decoder timed out" }
                        }
                    }
                }
                file.write(bytes.array(),0,bytes.position())
            }
            require(rate in 8000..192000 && channels in 1..8 && written > 0 && written % (4*channels) == 0L) {
                "지원하지 않는 오디오 구성 / Unsupported audio layout"
            }
            val length = (written/(4*channels)).toInt()
            val data = RandomAccessFile(pcm,"r").use {
                it.channel.map(FileChannel.MapMode.READ_ONLY,0,written).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
            }
            // Preserve mono/stereo. Multichannel is downmixed in float without another file copy.
            val outputs = minOf(2,channels)
            return AudioData(Array<Samples>(outputs) { ch ->
                object : Samples(length) {
                    override fun get(index: Int): Float {
                        val frame = index*channels
                        if (channels <= 2) return data.get(frame+ch)
                        var value = data.get(frame+ch)
                        var total = 1f
                        for (other in 2 until channels) {
                            val weight = if (other == 2) .707f else .35f
                            if (other <= 3 || other%2 == ch) {
                                value += weight*data.get(frame+other)
                                total += weight
                            }
                        }
                        return value/total
                    }
                }
            },rate)
        } finally {
            try { decoder?.release() } finally {
                extractor.release()
                pcm.delete()
            }
        }
    }

    private fun MediaFormat.integerOr(key: String, fallback: Int) =
        if (containsKey(key)) getInteger(key) else fallback
}
