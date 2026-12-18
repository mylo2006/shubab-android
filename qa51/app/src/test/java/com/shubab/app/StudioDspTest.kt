package com.shubab.app

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.*

class StudioDspTest {
    private val rate = 44100
    private val dryFx = Fx(suppression = 0f, resynthesis = 0f, hybrid = 0f)
    private fun voice(frames: Int = rate, amplitude: Float = .18f) = AudioData(Array(2) { ch ->
        FloatArray(frames) { i ->
            val t = i.toDouble()/rate
            val phase = 2*PI*(132*t+18*t*t)
            (amplitude*(.65+.25*sin(t*20))*((.8*sin(phase+ch*.25))+.22*sin(3*phase))).toFloat()
        }
    },rate)

    private fun render(source: AudioData, fx: Fx, block: Int = 256, backing: AudioData? = null): FloatArray {
        val dsp = LiveDsp(source,backing)
        val result = FloatArray(dsp.frames*dsp.channels)
        val buffer = FloatArray(block*dsp.channels)
        for (i in 0 until dsp.frames step block) {
            val count = min(block,dsp.frames-i)
            dsp.floatBlock(i,count,fx,buffer)
            buffer.copyInto(result,i*dsp.channels,0,count*dsp.channels)
        }
        return result
    }

    private fun difference(a: FloatArray,b: FloatArray) =
        a.indices.sumOf{ abs(a[it]-b[it]).toDouble() }/a.size

    @Test fun conversionEnginesProduceDifferentFiniteSignals() {
        val source = voice()
        val dry = render(source,dryFx)
        val renders = VoiceEngine.entries.drop(1).map { engine ->
            val fx = dryFx.copy(conversion = VoiceSettings(engine = engine))
            val processed = render(source,fx)
            assertTrue(engine.name,processed.all { it.isFinite() } && difference(dry,processed) > .001)
            assertArrayEquals(engine.name,processed,render(source,fx,512),1e-6f)
            processed
        }
        for (i in renders.indices) for (j in 0 until i)
            assertTrue("Engine outputs $i and $j",difference(renders[i],renders[j]) > .001)
    }

    @Test fun postEffectsAndMasterRemainIndependent() {
        val source = voice()
        val dry = render(source,dryFx)
        for (post in listOf(PostSettings(smearOn = true),PostSettings(chorusOn = true),PostSettings(reverbOn = true))) {
            assertTrue(difference(dry,render(source,dryFx.copy(post = post))) > .0001)
        }
        assertTrue(difference(dry,render(source,dryFx.copy(master = MasterSettings(width = 0f)))) > .001)
        val silent = render(source,dryFx.copy(stems = StemSwitches(vocalMute = true)))
        assertTrue(silent.all { it == 0f })
        val solo = render(source,dryFx.copy(stems = StemSwitches(vocalSolo = true)),backing = source)
        assertArrayEquals(dry,solo,0f)
    }

    @Test fun peakCheckRejectsClippingAndLimiterKeepsHeadroom() {
        val source = voice(amplitude = .92f)
        val boosted = dryFx.copy(master = MasterSettings(output = 1f))
        val spec = ExportSpec(ExportFormat.WAV24,48000)
        assertThrows(IllegalArgumentException::class.java) { checkExport(source,null,boosted,spec){} }
        val limited = boosted.copy(master = boosted.master.copy(limiter = true))
        assertTrue(checkExport(source,null,limited,spec){} in .3f.. .99999f)
    }

    @Test fun containerAndMp3WritersExportAllRequestedVariants() {
        val fixture = voice(rate*3+1)
        val settings = dryFx.copy(conversion = VoiceSettings(engine = VoiceEngine.EXTERNAL))
        for (format in ExportFormat.entries) {
            val spec = ExportSpec(format,48000)
            val bytes = ByteArrayOutputStream()
            checkExport(fixture,null,settings,spec){}
            encodeMix(bytes,fixture,null,settings,spec){}
            val data = bytes.toByteArray()
            when (format.ext) {
                "wav" -> {
                    val decoded = WavAudio.read(data.inputStream())
                    assertEquals(48000,decoded.sampleRate)
                    assertEquals(144002,decoded.frames)
                    assertTrue(decoded.samples[0].any { abs(it) > .002f })
                }
                "flac" -> assertEquals("fLaC",String(data,0,4,Charsets.US_ASCII))
                "mp3" -> {
                    val kbps = intArrayOf(0,32,40,48,56,64,80,96,112,128,160,192,224,256,320)
                    assertEquals(0xff,data[0].toInt() and 255)
                    assertEquals(format.bits,kbps[(data[2].toInt() ushr 4) and 15])
                }
            }
            System.getenv("SHUBAB_TEST_OUTPUT")?.let {
                File(it,"export-${format.name}.${format.ext}").writeBytes(data)
            }
        }
    }

    @Test fun presetsRetainNewSettingsAndLoadOldShape() {
        val fx = dryFx.copy(conversion = VoiceSettings(VoiceEngine.EXTERNAL,ExternalCarrier.PULSE,.25f,.2f,
            -.2f,64,9f,37f,.9f,true,180f),post = PostSettings(chorusOn = true),
            master = MasterSettings(limiter = true,output = .8f),stems = StemSwitches(backingMute = true))
        assertEquals(fx,Presets.decode(Presets.encode(fx)))
        val old = JSONObject(Presets.encode(dryFx)).apply {
            put("version",1)
            for (key in listOf("conversion","post","master","stems")) remove(key)
        }
        assertEquals(dryFx,Presets.decode(old.toString()))
    }
}
