package com.shubab.app

import java.io.ByteArrayOutputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SongTempoTest {
    private val rate = 44_100
    private val frames = rate * 5 / 4 + 137
    private val tone = FloatArray(frames) { i -> (.36 * sin(2 * PI * 440 * i / rate)).toFloat() }
    private val src = AudioData(arrayOf(tone),rate)
    private val song = Fx(bypass=true,wholeMixInput=true)

    private fun takeBlocks(renderer: MixRender): FloatArray {
        val pcm = FloatArray(renderer.frames*renderer.channels)
        var count = 0
        renderer.blocks({}) { data, frames ->
            assertTrue(frames > 0)
            val samples = frames * renderer.channels
            assertTrue(count + samples <= pcm.size)
            data.copyInto(pcm,count,endIndex=samples)
            count += samples
        }
        assertEquals(pcm.size,count)
        assertTrue(pcm.all(Float::isFinite))
        return pcm
    }

    private fun magnitude(pcm: FloatArray, hz: Double): Double {
        val begin = pcm.size / 4
        val length = pcm.size / 2
        var real = 0.0
        var imag = 0.0
        for (i in 0 until length step 2) {
            val phase = (begin+i) * (2 * PI * hz / rate)
            val value = pcm[begin+i] * (.5 - .5 * cos(2 * PI * i / length))
            real += value*cos(phase)
            imag -= value*sin(phase)
        }
        return hypot(real,imag)
    }

    @Test fun fasterAndSlowerSongsChangeDurationButKeepTheMusicalPitch() {
        for (speed in listOf(.85f,1.15f)) {
            val render = MixRender(src,null,song.copy(songSpeed=speed),ExportSpec())
            val stretched = takeBlocks(render)
            assertEquals(rate,render.rate)
            assertEquals(1,render.channels)
            val intendedFrames = (frames.toDouble() / speed).roundToInt()
            assertEquals("$speed duration",intendedFrames,render.frames)
            val dominantHz = (420..460).maxBy { magnitude(stretched,it.toDouble()) }
            assertTrue("$speed dominant frequency was $dominantHz Hz",abs(dominantHz-440) <= 3)
            val expectedPitch = magnitude(stretched,440.0)
            val resamplingPitch = magnitude(stretched,440.0 * speed)
            assertTrue("$speed lost musical pitch: ${expectedPitch / resamplingPitch}",
                expectedPitch > 10 * resamplingPitch)
            assertTrue("$speed unexpectedly quiet",stretched.any { abs(it) > .18 })
        }
    }

    @Test fun normalSpeedAndOriginalStemExportKeepOriginalSamples() {
        assertArrayEquals(tone,takeBlocks(MixRender(src,null,song.copy(songSpeed=1f),ExportSpec())),0f)
        val spec = ExportSpec(format=ExportFormat.WAV32_FLOAT,originalStem=true,vocalOnly=true)
        val fastWithEffects = song.copy(songSpeed=1.15f,master=MasterSettings(deEss=.6f,output=.33f))
        val render = MixRender(src,null,fastWithEffects,spec)
        assertEquals(frames,render.frames)
        assertArrayEquals(tone,takeBlocks(render),0f)
    }

    @Test fun wavHeaderAndDecodedAudioMatchStretchedStereoRenderAtExportRate() {
        val stereo = AudioData(arrayOf(tone, FloatArray(frames) { i ->
            (.23 * sin(2 * PI * 620 * i / rate)).toFloat()
        }),rate)
        val spec = ExportSpec(format=ExportFormat.WAV32_FLOAT,rate=48_000)
        val slow = song.copy(songSpeed=.85f)
        val render = MixRender(stereo,null,slow,spec)
        val expected = takeBlocks(render)
        val output = ByteArrayOutputStream()
        encodeMix(output,stereo,null,slow,spec) {}
        val reread = WavAudio.read(output.toByteArray().inputStream())
        assertEquals(48_000,reread.sampleRate)
        assertEquals(2,reread.channels)
        assertEquals(render.frames,reread.frames)
        val resampledFrames = ceil(frames.toDouble()*48_000/rate)
        assertEquals((resampledFrames/.85f).roundToInt(),reread.frames)
        for (ch in 0..1) {
            assertArrayEquals(FloatArray(reread.frames) { i -> expected[i*2+ch] },
                FloatArray(reread.frames) { i -> reread.samples[ch][i] },0f)
        }
    }

    @Test fun savedSessionRetainsSongSpeedAndOlderSessionDefaultsToNormal() {
        val fast = song.copy(songSpeed=1.15f)
        val encoded = Presets.encode(fast)
        assertEquals(1.15f,Presets.decode(encoded).songSpeed,0f)
        val older = JSONObject(encoded).also { it.remove("songSpeed") }
        assertEquals(1f,Presets.decode(older.toString()).songSpeed,0f)
    }
    @Test fun extendedSpeedsAndPitchSwitch() {
        for (speed in listOf(.5f,.75f,1.25f,1.5f,2f)) for (lock in listOf(true,false)) {
            val settings=song.copy(songSpeed=speed,songKeepPitch=lock,songBpm=120)
            val restored=Presets.decode(Presets.encode(settings))
            assertEquals(lock,restored.songKeepPitch)
            assertEquals(120,restored.songBpm)
            val pcm=takeBlocks(MixRender(src,null,restored,ExportSpec()))
            assertEquals((frames/speed).roundToInt(),pcm.size)
            val expected=if(lock) 440.0 else 440.0*speed
            val alt=if(lock) 440.0*speed else 440.0
            assertTrue("speed $speed lock $lock", magnitude(pcm,expected)>5*magnitude(pcm,alt) && magnitude(pcm,expected)>30)
        }
    }
    @Test fun reverbTailInWholeSongWav() {
        val input=AudioData(arrayOf(FloatArray(rate){if(it==4410) .6f else 0f}),rate)
        for (on in listOf(false,true)) {
            val fx=song.copy(songSpeed=.8f,post=PostSettings(target=FxTarget.MIX,reverbOn=on,reverb=.8f))
            val bytes=ByteArrayOutputStream()
            encodeMix(bytes,input,null,fx,ExportSpec(ExportFormat.WAV32_FLOAT)){}
            val decoded=WavAudio.read(bytes.toByteArray().inputStream())
            val tail=decoded.samples[0].drop(rate/3).sumOf { it.toDouble()*it }
            assertEquals("energy $tail",on,tail>1e-8)
        }
    }
}
