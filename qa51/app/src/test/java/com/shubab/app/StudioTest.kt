package com.shubab.app

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.DataInputStream
import kotlin.math.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class StudioTest {
    @get:Rule val temporary = TemporaryFolder()

    private val rate = 44100
    private fun tone(hz: Double, seconds: Double = 0.25, sampleRate: Int = rate) =
        AudioData(arrayOf(FloatArray((sampleRate * seconds).toInt()) {
            (0.25 * sin(2 * PI * hz * it / sampleRate)).toFloat()
        }), sampleRate)

    private fun rms(samples: ShortArray): Double =
        sqrt(samples.drop(samples.size / 3).sumOf { it.toDouble().pow(2) } / (samples.size - samples.size / 3)) / 32768

    private fun render(audio: AudioData, fx: Fx): ShortArray {
        val dsp = LiveDsp(audio)
        val out = ShortArray(audio.frames)
        val block = ShortArray(256)
        for (i in 0 until audio.frames step block.size) {
            val count = min(block.size, audio.frames - i)
            dsp.block(i, count, fx, block)
            block.copyInto(out, i, 0, count)
        }
        return out
    }

    @Test fun vocalTextureRetainsPitchAndDuration() {
        val notes = listOf(220.0, 329.63, 440.0)
        val ends = notes.map { tone(it, 0.35) }
        val wav = AudioData(arrayOf(ends.flatMap { it.samples[0].toList() }.toFloatArray()), rate)
        val processed = render(wav, Fx())
        assertEquals(wav.frames, processed.size)
        val result = AudioData(arrayOf(FloatArray(processed.size) { processed[it] / 32768f }), rate)
        notes.forEachIndexed { i, hz ->
            assertEquals(hz, PitchTracker(rate).estimate(result, i * ends[0].frames + rate / 6) ?: 0.0, 5.0)
        }
        assertTrue(rms(processed) > 0.02)
    }

    @Test fun bandAndCarrierVariantsRenderAudio() {
        val source = tone(196.0)
        for (bands in listOf(8, 16, 32, 64)) for (wave in Carrier.entries) {
            val out = render(source, Fx(vocoder = 1f, bands = bands, carrier = wave))
            assertTrue("$bands $wave", rms(out) > 0.005)
            assertEquals(source.frames, out.size)
            val result = AudioData(arrayOf(FloatArray(out.size) { out[it] / 32768f }), rate)
            assertEquals(196.0, PitchTracker(rate).estimate(result, rate / 6) ?: 0.0, 5.0)
        }
    }

    @Test fun filtersChangeEachTrackAndMixKeepsStereoTail() {
        val source = tone(1000.0)
        val flat = Fx(bypass = true, vocal = 1f, backing = 1f)
        val boost = List(10) { if (eqFrequencies[it] == 1000) 12f else 0f }
        assertTrue(rms(render(source, flat.copy(vocalFilter = TrackSettings(eq = boost)))) > rms(render(source, flat)) * 2)
        assertTrue(rms(render(source, flat.copy(vocalFilter = TrackSettings(lowPass = 200f)))) < 0.03)
        assertTrue(rms(render(tone(63.0), flat.copy(vocalFilter = TrackSettings(highPass = 400f)))) < 0.03)
        val left = tone(220.0, 0.5, 48000).samples[0].toList().toFloatArray()
        val backing = AudioData(arrayOf(left, FloatArray(left.size)), 48000)
        val stream = ByteArrayOutputStream()
        exportWav(stream, source, backing, flat.copy(vocal = 0f, backingFilter = TrackSettings(highPass = 40f))) {}
        val output = WavAudio.read(ByteArrayInputStream(stream.toByteArray()), temporary.root)
        assertEquals(2, output.channels)
        assertEquals(rate / 2, output.frames)
        assertEquals(rate, output.sampleRate)
        assertTrue(output.samples[0].drop(source.frames).any { abs(it) > 0.1 })
        assertTrue(output.samples[1].all { it == 0f })
    }

    @Test fun musicAnalysisAndMidiEncodeDetectedNotes() {
        val melody = AudioData(arrayOf(tone(261.626, 0.4).samples[0].toList().toFloatArray() + tone(329.628, 0.4).samples[0].toList().toFloatArray()), rate)
        val harmony = AudioData(arrayOf(FloatArray(rate * 8) { i ->
            val chord = listOf(130.813, 164.814, 195.998, 246.942)
            val beat = if (i % (rate / 2) < rate / 10) 1.5 else 0.65
            (chord.sumOf { sin(2 * PI * it * i / rate) } * 0.12 * beat).toFloat()
        }), rate)
        val result = MusicAnalysis.analyze(melody, harmony)
        assertEquals(listOf(60, 64), result.notes.map { it.midi })
        assertEquals("Cmaj7", result.chords.first().name)
        assertEquals("C major", result.key)
        assertTrue("BPM: ${result.bpm}", (result.bpm ?: 0) in 117..123)
        val file = ByteArrayOutputStream()
        MusicAnalysis.writeMidi(result, file)
        val input = DataInputStream(ByteArrayInputStream(file.toByteArray()))
        assertEquals(0x4D546864, input.readInt())
        assertEquals(6, input.readInt())
        assertEquals(0, input.readUnsignedShort())
        assertEquals(1, input.readUnsignedShort())
        assertEquals(480, input.readUnsignedShort())
        assertEquals(0x4D54726B, input.readInt())
        assertEquals(input.available() - 4, input.readInt())
        val pitches = mutableListOf<Int>()
        while (input.available() > 0) {
            while (input.readUnsignedByte() >= 128) Unit
            when (val status = input.readUnsignedByte()) {
                0xFF -> { input.readUnsignedByte(); input.skipBytes(input.readUnsignedByte()) }
                0x80 -> { input.readUnsignedByte(); input.readUnsignedByte() }
                0x90 -> { pitches += input.readUnsignedByte(); assertTrue(input.readUnsignedByte() > 0) }
                else -> fail("Unexpected MIDI status: $status")
            }
        }
        assertEquals(listOf(60, 64), pitches)
    }

    @Test fun presetRoundTripPreservesAllControls() {
        val settings = Fx(smear = 0.2f, tone = 0.3f, suppression = 0.9f, resynthesis = 0.1f, hybrid = 0.4f,
            softness = 0.7f, bypass = true, vocal = 0.6f, vocoder = 1f, bands = 64, carrier = Carrier.SAW,
            vocalFilter = TrackSettings(List(10) { it.toFloat() }, 80f, 6000f),
            backingFilter = TrackSettings(List(10) { -it.toFloat() }, 120f, 8000f))
        assertEquals(settings, Presets.decode(Presets.encode(settings)))
    }

    @Test fun longPcmStorageFitsBelowItsDecodedSizeOnHeap() {
        val size = 20_000_000
        val track = SampleBuffer.allocate(temporary.root, size) {}
        track[0] = 0.25f
        track[size - 1] = -0.75f
        assertEquals(0.25f, track.samples[0], 0f)
        assertEquals(0f, track.samples[size / 2], 0f)
        assertEquals(-0.75f, track.samples[size - 1], 0f)
        assertTrue(temporary.root.listFiles()!!.isEmpty())
    }

    @Test fun actualOnnxModelProducesTwoAlignedStems() {
        val file = System.getenv("SHUBAB_ONNX_TEST_MODEL")?.let(::File)
        assumeTrue("SHUBAB_ONNX_TEST_MODEL not provided", file?.isFile == true)
        val left = tone(220.0, 3.5, 48000).samples[0].toList().toFloatArray()
        val right = tone(440.0, 3.5, 48000).samples[0].toList().toFloatArray()
        val input = AudioData(arrayOf(left, right), 48000)
        for (lowMemory in listOf(false, true)) {
            val (vocal, backing) = Separation.split(input, requireNotNull(file), temporary.root, lowMemory = lowMemory)
            assertEquals(input.frames, vocal.frames)
            assertEquals(input.frames, backing.frames)
            assertEquals(48000, vocal.sampleRate)
            assertEquals(input.channels, backing.channels)
            assertTrue(vocal.samples[0].any { abs(it) > 0.00001f })
            assertTrue(backing.samples[1].any { abs(it) > 0.00001f })
            for (channel in input.samples.indices) for (i in 0 until input.frames) {
                assertEquals(input.samples[channel][i], vocal.samples[channel][i] + backing.samples[channel][i], 0.000001f)
            }
            for ((suffix, stem) in listOf("Vocals" to vocal, "Instrumental" to backing)) {
                val wav = temporary.newFile("Stem_${lowMemory}_$suffix.wav")
                wav.outputStream().use { writeStem(it,stem){} }
                assertEquals(56L+stem.frames.toLong()*stem.channels*4,wav.length())
                val readBack = wav.inputStream().use { WavAudio.read(it,temporary.root) }
                assertEquals(stem.sampleRate,readBack.sampleRate)
                for (channel in stem.samples.indices) for (i in 0 until stem.frames step 137)
                    assertEquals(stem.samples[channel][i],readBack.samples[channel][i],0f)
            }
        }
    }
}
