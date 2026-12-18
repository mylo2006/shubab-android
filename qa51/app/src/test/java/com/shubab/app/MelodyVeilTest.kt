package com.shubab.app

import java.io.File
import kotlin.math.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class MelodyVeilTest {
    private val rate=24_000
    private val preset=VoiceScene.MELODY_VEIL
    private fun render(input:FloatArray,fx:Fx,block:Int=512):FloatArray {
        val dsp=LiveDsp(AudioData(arrayOf(input),rate))
        val data=FloatArray(block)
        return FloatArray(input.size).also { all ->
            for(i in input.indices step block) {
                val count=min(block,input.size-i)
                dsp.floatBlock(i,count,fx,data)
                data.copyInto(all,i,endIndex=count)
            }
        }
    }
    private fun rms(a:FloatArray,first:Double,last:Double):Double {
        val good=a.sliceArray((first*rate).toInt() until (last*rate).toInt())
        return sqrt(good.asSequence().map { (it*it).toDouble() }.average())
    }
    private fun at(a:FloatArray, hz:Double,first:Double,last:Double):Double {
        var re=0.0; var im=0.0
        for(i in (first*rate).toInt() until (last*rate).toInt()) {
            re+=a[i]*cos(2*PI*hz*i/rate); im+=a[i]*sin(2*PI*hz*i/rate)
        }
        return hypot(re,im)
    }

    @Test fun suppressesUnvoicedHighBandButFollowsBothVoicedNotes() {
        val signal=FloatArray(rate*2) {
            val t=it.toDouble()/rate
            when {
                t in .65..1.15 -> (.16*sin(2*PI*5700*t)+.085*sin(2*PI*6350*t)+.06*sin(2*PI*7030*t)).toFloat()
                t<.65 -> (.19*sin(2*PI*190*t)+.05*sin(4*PI*190*t)).toFloat()
                t>=1.15 && t<1.79 -> (.19*sin(2*PI*265*t)+.05*sin(4*PI*265*t)).toFloat()
                else -> 0f
            }
        }
        val fx=preset.apply(Fx(backing=0f))
        val output=render(signal,fx,511)
        val soft=render(signal,VoiceScene.SOFT_MELODY_VOCODER.apply(Fx(backing=0f)))
        val voiced=.5*(rms(output,.24,.53)+rms(output,1.40,1.70))
        val softVoiced=.5*(rms(soft,.24,.53)+rms(soft,1.40,1.70))
        val veilRatio=rms(output,.86,1.10)/voiced
        val softRatio=rms(soft,.86,1.10)/softVoiced
        assertTrue("Unvoiced transfer veil=$veilRatio soft=$softRatio",veilRatio<softRatio*.22)
        assertTrue("Voiced audibility",voiced>0.035)
        assertTrue(at(output,190.0,.24,.53)>5*at(output,265.0,.24,.53))
        assertTrue(at(output,265.0,1.40,1.70)>5*at(output,190.0,1.40,1.70))
        assertArrayEquals(output,render(signal,fx,256),3e-6f)
        assertArrayEquals(output,render(FloatArray(signal.size){-signal[it]},fx,511),3e-6f)
    }

    @Test fun presetRoundTripsAndWorksAsAnIndependentWetSlot() {
        val source=FloatArray(rate/2){(.19*sin(2*PI*202*it/rate)).toFloat()}
        val fx=preset.apply(Fx(backing=0f))
        val blend=VoiceScene.CLASSIC.apply(Fx(backing=0f)).withVoicePrimary(false)
            .withVoiceSlot(1,preset.toVoiceSlot(1f))
        val restored=Presets.decode(Presets.encode(blend))
        assertTrue(restored.voiceSlots[1]!!.conversion.dictionVeil)
        assertEquals(fx.conversion,Presets.decode(Presets.encode(fx)).conversion)
        assertArrayEquals(render(source,fx),render(source,restored),3e-6f)
        assertFalse(Presets.decode(Presets.encode(VoiceScene.CLASSIC.apply(Fx()))).conversion.dictionVeil)
    }

    /** Optional local-only A/B. Never include the original voice in the repository. */
    @Test fun renderPrivateVocal() {
        val directory=File(System.getenv("SHUBAB_PRIVATE_VEIL_DIR") ?: "/dev/null")
        val input=File(directory,"in.wav")
        assumeTrue(input.isFile)
        val vocal=input.inputStream().use { WavAudio.read(it,directory) {} }
        val dry=Fx(bypass=true,backing=0f)
        for((label,fx) in listOf("dry" to dry,"soft" to VoiceScene.SOFT_MELODY_VOCODER.apply(dry),"veil" to preset.apply(dry))) {
            File(directory,"$label.wav").outputStream().use { output ->
                encodeMix(output,vocal,null,fx,ExportSpec(ExportFormat.WAV32_FLOAT)) {}
            }
        }
    }
}
