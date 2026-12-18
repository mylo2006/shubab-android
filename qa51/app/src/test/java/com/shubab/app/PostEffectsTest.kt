package com.shubab.app

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class PostEffectsTest {
    private val rate = 44100
    private val onset = rate / 4
    private val input = FloatArray(rate) { if (it == onset) .6f else 0f }

    private fun render(fx: Fx): FloatArray {
        val audio = AudioData(arrayOf(input), rate)
        val dsp = LiveDsp(audio)
        return FloatArray(input.size).also { out ->
            val block = FloatArray(256)
            for (start in out.indices step block.size) {
                val count = min(block.size,out.size-start)
                dsp.floatBlock(start,count,fx,block)
                block.copyInto(out,start,endIndex = count)
            }
            assertTrue(out.all { it.isFinite() && abs(it) < 1f })
        }
    }

    private fun energy(pcm: FloatArray, beginMs: Int, endMs: Int): Double =
        (onset+rate*beginMs/1000 until onset+rate*endMs/1000).sumOf { pcm[it].toDouble().pow(2) }

    private fun independent(post: PostSettings) =
        Fx(bypass = true, conversion = VoiceSettings(engine = VoiceEngine.CLASSIC), post = post)

    @Test fun chorusMaxCreatesTwoDelayedVoicesWithConversionBypassed() {
        val dry = render(independent(PostSettings()))
        val max = render(independent(PostSettings(chorusOn = true, chorus = 1f)))
        val low = render(independent(PostSettings(chorusOn = true, chorus = .25f)))
        val early = energy(max,7,13)
        val later = energy(max,14,21)
        assertArrayEquals(input,dry,0f)
        assertEquals(0f,max[onset],1e-6f)
        assertTrue("First delayed voice: $early",early > .025)
        assertTrue("Second delayed voice: $later",later > .025)
        assertTrue(early + later > 6 * energy(low,7,21))
        assertTrue(energy(max,27,150) < 1e-10)
        println("chorus energy 7–13 / 14–21ms: $early / $later; 25% combined: ${energy(low,7,21)}")
    }

    @Test fun reverbMaxProducesDecayingDiffuseTailWithConversionBypassed() {
        val max = render(independent(PostSettings(reverbOn = true, reverb = 1f)))
        val low = render(independent(PostSettings(reverbOn = true, reverb = .25f)))
        val early = energy(max,22,70)
        val tail = energy(max,80,230)
        val late = energy(max,400,550)
        assertEquals(input[onset],max[onset],0f)
        assertTrue("Early reflection energy: $early",early > .03)
        assertTrue("Reverb tail energy: $tail",tail > .005)
        assertTrue(tail > 10 * late)
        assertTrue(tail > 8 * energy(low,80,230))
        println("reverb 22–70 / 80–230 / 400–550ms energy: $early / $tail / $late; 25% tail: ${energy(low,80,230)}")
    }

    @Test fun intactSongReverbUsesSamePcmForPreviewAndExportWithoutStems() {
        val src = AudioData(arrayOf(input), rate)
        val fx = independent(PostSettings(reverbOn = true, reverb = .8f, target = FxTarget.MIX))
            .copy(wholeMixInput = true)
        val preview = render(fx)
        val exported = FloatArray(input.size)
        var offset = 0
        val export = MixRender(src,null,fx,ExportSpec())
        export.blocks({}) { data, count ->
            val within = minOf(count,(input.size-offset).coerceAtLeast(0))
            if (within>0) data.copyInto(exported,offset,endIndex=within)
            offset += count
        }
        assertEquals(export.frames,offset)
        assertTrue(offset>input.size)
        assertTrue(energy(preview,22,230) > .01)
        assertArrayEquals(preview, exported, 1e-6f)
    }

    @Test fun smearPersistsBeyondTheAnalysisWindowWithConversionBypassed() {
        val max = render(independent(PostSettings(smearOn = true, smear = 1f)))
        val low = render(independent(PostSettings(smearOn = true, smear = .25f)))
        val spread = energy(max,35,140)
        val initial = energy(max,4,35)
        assertEquals(0f,max[onset],1e-6f)
        assertTrue("Smearing energy after the FFT frame: $spread",spread > .0001)
        assertTrue(spread > .1 * initial)
        assertTrue(spread > 5 * energy(low,35,140))
        assertTrue(spread > 30 * energy(max,400,540))
        println("smear 4–35 / 35–140ms energy: $initial / $spread; 25% tail: ${energy(low,35,140)}")
    }

    @Test fun masterGainRemainsIndependentAndClassicPresetResetsComparisonStages() {
        val p = PostSettings(reverbOn = true, reverb = 1f)
        val fx = independent(p).copy(wet = 0f)
        val wet = render(fx)
        val quieter = render(fx.copy(master = MasterSettings(output = 1f/3f)))
        val expected = 10.0.pow(-6.0/20)
        for (i in onset until wet.size) assertEquals(wet[i]*expected,quieter[i].toDouble(),2e-6)
        val preset = Presets.classic(fx.copy(vocal = .6f, backing = .2f, master = MasterSettings(output = .8f)))
        assertEquals(VoiceSettings(engine = VoiceEngine.CLASSIC,wave = ExternalCarrier.SAW),preset.conversion)
        assertFalse(preset.bypass)
        assertEquals(1f,preset.wet,0f)
        assertEquals(PostSettings(),preset.post)
        assertEquals(MasterSettings(),preset.master)
        assertEquals(.6f,preset.vocal,0f)
        assertEquals(.2f,preset.backing,0f)
    }
}
