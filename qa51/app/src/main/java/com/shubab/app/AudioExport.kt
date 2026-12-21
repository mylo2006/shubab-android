package com.shubab.app

import de.sciss.jump3r.mp3.*
import de.sciss.jump3r.mpg.Common
import de.sciss.jump3r.mpg.Interface
import de.sciss.jump3r.mpg.MPGLib
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.OutputStream
import kotlin.math.*

internal enum class ExportFormat(val ext: String, val mime: String, val bits: Int) {
    WAV16("wav", "audio/wav", 16), WAV24("wav", "audio/wav", 24), WAV32_FLOAT("wav", "audio/wav", 32),
    FLAC16("flac", "audio/flac", 16), FLAC24("flac", "audio/flac", 24),
    MP3_192("mp3", "audio/mpeg", 192), MP3_256("mp3", "audio/mpeg", 256), MP3_320("mp3", "audio/mpeg", 320),
}

internal data class ExportSpec(val format: ExportFormat = ExportFormat.WAV16, val rate: Int = 0,
                               val vocalOnly: Boolean = false, val backingOnly: Boolean = false, val originalStem: Boolean = false) {
    init { require(!vocalOnly || !backingOnly) }
}

private const val ENCODE_BLOCK = 4096

private fun quantize(value: Float, bits: Int): Int {
    val scale = 1 shl (bits-1)
    return (value.toDouble()*scale).roundToLong().coerceIn(-scale.toLong(),scale-1L).toInt()
}

internal class MixRender(vocal: AudioData, backing: AudioData?, private val settings: Fx, spec: ExportSpec) {
    private val dsp = if (spec.backingOnly) {
        val stem = requireNotNull(backing) { "반주 파일을 먼저 불러오세요." }
        LiveDsp(AudioData(arrayOf(FloatArray(0)),stem.sampleRate),stem)
    }
        else LiveDsp(vocal, if (spec.vocalOnly) null else backing)
    private val fx = when {
        spec.originalStem -> Fx(bypass=true, vocal=1f, backing=1f)
        spec.backingOnly -> Fx(bypass = true, backing = settings.backing, backingFilter = settings.backingFilter,
            master = settings.master, reduction = settings.reduction, post = settings.post)
        spec.vocalOnly -> settings.copy(reduction = if (backing == null) settings.reduction else TrackReductionSettings(), stems = StemSwitches(), rhythm = RhythmSettings(bpm=settings.rhythm.bpm,startSeconds=settings.rhythm.startSeconds), clips = emptyList(), originalBoost=OriginalBoostSettings(), originalRhythm=OriginalRhythmInputs())
        else -> settings
    }
    val channels = dsp.channels
    val rate = spec.rate.takeIf { it != 0 } ?: dsp.rate
    // A full song with manual reverb should ring out instead of cutting
    // the room at the final source sample. A plain reverb+delay chain also
    // rings out. Do not extend stems, generated parts or other effect chains.
    private val tailFrames = fx.post.let { p ->
        val boundedDelay = !p.delayOn || p.delay.isFinite()
        val isolatedReverb = boundedDelay && p.reverbOn && p.reverb.isFinite() && p.reverb > 0f &&
            p.wet.isFinite() && p.wet > 0f && PostStage.REVERB in p.order && p.target != FxTarget.BACKING &&
            !p.smearOn && !p.chorusOn && !p.freezeOn && !p.granularOn &&
            !p.tremoloOn && !p.distortionOn && !p.glitchOn && !p.phaserOn && !p.flangerOn &&
            !p.pitchOn && !p.chopOn && !p.crushOn && !p.muffle.enabled && !p.doubleTrack.enabled
        // Do not introduce dry audio after the source end when a reference runs longer.
        fun contained(stem: AudioData?): Boolean = stem != null && stem.sampleRate > 0 &&
            stem.frames > 0 && stem.samples.all { it.size.toLong() * dsp.rate <= dsp.frames.toLong() * stem.sampleRate }
        val supportedBass = fx.originalBoost.extra(true) == 0f || contained(fx.originalRhythm.bass)
        val supportedDrums = fx.originalBoost.extra(false) == 0f || contained(fx.originalRhythm.drums)
        if (fx.wholeMixInput && !spec.vocalOnly && !spec.backingOnly && !spec.originalStem &&
            backing == null && fx.bypass && dsp.frames > 0 && isolatedReverb && fx.clips.isEmpty() &&
            fx.rhythm.bass.strength <= 0f && fx.rhythm.beat.strength <= 0f &&
            supportedBass && supportedDrums)
            {
                val room = ((.45f + .65f*p.reverb.coerceAtMost(1f))*dsp.rate).roundToInt()
                val amount = if (p.delayOn) p.delay.coerceIn(0f,1f) else 0f
                if (amount == 0f) room else {
                    val decay = POST_DELAY_FEEDBACK*amount
                    val repeats = if (decay <= .001f) 1 else 1+ceil(ln(.001f)/ln(decay)).toInt()
                    room + repeats*(dsp.rate*POST_DELAY_SECONDS).toInt().coerceAtLeast(1)
                }
            }
        else 0
    }
    private val renderFrames = Math.addExact(dsp.frames,tailFrames)
    private val sourceFrames = ((renderFrames.toLong()*rate+dsp.rate-1)/dsp.rate).toInt()
    private val tailFadeFrames = if (tailFrames == 0) 0 else min(tailFrames,(.15f*dsp.rate).roundToInt().coerceAtLeast(1))
    private val speed = if (spec.vocalOnly || spec.backingOnly || spec.originalStem) 1f else songPlaybackSpeed(settings.songSpeed)
    val frames = if (speed == 1f) sourceFrames else scaledSongFrames(sourceFrames,speed)
    private val source = FloatArray(512*channels)
    private val ring = FloatArray(128*channels)
    private val radius = 16
    private var sourceFrame = 0
    private val cutoff = min(1.0,rate.toDouble()/dsp.rate)*.94
    private val filters = if (rate == dsp.rate) emptyArray() else Array(256) { i ->
        val phase = i/256.0
        val coefficients = FloatArray(radius*2) { j ->
            val offset = j-radius+1-phase
            val weight = .5 + .5*cos(PI*offset/radius)
            val sinc = if (abs(offset)<1e-8) cutoff else sin(PI*offset*cutoff)/(PI*offset)
            (weight*sinc).toFloat()
        }
        val sum = coefficients.sum()
        for (j in coefficients.indices) coefficients[j] /= sum
        coefficients
    }

