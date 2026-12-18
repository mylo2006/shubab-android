package com.shubab.app

import java.io.File
import kotlin.math.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Private user-owned vocal, never embedded in the source or distributed APK. */
class VoclibActualVoiceTest {
    @Test fun realVoiceRendersAndPlaybackEqualsExport() {
        val source=System.getenv("SHUBAB_VOCLIB_PRIVATE_INPUT")?.let(::File)
        val dir=System.getenv("SHUBAB_VOCLIB_PRIVATE_OUT")?.let(::File)
        assumeTrue(source?.isFile == true && dir != null)
        val vocal=source!!.inputStream().use{ WavAudio.read(it) }
        dir!!.mkdirs()
        val robot=VoiceScene.MELODIC_ROBOT.apply(Fx(backing=0f))
        val soft=VoiceScene.SOFT.apply(Fx(backing=0f))
        val hard=VoiceScene.HARD.apply(Fx(backing=0f))
        val triple=robot.withVoicePrimary(amount=.55f)
            .withVoiceSlot(0,VoiceScene.SOFT.toVoiceSlot(.32f))
            .withVoiceSlot(1,VoiceScene.HARD.toVoiceSlot(.26f))
        val specs=listOf("robot" to robot,"soft" to soft,"hard" to hard,"three-slots" to triple)
        val sourceRms=sqrt(vocal.samples[0].let{s->
            (0 until s.size).sumOf{i->s[i].toDouble()*s[i]}/s.size
        })
        for((name,fx) in specs) {
            val live=LiveDsp(vocal)
            val buffer=FloatArray(512*live.channels)
            val pcm=Array(live.channels){FloatArray(live.frames)}
            val t=System.nanoTime()
            var peak=0f;var power=0.0;var n=0
            for(frame in 0 until live.frames step 512) {
                val count=min(512,live.frames-frame)
                live.floatBlock(frame,count,fx,buffer)
                for(i in 0 until count) for(ch in 0 until live.channels) {
                    val value=buffer[i*live.channels+ch]
                    assertTrue("$name finite",value.isFinite())
                    peak=max(peak,abs(value));power+=value.toDouble()*value;n++
                    pcm[ch][frame+i]=value
                }
            }
            val seconds=(System.nanoTime()-t)/1e9
            val rms=sqrt(power/n)
            assertTrue("$name audible peak=$peak rms=$rms",rms>sourceRms*.015 && peak<1.0f)
            val export=MixRender(vocal,null,fx,ExportSpec(ExportFormat.WAV32_FLOAT,vocal.sampleRate))
            var frame=0;var error=0f
            export.blocks({}) {data,count->
                for(i in 0 until count) for(ch in 0 until export.channels)
                    error=max(error,abs(data[i*export.channels+ch]-pcm[ch][frame+i]))
                frame+=count
            }
            assertEquals(live.frames,frame)
            assertEquals("$name preview/export",0f,error,1e-6f)
            File(dir,"$name.wav").writeBytes(WavAudio.writePcm16(AudioData(pcm,vocal.sampleRate)))
            println("REAL_VOCODER name=$name trial=${BuildConfig.VOCLIB_TRIAL} frames=$n sourceRms=$sourceRms peak=$peak rms=$rms renderSec=$seconds exportError=$error")
        }
    }
}
