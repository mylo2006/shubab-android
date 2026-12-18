package com.shubab.app

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class Studio16Test {
    private fun signal(hz: Double, amplitude: Float = .3f) = AudioData(
        arrayOf(FloatArray(8192) { amplitude * sin(2*PI*hz*it/48000).toFloat() }), 48000)

    @Test fun masterBypassKeepsMixerAndRestoresIndividualEffects() {
        val original = VoiceScene.MELODIC_ROBOT.apply(Fx(vocal=.8f, backing=.4f)).copy(
            post=PostSettings(reverbOn=true), stems=StemSwitches(backingMute=true),
            rhythm=RhythmSettings(beat=BeatSettings(strength=1f)))
        val switches = StudioEffects(voice=true,post=true)
        val dry = switches.applyTo(original)
        assertTrue(dry.bypass)
        assertFalse(dry.post.reverbOn)
        assertEquals(.8f,dry.vocal,0f)
        assertTrue(dry.stems.backingMute)
        val wet = switches.copy(enabled=true).applyTo(original)
        assertFalse(wet.bypass)
        assertTrue(wet.post.reverbOn)
        assertEquals(original.conversion,wet.conversion)
        assertEquals(0f,wet.rhythm.beat.strength,0f)
    }

    @Test fun bassReductionTouchesOnlyBacking() {
        val source = signal(1100.0)
        val bass = signal(82.0)
        val neutral = Fx(bypass=true,vocal=1f,backing=1f)
        val reduced = neutral.copy(reduction=TrackReductionSettings(bass=1f))
        fun render(vocal: AudioData, backing: AudioData?, fx: Fx): FloatArray =
            FloatArray(vocal.frames).also { LiveDsp(vocal,backing).floatBlock(0,it.size,fx,it) }
        assertArrayEquals(render(source,null,neutral),render(source,null,reduced),0f)
        val dry = render(source,bass,neutral)
        val wet = render(source,bass,reduced)
        val stemPower = (4096 until dry.size).sumOf { i ->
            val sample = wet[i]-source.samples[0][i]
            (sample*sample).toDouble()
        }
        val dryPower = (4096 until dry.size).sumOf { i ->
            val sample = dry[i]-source.samples[0][i]
            (sample*sample).toDouble()
        }
        assertTrue(stemPower < dryPower*.6)
    }

    @Test fun floatWavUsesIeeeSamples() {
        val audio = AudioData(arrayOf(floatArrayOf(.12345679f,-.25f)),48000)
        val stream = java.io.ByteArrayOutputStream()
        encodeMix(stream,audio,null,Fx(bypass=true),ExportSpec(ExportFormat.WAV32_FLOAT)) {}
        val bytes = java.nio.ByteBuffer.wrap(stream.toByteArray()).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        assertEquals(3,bytes.getShort(20).toInt())
        assertEquals(32,bytes.getShort(34).toInt())
        assertEquals(2,bytes.getInt(44))
        assertEquals(.12345679f,bytes.getFloat(56),0f)
        assertEquals(-.25f,bytes.getFloat(60),0f)
    }

    @Test fun insertedClipHasPositionPanFadeAndSharedRender() {
        val silence = signal(0.0)
        val stereo = AudioData(arrayOf(FloatArray(8192),FloatArray(8192)),48000)
        val clip = TimelineClip(1,"test",signal(175.0),.025,gain=1f,pan=1f,enabled=true)
        val raw = Fx(bypass=true,clips=listOf(clip))
        val fx = StudioEffects(enabled=true,clips=true).applyTo(raw)
        val actual = FloatArray(stereo.frames*2)
        LiveDsp(stereo,silence).floatBlock(0,stereo.frames,fx,actual)
        assertTrue(actual.take(2400).all { it == 0f })
        assertTrue(actual.indices.filter { it % 2 == 0 }.all { actual[it]==0f })
        assertTrue(actual.any { it > .05f })
        val exported = mutableListOf<Float>()
        MixRender(stereo,silence,fx,ExportSpec()).blocks({}) { block, frames ->
            repeat(frames*2) { exported.add(block[it]) }
        }
        assertArrayEquals(actual,exported.toFloatArray(),0f)
    }
}