    fun blocks(check: () -> Unit, sink: (FloatArray,Int) -> Unit) {
        if (speed == 1f) sourceBlocks(check,sink)
        else stretchSong(rate,channels,speed,frames,settings.songKeepPitch,check,{ sourceBlocks(check,it) },sink)
    }

    private val tailSamples by lazy(LazyThreadSafetyMode.NONE) { FloatArray(512*channels) }

    private fun renderSource(start: Int,count: Int) {
        val body = (dsp.frames-start).coerceIn(0,count)
        if (body > 0) dsp.floatBlock(start,body,fx,source)
        if (body == count) return
        val remaining = count-body
        dsp.floatBlock(start+body,remaining,fx,tailSamples)
        for (i in 0 until remaining) {
            val left = renderFrames-1-(start+body+i)
            val t=(left.toFloat()/tailFadeFrames).coerceIn(0f,1f)
            val fade=t*t*(3f-2f*t)
            for (ch in 0 until channels) source[(body+i)*channels+ch]=tailSamples[i*channels+ch]*fade
        }
    }

    private fun sourceBlocks(check: () -> Unit, sink: (FloatArray,Int) -> Unit) {
        val buffer = FloatArray(ENCODE_BLOCK*channels)
        for (start in 0 until sourceFrames step ENCODE_BLOCK) {
            check()
            val count = min(ENCODE_BLOCK,sourceFrames-start)
            if (filters.isEmpty()) {
                for (i in 0 until count step 512) {
                    val block = min(512,count-i)
                    renderSource(start+i,block)
                    source.copyInto(buffer,i*channels,0,block*channels)
                }
            } else for (i in 0 until count) {
                val full = (start+i).toLong()*dsp.rate
                val whole = (full/rate).toInt()
                val phase = ((full%rate)*filters.size/rate).toInt()
                while (sourceFrame <= min(whole+radius,renderFrames-1)) {
                    if (sourceFrame % 512 == 0) renderSource(sourceFrame,min(512,renderFrames-sourceFrame))
                    for (ch in 0 until channels) ring[(sourceFrame%128)*channels+ch] = source[(sourceFrame%512)*channels+ch]
                    sourceFrame++
                }
                for (ch in 0 until channels) {
                    var value = 0f
                    for (j in filters[phase].indices) {
                        val pos = (whole-radius+1+j).coerceIn(0,renderFrames-1)
                        value += filters[phase][j]*ring[(pos%128)*channels+ch]
                    }
                    buffer[i*channels+ch] = value
                }
            }
            sink(buffer,count)
        }
    }
}

