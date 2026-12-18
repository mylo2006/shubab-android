package com.shubab.app

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sin

class RhythmGainTest {
    @Test fun oldProjectsRetainTheirBalanceAndNewGainsRoundTrip() {
        val r = RhythmSettings(beat=BeatSettings(strength=.65f,gainDb=15f),
            bass=BassSettings(strength=.55f,gainDb=7f))
        assertEquals(r,decodeRhythm(encodeRhythm(r)))
        val old = JSONObject(encodeRhythm(r))
        old.remove("bassGainDb")
        old.remove("beatGainDb")
        val restored = decodeRhythm(old.toString())
        assertEquals(0f,restored.bass.gainDb,0f)
        assertEquals(0f,restored.beat.gainDb,0f)
    }

    @Test fun disablingRhythmReleasesAcrossPlaybackBlocks() {
        val rate = 48000
        val source = AudioData(arrayOf(FloatArray(rate)), rate)
        val enabled = Fx(bypass = true, rhythm = RhythmSettings(
            beat = BeatSettings(strength = 0f),
            bass = BassSettings(strength = 1f, kind = BassKind.SUB, custom = List(16) { if (it == 0) 3 else 0 })
        ))
        val disabled = enabled.copy(rhythm = enabled.rhythm.copy(bass = enabled.rhythm.bass.copy(strength = 0f)))
        val dsp = LiveDsp(source)
        val block = FloatArray(512)
        dsp.floatBlock(0,512,enabled,block)
        assertTrue(block.any { abs(it) > .01f })
        dsp.floatBlock(512,512,disabled,block)
        dsp.floatBlock(1024,512,disabled,block)
        assertTrue("Release must continue past the first block", block.any { abs(it) > .005f })
        for (start in 1536 until 14336 step 512) dsp.floatBlock(start,512,disabled,block)
        assertTrue("Fully released output must match dry", block.all { it == 0f })
    }

    @Test fun mutingRhythmLetsHotDrySignalRecoverExactly() {
        val rate = 48000
        val source = AudioData(arrayOf(FloatArray(rate) { .99f }),rate)
        val enabled = Fx(bypass = true, rhythm = RhythmSettings(
            bass = BassSettings(strength = 1f, gainDb = 18f, kind = BassKind.SUB)
        ))
        val disabled = enabled.copy(rhythm = enabled.rhythm.copy(bass = enabled.rhythm.bass.copy(strength = 0f)))
        val dsp = LiveDsp(source)
        val block = FloatArray(512)
        dsp.floatBlock(0,512,enabled,block)
        assertTrue(block.any { it < .98f })
        for (start in 512 until 46080 step 512) dsp.floatBlock(start,512,disabled,block)
        assertTrue("Rhythm headroom must not keep limiting the dry original", block.all { it == .99f })
    }

    @Test fun disablingRhythmDoesNotSwitchSoundsDuringRelease() {
        val settings = RhythmSettings(bass = BassSettings(kind = BassKind.ELECTRIC, strength = .8f, note = 55),
            beat = BeatSettings(pattern = BeatPattern.JAZZ, strength = .6f, repeatSteps = 12))
        val fx = Fx(rhythm = settings)
        for (toggle in listOf(StudioEffects(enabled = false, bass = true, beat = true), StudioEffects(enabled = true))) {
            val muted = toggle.applyTo(fx).rhythm
            assertEquals(settings.bass.copy(strength = 0f), muted.bass)
            assertEquals(settings.beat.copy(strength = 0f), muted.beat)
        }
    }

    @Test fun hotStereoSignalIsProtectedAndBypassIsExact() {
        val rate=44100
        val left=FloatArray(rate){(.96*sin(it*.042)).toFloat()}
        val right=FloatArray(rate){(.94*sin(it*.055)).toFloat()}
        val src=AudioData(arrayOf(left,right),rate)
        val data=Fx(bypass=true, rhythm=RhythmSettings(beat=BeatSettings(strength=1f,gainDb=18f,
            volume=1f,kick=1f,snare=1f,hat=1f),bass=BassSettings(strength=1f,gainDb=18f)))
        val added=StudioEffects(enabled=true,beat=true,bass=true)
        val out=FloatArray(rate*2)
        LiveDsp(src).floatBlock(0,rate,added.applyTo(data),out)
        assertTrue(out.all { it.isFinite() && abs(it)<1f })
        assertTrue(left.indices.any { abs(left[it]-out[it*2])>.1f })
        LiveDsp(src).floatBlock(0,rate,added.copy(enabled=false).applyTo(data),out)
        assertTrue(left.indices.all { left[it]==out[it*2] && right[it]==out[it*2+1] })
    }
}
