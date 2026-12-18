package com.shubab.app

import java.io.File
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

class RecordedKitTest {
    private val assets = File("src/main/assets")
    private fun kit() {
        RecordedKit.prepare { File(assets, it).inputStream() }
    }
    @Test fun allRecordingsDecodeAndMatchDuration() {
        kit()
        for (item in BuiltinSounds.recordings) {
            val a = File(assets, "field/${item.id.removePrefix("field-")}.wav").inputStream().use { WavAudio.read(it) }
            assertEquals(item.seconds, a.frames.toDouble()/a.sampleRate, .001)
            assertTrue(a.samples[0].any { abs(it) > .001f })
        }
    }
    @Test fun everyPatternProducesFiniteAudio() {
        kit()
        for (pattern in BeatPattern.entries) {
            val rhythm = RhythmSettings(120, beat=BeatSettings(pattern, strength=1f, repeatSteps=if (pattern.triple) 12 else 16))
            val synth = RhythmSynth(24000)
            synth.configure(rhythm)
            val pcm = FloatArray(48000) { synth.sample(it,rhythm) }
            assertTrue(pattern.name, pcm.all { it.isFinite() && abs(it) < 1f })
            assertTrue(pattern.name, pcm.any { abs(it) > .01f })
        }
    }
    @Test fun samplePlaybackIsDeterministicAcrossBlockSizes() {
        kit()
        for (rate in listOf(24000,44100,48000)) {
            val src = AudioData(arrayOf(FloatArray(rate)), rate)
            val fx = Fx(rhythm=RhythmSettings(120,BassSettings(BassKind.ELECTRIC,strength=.85f),
                BeatSettings(BeatPattern.JAZZ,strength=.8f)))
            val whole = FloatArray(rate)
            LiveDsp(src).floatBlock(0,rate,fx,whole)
            assertTrue(whole.any { abs(it) > .01f })
            val player = LiveDsp(src)
            val chunk = FloatArray(512)
            val replay = FloatArray(rate)
            for (start in 0 until rate step 512) {
                val n = minOf(512,rate-start)
                player.floatBlock(start,n,fx,chunk)
                chunk.copyInto(replay,start,0,n)
            }
            assertArrayEquals(whole,replay,1e-6f)
        }
    }
}