/** Export-only peak handling. Never changes the project's FX or boost settings. */
internal data class ExportPreflight(val peak: Float, val gain: Float)
internal class ExportPeakExceeded(message: String) : IllegalArgumentException(message)

internal fun checkExport(vocal: AudioData, backing: AudioData?, fx: Fx, spec: ExportSpec,
                         check: () -> Unit): Float =
    prepareExport(vocal,backing,fx,spec,false,check).peak

internal fun prepareExport(vocal: AudioData, backing: AudioData?, fx: Fx, spec: ExportSpec,
                           repairPeak: Boolean, check: () -> Unit): ExportPreflight {
    val selected = if (spec.backingOnly) requireNotNull(backing) { "반주 파일을 먼저 불러오세요." } else vocal
    require(selected.frames > 0) { "저장할 음원 데이터가 없습니다." }
    val rate = if (spec.rate == 0) selected.sampleRate else spec.rate
    require(spec.format.ext != "mp3" || rate in listOf(32000,44100,48000)) {
        "MP3: 44.1 또는 48 kHz를 선택하세요 / Select 44.1 or 48 kHz for this MP3 bitrate"
    }
    // Preserve the existing strict export guard, including the original stem exceptions.
    val boostsMix = !spec.vocalOnly && !spec.backingOnly && !spec.originalStem &&
        (backing != null || fx.wholeMixInput) &&
        ((fx.originalRhythm.bass?.frames ?: 0) > 0 && fx.originalBoost.extra(true) > 0f ||
         (fx.originalRhythm.drums?.frames ?: 0) > 0 && fx.originalBoost.extra(false) > 0f)
    val render = MixRender(vocal,backing,fx,spec)
    val playbackPeak = if (boostsMix || repairPeak) ExportPeakAudit(render.channels) else null
    var peak = 0f
    render.blocks(check) { data, count ->
        for (i in 0 until count*render.channels) {
            require(data[i].isFinite()) { "비정상 PCM / Non-finite PCM" }
            peak = max(peak,abs(data[i]))
        }
        playbackPeak?.accept(data,count)
    }
    val estimatedPeak = playbackPeak?.finish()
    val unsafe = peak >= 1f || (estimatedPeak != null && estimatedPeak >= 1.0)
    if (!unsafe) return ExportPreflight(peak,1f)
    if (!repairPeak) {
        if (peak >= 1f) throw ExportPeakExceeded(
            "클리핑 위험 / Clipping risk · %.2f dBFS · 출력 음량을 낮추거나 리미터를 켜세요 / Lower output or enable limiter".format(20*log10(peak)))
        throw ExportPeakExceeded(
            "재생 피크 초과 · %+.2f dBTP(추정) · 원곡 드럼·베이스 강화량이나 출력 음량을 낮춰 주세요 / Playback peak too high · Lower original drum/bass boost or output level".format(20*log10(requireNotNull(estimatedPeak))))
    }
    // Explicitly requested retry: apply a single gain after all DSP, not a compressor.
    // A -1 dBTP estimated PCM ceiling (extra margin for MP3) protects the rendered signal.
    // MP3 decoding itself can introduce additional peaks; do not promise codec true-peak compliance.
    val ceiling = 10.0.pow((if (spec.format.ext == "mp3") -1.5 else -1.0)/20.0)
    val measured = max(peak.toDouble(), estimatedPeak ?: 0.0)
    val gain = (ceiling/measured).coerceAtMost(1.0).toFloat()
    require(gain.isFinite() && gain > 0f) { "안전 보정에 필요한 출력 값을 계산할 수 없습니다." }
    return ExportPreflight(peak*gain,gain)
}

internal fun encodeMix(stream: OutputStream, vocal: AudioData, backing: AudioData?, fx: Fx,
                       spec: ExportSpec, check: () -> Unit) =
    encodeMixWithGain(stream,vocal,backing,fx,spec,1f,check)

