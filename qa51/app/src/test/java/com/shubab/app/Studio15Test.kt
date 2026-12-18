package com.shubab.app

import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class Studio15Test {
    private val rate = 24000
    private fun fixture() = AudioData(arrayOf(FloatArray(rate) { i ->
        val t=i.toDouble()/rate
        val a=.045+.035*sin(2*PI*3*t)
        (a*(sin(2*PI*193*t)+.5*sin(2*PI*386*t)+.34*sin(2*PI*965*t)) +
            .022*sin(2*PI*2350*t)).toFloat()
    }),rate)

    private fun render(src: AudioData, fx: Fx): FloatArray {
        val runner=LiveDsp(src)
        val y=FloatArray(src.frames)
        val block=FloatArray(512)
        for (i in y.indices step 512) {
            val n=min(512,y.size-i)
            runner.floatBlock(i,n,fx,block)
            block.copyInto(y,i,0,n)
        }
        assertTrue(y.all { it.isFinite() })
        return y
    }

    @Test fun queuedLoopBoundariesFollowAudibleFrames() {
        val clock=PlaybackClock(1000)
        clock.jump(2000,1000)
        clock.jump(4000,1000)
        assertEquals(2999,clock.at(1999,5000))
        assertEquals(1000,clock.at(2000,5000))
        assertEquals(2999,clock.at(3999,5000))
        assertEquals(1001,clock.at(4001,5000))
    }

    @Test fun wetRobotDoesNotCarrySourcePolarity() {
        val original=fixture()
        val inverted=AudioData(arrayOf(FloatArray(rate) { -original.samples[0][it] }),rate)
        val fx=VoiceScene.ROBOT.apply(Fx())
        val wet=render(original,fx)
        val dry=render(original,fx.copy(wet=0f))
        val half=render(original,fx.copy(wet=.5f))
        assertArrayEquals(wet,render(inverted,fx),1e-6f)
        assertTrue(wet.indices.any { abs(wet[it]-dry[it]) > .02f })
        for (i in wet.indices) assertEquals((wet[i]+dry[i])*.5f,half[i],1e-6f)
    }

    @Test fun tenScenesProduceDistinctPcm() {
        val src=fixture()
        val outputs=VoiceScene.entries.map { render(src,it.apply(Fx())) }
        fun difference(a: FloatArray,b: FloatArray) = a.indices.sumOf { abs(a[it]-b[it]).toDouble() }/a.size
        for(i in outputs.indices) for(j in 0 until i) {
            assertTrue("${VoiceScene.entries[i]}, ${VoiceScene.entries[j]}",difference(outputs[i],outputs[j]) > .001)
        }
    }

    @Test fun rhythmAndEffectOrderPersistAndExportMatches() {
        val src=fixture()
        val fx=VoiceScene.HARD.apply(Fx()).copy(rhythm=RhythmSettings(bpm=122,
            bass=BassSettings(BassKind.REESE,BassPattern.SYNCOPATED,.45f,custom=rhythmSteps(0x1241)),
            beat=BeatSettings(BeatPattern.GARAGE,.4f,offsetMs=List(16){if(it==2) 11 else 0})),
            post=PostSettings(true,.52f,true,.36f,true,.22f,PostStage.entries.reversed()))
        assertEquals(fx,Presets.decode(Presets.encode(fx)))
        val all=render(src,fx)
        assertFalse(all.contentEquals(render(src,fx.copy(rhythm=RhythmSettings()))))
        assertFalse(all.contentEquals(render(src,fx.copy(post=fx.post.copy(order=PostStage.entries)))))
        val out=ByteArrayOutputStream()
        encodeMix(out,src,null,fx,ExportSpec(ExportFormat.WAV24)) {}
        val reopened=WavAudio.read(out.toByteArray().inputStream())
        for (i in all.indices) assertEquals(all[i],reopened.samples[0][i],1.3e-7f)
    }
}
