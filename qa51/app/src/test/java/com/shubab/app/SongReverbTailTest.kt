package com.shubab.app
import java.io.ByteArrayOutputStream
import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class SongReverbTailTest {
    private val rate=48000
    private val n=16331
    private val song=AudioData(arrayOf(FloatArray(n){ i ->
        if(i<n-rate/15) 0f else (.22*sin(2*PI*300*i/rate)+.14*sin(2*PI*1570*i/rate)).toFloat()
    }),rate)
    private val fx=Fx(bypass=true,wholeMixInput=true,post=PostSettings(reverbOn=true,reverb=1f,target=FxTarget.MIX))
    private val wav=ExportSpec(ExportFormat.WAV32_FLOAT)
    private fun export(input:AudioData, settings:Fx, spec:ExportSpec):AudioData {
        val output=ByteArrayOutputStream()
        encodeMix(output,input,null,settings,spec){}
        return output.toByteArray().inputStream().use{WavAudio.read(it)}
    }

    @Test fun sameDirectSongAndAudibleTailThenSilence() {
        val out=export(song,fx,wav)
        val replay=LiveDsp(song)
        for(at in 0 until n step 512){
            val count=min(512,n-at)
            val block=FloatArray(count)
            replay.floatBlock(at,count,fx,block)
            for(i in 0 until count) assertEquals(block[i],out.samples[0][at+i],0f)
        }
        assertEquals(n+(1.1f*rate).roundToInt(),out.frames)
        assertTrue((n until n + rate/10).maxOf{abs(out.samples[0][it])}>.01f)
        assertEquals(0f,out.samples[0][out.frames-1],0f)
        assertTrue((out.frames-rate/20 until out.frames).maxOf{abs(out.samples[0][it])}<.0005f)
        assertTrue(checkExport(song,null,fx,wav){} in .01f.. .99f)
    }

    @Test fun dryStemAndOtherRoutesKeepDuration() {
        val cases=listOf(
            fx.copy(post=PostSettings()) to wav,
            fx.copy(post=fx.post.copy(reverb=0f)) to wav,
            fx.copy(post=fx.post.copy(wet=0f)) to wav,
            fx.copy(post=fx.post.copy(target=FxTarget.BACKING)) to wav,
            fx.copy(post=fx.post.copy(chorusOn=true)) to wav,
            fx.copy(post=fx.post.copy(delayOn=true),wholeMixInput=false) to wav,
            fx.copy(post=fx.post.copy(delayOn=true)) to wav.copy(vocalOnly=true),
            fx.copy(wholeMixInput=false) to wav,
            fx to wav.copy(vocalOnly=true),fx to wav.copy(originalStem=true)
        )
        for((f,s) in cases) assertEquals(n,export(song,f,s).frames)
        val off=export(song,fx.copy(post=PostSettings()),wav)
        for(i in 0 until n) assertEquals(song.samples[0][i],off.samples[0][i],0f)
    }

    @Test fun aPlainReverbAndDelayChainRingsOutWithoutChangingSongAudio() {
        val delayed = fx.copy(post=fx.post.copy(delayOn=true,delay=.35f))
        val out = export(song,delayed,wav)
        val plain = export(song,fx,wav)
        assertTrue(out.frames > plain.frames)
        assertTrue(out.frames < n+rate*4)
        val replay = LiveDsp(song)
        for (at in 0 until n step 512) {
            val count = min(512,n-at)
            val block = FloatArray(count)
            replay.floatBlock(at,count,delayed,block)
            assertArrayEquals(block, FloatArray(count) { out.samples[0][at+it] },0f)
        }
        val echo = (rate*POST_DELAY_SECONDS).toInt()
        val first = (n+echo-rate/15 until n+echo).maxOf { abs(out.samples[0][it]) }
        assertTrue("Post-EOF echo was lost: $first",first>.025f)
        assertEquals(0f,out.samples[0].last(),0f)
        assertEquals(plain.frames,export(song,delayed.copy(post=delayed.post.copy(delay=0f)),wav).frames)
        val other = delayed.copy(post=delayed.post.copy(chorusOn=true))
        assertEquals(n,export(song,other,wav).frames)
    }

    @Test fun tailFollowsExportSpeedWithoutChangingGeneratedRhythmDuration() {
        val generated=fx.copy(rhythm=RhythmSettings(beat=BeatSettings(strength=.3f)))
        assertEquals(n,MixRender(song,null,generated,wav).frames)
        for(speed in listOf(.85f,1.15f)){
            val out=export(song,fx.copy(songSpeed=speed),wav)
            assertEquals(scaledSongFrames(n+52800,speed),out.frames)
            val quietStart=(out.frames-rate/25).coerceAtLeast(0)
            assertTrue((quietStart until out.frames).maxOf{abs(out.samples[0][it])}<.005f)
        }
    }

    @Test fun loadedStemBoostsRingWithoutIntroducingDrySamplesAfterSourceEnd() {
        val boosted=fx.copy(originalBoost=OriginalBoostSettings(bassOn=true,bassDb=3f,drumsOn=true,drumsDb=3f),
            originalRhythm=OriginalRhythmInputs(bass=song,drums=song))
        val result=export(song,boosted,wav)
        val live=LiveDsp(song)
        for(at in 0 until n step 512) {
            val count=min(512,n-at)
            val expected=FloatArray(count)
            live.floatBlock(at,count,boosted,expected)
            assertArrayEquals(expected,FloatArray(count){result.samples[0][at+it]},0f)
        }
        assertEquals(n+52800,result.frames)
        assertTrue((n until n+rate/10).maxOf{abs(result.samples[0][it])}>.01f)
        assertEquals(0f,result.samples[0].last(),0f)

        val overlong=AudioData(arrayOf(FloatArray(n+1){.1f}),rate)
        val empty=AudioData(arrayOf(FloatArray(0)),rate)
        for (unsupported in listOf(null,empty,overlong)) {
            val unsupportedFx=boosted.copy(originalRhythm=boosted.originalRhythm.copy(drums=unsupported))
            assertEquals(n,MixRender(song,null,unsupportedFx,wav).frames)
        }
    }

    @Test fun tailSurvivesSampleRateConversion() {
        val out=export(song,fx,wav.copy(rate=44100))
        val withTail=n+52800
        assertEquals((withTail*44100L+rate-1)/rate,out.frames.toLong())
        assertEquals(44100,out.sampleRate)
        val at=ceil(n*44100.0/rate).toInt()
        assertTrue((at until at+4410).maxOf{abs(out.samples[0][it])}>.01f)
        assertTrue(abs(out.samples[0][out.frames-1])<1e-5f)
    }
}