internal fun encodeMixWithGain(stream: OutputStream, vocal: AudioData, backing: AudioData?, fx: Fx,
                               spec: ExportSpec, finalGain: Float, check: () -> Unit) {
    require(finalGain.isFinite() && finalGain > 0f && finalGain <= 1f)
    val render = MixRender(vocal,backing,fx,spec)
    val output = DataOutputStream(stream.buffered(65536))
    fun blocks(sink: (FloatArray,Int) -> Unit) {
        render.blocks(check) { data,count ->
            if (finalGain == 1f) sink(data,count)
            else sink(FloatArray(count*render.channels) { i -> data[i]*finalGain },count)
        }
    }
    when (spec.format.ext) {
        "wav" -> writeWav(output,render.channels,render.rate,render.frames,spec.format.bits) { sink ->
            blocks(sink)
        }
        "flac" -> FlacWriter(output,render.channels,render.rate,render.frames,spec.format.bits).also { writer ->
            blocks(writer::write)
        }
        "mp3" -> Mp3Writer(output,render.channels,render.rate,spec.format.bits).use { writer ->
            blocks(writer::write)
            writer.finish()
        }
    }
    output.flush()
}

internal fun writeStem(stream: OutputStream, data: AudioData, check: () -> Unit) {
    val output = DataOutputStream(stream.buffered(65536))
    val size = data.frames.toLong()*data.channels*4
    require(size+48 < 0x100000000L)
    fun le(x: Int) = output.writeInt(Integer.reverseBytes(x))
    fun sh(x: Int) = output.writeShort(java.lang.Short.reverseBytes(x.toShort()).toInt())
    output.writeBytes("RIFF"); le((size+48).toInt()); output.writeBytes("WAVEfmt ")
    le(16); sh(3); sh(data.channels); le(data.sampleRate); le(data.sampleRate*data.channels*4)
    sh(data.channels*4); sh(32); output.writeBytes("fact"); le(4); le(data.frames)
    output.writeBytes("data"); le(size.toInt())
    val buffer = java.nio.ByteBuffer.allocate(ENCODE_BLOCK*data.channels*4).order(java.nio.ByteOrder.LITTLE_ENDIAN)
    for (start in 0 until data.frames step ENCODE_BLOCK) {
        check()
        buffer.clear()
        val count = min(ENCODE_BLOCK,data.frames-start)
        for (i in 0 until count) for (ch in 0 until data.channels) buffer.putFloat(data.samples[ch][start+i])
        output.write(buffer.array(),0,buffer.position())
    }
    output.flush()
}

private fun writeWav(out: DataOutputStream, channels: Int, rate: Int, frames: Int, bits: Int,
                     render: ((FloatArray,Int)->Unit)->Unit) {
    val size = frames.toLong()*channels*(bits/8)
    val floating = bits == 32
    val factBytes = if (floating) 12 else 0
    require(size + 37 + factBytes < 0x100000000L)
    val padding = (size and 1).toInt()
    fun le(x: Int) = out.writeInt(Integer.reverseBytes(x))
    fun sh(x: Int) = out.writeShort(java.lang.Short.reverseBytes(x.toShort()).toInt())
    val data = ByteArray(ENCODE_BLOCK*channels*(bits/8))
    out.writeBytes("RIFF"); le((size+36+padding+factBytes).toInt()); out.writeBytes("WAVEfmt ")
    le(16); sh(if (floating) 3 else 1); sh(channels); le(rate); le(rate*channels*(bits/8)); sh(channels*(bits/8)); sh(bits)
    if (floating) { out.writeBytes("fact"); le(4); le(frames) }
    out.writeBytes("data"); le(size.toInt())
    render { values, count ->
        var offset = 0
        for (i in 0 until count*channels) {
            val v = if (floating) values[i].toRawBits() else quantize(values[i],bits)
            data[offset++] = v.toByte()
            data[offset++] = (v shr 8).toByte()
            if (bits >= 24) data[offset++] = (v shr 16).toByte()
            if (floating) data[offset++] = (v shr 24).toByte()
        }
        out.write(data,0,offset)
    }
    if (padding != 0) out.writeByte(0)
}

