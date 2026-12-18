package com.shubab.app

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceLayerTest {
    private val rate = 24_000
    private val frames = 8_400
    private val dry = FloatArray(frames) { i ->
        val t = i.toDouble() / rate
        ((.29 * sin(2 * PI * 220 * t) + .075 * sin(2 * PI * 440 * t)) *
            (.72 + .23 * cos(2 * PI * 5 * t))).toFloat()
    }
    private val vocal = AudioData(arrayOf(dry),rate)
    private val accompaniment = Array(2) { ch -> FloatArray(frames) { i ->
        ((.09 + .03 * ch) * sin(2 * PI * (315 + 60 * ch) * i / rate)).toFloat()
    } }
    private val backing = AudioData(accompaniment,rate)
    private val primary = VoiceScene.CLASSIC.apply(Fx(vocal=1f,backing=0f))
    private val second = VoiceScene.SOFT_MELODY_VOCODER
    private val secondary = second.apply(Fx(vocal=1f,backing=0f))

    private fun render(
        fx: Fx,
        accompaniment: AudioData? = null,
        block: Int = 511,
        original: AudioData? = null,
        reference: Boolean = false,
    ): FloatArray {
        val dsp = LiveDsp(vocal,accompaniment,original)
        val channels = dsp.channels
        val scratch = FloatArray(block * channels)
        return FloatArray(dsp.frames * channels).also { result ->
            for (first in 0 until dsp.frames step block) {
                val n = minOf(block,dsp.frames-first)
                dsp.floatBlock(first,n,fx,scratch,reference)
                scratch.copyInto(result,first*channels,endIndex=n*channels)
            }
        }
    }

    @Test fun independentWetLayersAreMixedBeforeSingleDryBackingAndMasterBus() {
        val amount = .38f
        val wet = .73f
        val vocalGain = .65f
        val backingGain = .77f
        val masterSettings = MasterSettings(
            eq=TrackSettings(eq=List(10) { if (it == 3) 3f else 0f }),
            output=.6f,width=.7f,compression=.48f,limiter=true,
        )
        val two = primary.copy(
            voiceLayer=VoiceLayer(second.name,amount),wet=wet,
            vocal=vocalGain,backing=backingGain,master=masterSettings,
        )
        val a = render(primary)
        val b = render(secondary)
        assertTrue(a.indices.any { abs(a[it]-b[it]) > .02f })
        val combined = render(two,backing,block=731)
        val bus = MasterBus(rate,2).also { it.configure(masterSettings) }
        val frame = FloatArray(2)
        val expected = FloatArray(combined.size)
        for (i in 0 until frames) {
            val vocalWet = a[i] * (1f-amount) + b[i] * amount
            val vocalBus = (dry[i] + wet*(vocalWet-dry[i])) * vocalGain
            for (ch in 0..1) frame[ch] = vocalBus + accompaniment[ch][i]*backingGain
            bus.sample(frame,masterSettings)
            for (ch in 0..1) expected[i*2+ch] = frame[ch]
        }
        assertArrayEquals(expected,combined,5e-6f)
        assertArrayEquals(combined,render(two,backing,block=256),5e-6f)
    }

    @Test fun offAndDuplicateLeaveTheOldSignalAloneAndFullSecondaryMatchesItsOwnSignal() {
        val baseline = render(primary)
        assertArrayEquals(baseline,render(primary.copy(voiceLayer=VoiceLayer(second.name,0f))),0f)
        assertArrayEquals(baseline,render(primary.copy(voiceLayer=VoiceLayer(VoiceScene.CLASSIC.name,.55f))),0f)
        assertArrayEquals(render(secondary),render(primary.copy(voiceLayer=VoiceLayer(second.name,1f))),5e-6f)
    }

    @Test fun removingOrReplacingALayerReleasesItBeforeStartingTheNext() {
        val old = VoiceLayer(second.name,.8f)
        val replacement = VoiceLayer(VoiceScene.ROBOT.name,.7f)
        val block = 256
        val changeAt = 1024
        fun transition(next: VoiceLayer?): FloatArray {
            val dsp = LiveDsp(vocal)
            val out = FloatArray(frames)
            val scratch = FloatArray(block)
            val before = primary.copy(voiceLayer=old)
            val after = primary.copy(voiceLayer=next)
            for (i in 0 until frames step block) {
                val size = minOf(block,frames-i)
                dsp.floatBlock(i,size,if (i < changeAt) before else after,scratch)
                scratch.copyInto(out,i,endIndex=size)
            }
            return out
        }
        val sustained = render(primary.copy(voiceLayer=old),block=block)
        val dryOfLayer = render(primary,block=block)
        val removed = transition(null)
        val swapped = transition(replacement)
        assertEquals(sustained[changeAt],removed[changeAt],.001f)
        assertTrue((changeAt until changeAt+256).any { abs(removed[it]-dryOfLayer[it]) > .01f })
        assertArrayEquals(
            removed.copyOfRange(changeAt,changeAt+512),
            swapped.copyOfRange(changeAt,changeAt+512),
            0f,
        )
        assertArrayEquals(dryOfLayer.copyOfRange(5120,frames),removed.copyOfRange(5120,frames),0f)
        assertTrue((5120 until frames).any { abs(swapped[it]-removed[it]) > .01f })
    }

    @Test fun disabledVoiceAndOriginalComparisonDoNotPlayEitherLayer() {
        val stacked = primary.copy(voiceLayer=VoiceLayer(second.name,.65f))
        val gate = StudioEffects(enabled=true,voice=false)
        assertArrayEquals(dry,render(gate.applyTo(stacked)),0f)
        val original = AudioData(arrayOf(FloatArray(frames) { i -> .02f * cos(i*.22).toFloat() }),rate)
        assertArrayEquals(
            FloatArray(frames) { original.samples[0][it] },
            render(stacked,original=original,reference=true),
            2e-7f,
        )
    }

    @Test fun projectPresetRoundTripRetainsTheSecondVocoderAndItsBlend() {
        val stacked = primary.copy(voiceLayer=VoiceLayer(second.name,.38f))
        val restored = Presets.decode(Presets.encode(stacked))
        assertEquals(stacked.voiceLayer,restored.voiceLayer)
        assertEquals(stacked.conversion,restored.conversion)
        assertEquals(stacked.scene,restored.scene)
        assertNull(Presets.decode(Presets.encode(primary)).voiceLayer)
        assertArrayEquals(render(stacked),render(restored),0f)
    }
}
