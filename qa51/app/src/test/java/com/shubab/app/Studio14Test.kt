package com.shubab.app

import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class Studio14Test {
    private val rate = 44100
    private fun audio(hz: Double, frames: Int = rate) = AudioData(arrayOf(FloatArray(frames) {
        val time = it.toDouble()/rate
        (.16*sin(2*PI*hz*time) + .055*sin(2*PI*hz*7*time)).toFloat()
    }),rate)

    private fun render(input: AudioData, settings: Fx): FloatArray {
        val dsp = LiveDsp(input)
        val out = FloatArray(input.frames)
        val buffer = FloatArray(512)
        for (start in out.indices step buffer.size) {
            val count = min(out.size-start, buffer.size)
            dsp.floatBlock(start,count,settings,buffer)
            buffer.copyInto(out,start,0,count)
        }
        return out
    }

    @Test fun midiRoundTripKeepsPolyphonyAndControlRejectsOverlap() {
        val list = listOf(MelodyNote(60,.25,.5), MelodyNote(64,.25,.75))
        // The app extractor only writes monophonic results; use an independently encoded polyphonic SMF.
        val raw = byteArrayOf(0x4d,0x54,0x68,0x64,0,0,0,6,0,0,0,1,0,24,0x4d,0x54,0x72,0x6b,0,0,0,18,
            12,0x90.toByte(),60,64,0,64,64,12,60,0,12,64,0,0,0xff.toByte(),0x2f,0,0,0)
        val parsed = MidiAudio.read(raw.inputStream())
        assertEquals(list, parsed)
        assertThrows(IllegalArgumentException::class.java) { MidiPitch.from(parsed) }
        val synth = MidiAudio.synthesize(parsed)
        assertTrue(synth.samples[0].any { abs(it) > .1f })
        assertTrue(synth.samples[0].take(5000).all { it == 0f })
        val single = MusicResult(listOf(MelodyNote(69,.0,.5),MelodyNote(72,.5,1.0)),emptyList(),120,null)
        val midi = ByteArrayOutputStream().also { MusicAnalysis.writeMidi(single,it) }
        assertEquals(single.notes, MidiAudio.read(midi.toByteArray().inputStream()))
    }

    @Test fun midiControlsCarrierAndSurvivesExportRendering() {
        val source = audio(207.0)
        val track = MidiPitch.from(listOf(MelodyNote(69,0.0,.42),MelodyNote(57,.54,1.0)))
        val settings = Fx(conversion = VoiceSettings(engine = VoiceEngine.CLASSIC,wave = ExternalCarrier.SAW),midiPitch=track)
        val pcm = render(source, settings)
        fun magnitude(from: Int,to: Int,hz: Double): Double {
            var real = 0.0
            var imaginary = 0.0
            for (i in from until to) {
                real += pcm[i]*cos(2*PI*hz*i/rate)
                imaginary += pcm[i]*sin(2*PI*hz*i/rate)
            }
            return hypot(real,imaginary)
        }
        assertTrue(magnitude(9000,15000,440.0) > 3*magnitude(9000,15000,155.0))
        assertTrue(magnitude(29000,38000,220.0) > 3*magnitude(29000,38000,155.0))
        val bytes = ByteArrayOutputStream()
        encodeMix(bytes,source,null,settings,ExportSpec(ExportFormat.WAV24)) {}
        val decoded = WavAudio.read(bytes.toByteArray().inputStream())
        for(i in pcm.indices) assertEquals(pcm[i],decoded.samples[0][i],1.3e-7f)
    }

    @Test fun backingOnlyUsesBackingFormatAndIgnoresVocalSettings() {
        val source = audio(210.0)
        val backing = AudioData(arrayOf(FloatArray(4800) { (.09*sin(2*PI*341*it/48000)).toFloat() }),48000)
        val spec = ExportSpec(ExportFormat.WAV24,backingOnly = true)
        val settings = Fx(vocal = 0f, backing = 1f, stems = StemSwitches(backingMute = true),
            conversion = VoiceSettings(engine=VoiceEngine.CLASSIC), post=PostSettings(reverbOn=true))
        val bytes = ByteArrayOutputStream()
        encodeMix(bytes,source,backing,settings,spec) {}
        val decoded = WavAudio.read(bytes.toByteArray().inputStream())
        assertEquals(backing.sampleRate,decoded.sampleRate)
        assertEquals(backing.frames,decoded.frames)
        for(i in 0 until backing.frames) assertEquals(backing.samples[0][i],decoded.samples[0][i],1.3e-7f)
    }

    @Test fun enhancedTimbreDecouplesStrengthFromDryWet() {
        val source = audio(240.0)
        for (engine in listOf(VoiceEngine.SPECTRAL,VoiceEngine.GRANULAR)) {
            val dry = render(source,Fx(bypass=true))
            val zero = Fx(conversion=VoiceSettings(engine=engine,strength=0f))
            val colored = render(source,zero)
            val max = render(source,zero.copy(conversion=zero.conversion.copy(strength=1f)))
            val matchedHalf = render(source,zero.copy(wet=.5f))
            assertTrue(engine.name, colored.indices.drop(3000).any { abs(colored[it]-dry[it]) > .025f })
            assertTrue(engine.name, max.indices.drop(3000).any { abs(max[it]-colored[it]) > .008f })
            for(i in dry.indices) assertEquals((dry[i]+colored[i])*.5f,matchedHalf[i],1e-6f)
        }
    }
}