/** Independent-channel FLAC with verbatim subframes and per-frame CRCs. */
private class FlacWriter(private val output: DataOutputStream, private val channels: Int, rate: Int,
                         frames: Int, private val bits: Int) {
    private var frame = 0
    private val crc8 = table(8,0x07)
    private val crc16 = table(16,0x8005)
    private val scratch = ByteArrayOutputStream(ENCODE_BLOCK*channels*3+32)

    init {
        output.writeBytes("fLaC")
        output.writeInt(0x00000022)
        output.writeShort(ENCODE_BLOCK)
        output.writeShort(ENCODE_BLOCK)
        repeat(6) { output.write(0) } // Frame-size bounds unknown.
        output.writeLong((rate.toLong() shl 44) or ((channels-1L) shl 41) or
            ((bits-1L) shl 36) or frames.toLong())
        output.write(ByteArray(16)) // Optional STREAMINFO MD5 unavailable.
        // Older Android FLAC extractors expect STREAMINFO to be followed by metadata.
        output.writeInt(0x81000004.toInt())
        output.writeInt(0)
    }

    private fun table(bits: Int, poly: Int) = IntArray(256) { index ->
        var x = index shl (bits-8)
        repeat(8) { x = (x shl 1) xor (if ((x and (1 shl (bits-1))) != 0) poly else 0) }
        x and ((1 shl bits)-1)
    }

    private fun frameNumber(n: Int) {
        if (n < 128) { scratch.write(n); return }
        var bytes = 2
        while (n ushr (5*bytes+1) != 0) bytes++
        val prefix = (0xff shl (8-bytes)) and 0xff
        scratch.write(prefix or (n ushr (6*(bytes-1))))
        for (i in bytes-2 downTo 0) scratch.write(0x80 or ((n ushr (6*i)) and 63))
    }

    fun write(samples: FloatArray, count: Int) {
        scratch.reset()
        scratch.write(0xff); scratch.write(0xf8); scratch.write(0x70)
        scratch.write(((channels-1) shl 4) or (if (bits == 16) 8 else 12))
        frameNumber(frame++)
        scratch.write((count-1) shr 8); scratch.write(count-1)
        var h = 0
        for (byte in scratch.toByteArray()) h = crc8[h xor (byte.toInt() and 255)]
        scratch.write(h)
        for (ch in 0 until channels) {
            scratch.write(2)
            for (i in 0 until count) {
                val v = quantize(samples[i*channels+ch],bits)
                if (bits == 24) scratch.write(v shr 16)
                scratch.write(v shr 8); scratch.write(v)
            }
        }
        val body = scratch.toByteArray()
        var crc = 0
        for (byte in body) crc = ((crc shl 8) and 65535) xor crc16[(crc ushr 8) xor (byte.toInt() and 255)]
        output.write(body); output.writeShort(crc)
    }
}

private class Mp3Writer(private val out: DataOutputStream, private val channels: Int, rate: Int,
                        kbps: Int) : AutoCloseable {
    private val lame = Lame()
    private val flags: LameGlobalFlags
    private val left = IntArray(ENCODE_BLOCK)
    private val right = IntArray(ENCODE_BLOCK)
    private val mp3 = ByteArray(16000)

    init {
        val ga = GainAnalysis(); val bs = BitStream(); val presets = de.sciss.jump3r.mp3.Presets()
        val q = Quantize(); val pvt = QuantizePVT(); val tag = VBRTag()
        val version = Version(); val id3 = ID3Tag(); val reservoir = Reservoir(); val takehiro = Takehiro()
        val mpg = MPGLib(); val decoder = Interface(); val common = Common()
        lame.setModules(ga,bs,presets,pvt,q,tag,version,id3,mpg)
        bs.setModules(ga,mpg,version,tag)
        presets.setModules(lame)
        q.setModules(bs,reservoir,pvt,takehiro)
        pvt.setModules(takehiro,reservoir,lame.enc.psy)
        reservoir.setModules(bs)
        takehiro.setModules(pvt)
        tag.setModules(lame,bs,version)
        id3.setModules(bs,version)
        mpg.setModules(decoder,common)
        decoder.setModules(tag,common)
        flags = lame.lame_init()
        flags.num_channels = channels
        flags.in_samplerate = rate
        flags.out_samplerate = rate
        flags.mode = if (channels == 1) MPEGMode.MONO else MPEGMode.JOINT_STEREO
        flags.brate = kbps
        flags.quality = 3
        flags.bWriteVbrTag = false
        flags.write_id3tag_automatic = false
        check(lame.lame_init_params(flags) == 0 && flags.brate == kbps && flags.out_samplerate == rate)
    }

    fun write(samples: FloatArray, count: Int) {
        for (i in 0 until count) {
            left[i] = (samples[i*channels]*2147483648.0).roundToInt()
            right[i] = (samples[i*channels+channels-1]*2147483648.0).roundToInt()
        }
        emit(lame.lame_encode_buffer_int(flags,left,right,count,mp3,0,mp3.size))
    }
    private fun emit(length: Int) {
        check(length >= 0) { "MP3 인코더 / MP3 encoder: $length" }
        out.write(mp3,0,length)
    }
    fun finish() = emit(lame.lame_encode_flush(flags,mp3,0,mp3.size))
    override fun close() { lame.lame_close(flags) }
}
