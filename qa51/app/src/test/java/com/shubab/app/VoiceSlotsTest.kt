package com.shubab.app

import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class VoiceSlotsTest {
    private val rate = 24000
    private val signal = FloatArray(9600) { i ->
        val t = i.toDouble()/rate
        val phase = 2*PI*(220*t+8*t*t)
        ((.18*sin(phase)+.067*sin(2*phase)+.042*sin(5*phase))*(.75+.18*sin(2*PI*6*t))).toFloat()
    }
    private val source = AudioData(arrayOf(signal),rate)
    private val slotA = VoiceScene.CLASSIC.apply(Fx(backing=0f))
    private val slotB = VoiceScene.SOFT_MELODY_VOCODER.toVoiceSlot(.5f)
    private val slotC = VoiceScene.SPECTRAL.toVoiceSlot(.75f)
    private val three = slotA.withVoicePrimary(amount=.6f).withVoiceSlot(0,slotB).withVoiceSlot(1,slotC)

    private fun render(
        settings: Fx, block: Int = 512, input: AudioData = source, backing: AudioData? = null,
        changeAt: Int = Int.MAX_VALUE, after: Fx = settings, reference: Boolean = false,
    ): FloatArray {
        val dsp = LiveDsp(input, backing)
        val scratch = FloatArray(block*dsp.channels)
        return FloatArray(dsp.frames*dsp.channels).also { out ->
            for (i in 0 until dsp.frames step block) {
                val n = min(block,dsp.frames-i)
                dsp.floatBlock(i,n,if (i < changeAt) settings else after,scratch,reference)
                scratch.copyInto(out,i*dsp.channels,endIndex=n*dsp.channels)
            }
        }
    }

    private fun alone(slot: VoiceSlot): FloatArray = render(Fx(backing=0f,scene=slot.preset,
        conversion=slot.conversion,character=slot.character,enhancedTexture=true))

    @Test fun threeIndependentOutputsMixOnceWithBoundedSharedHeadroom() {
        val a = render(slotA)
        val b = alone(slotB)
        val c = alone(slotC)
        val output = render(three)
        val denominator = .6f + slotB.amount + slotC.amount
        assertArrayEquals(FloatArray(signal.size) {
            (.6f*a[it]+slotB.amount*b[it]+slotC.amount*c[it])/denominator
        },output,4e-6f)
        assertTrue(output.indices.any { abs(output[it]-a[it]) > .015f })
        val backing = AudioData(arrayOf(FloatArray(signal.size) { if (it % 2 == 0) 1f else -1f }),rate)
        assertTrue(render(three.copy(backing=1f),backing=backing).all { abs(it) <= .970001f })
    }

    @Test fun disablingALeavesBothOthersAndEditingBChangesOnlyItsContribution() {
        val afx = three.withVoicePrimary(enabled=false)
        val old = render(afx)
        val changed = slotB.copy(conversion=slotB.conversion.copy(strength=.66f),
            character=slotB.character.copy(synth=.61f,formant=-.4f))
        val next = render(afx.withVoiceSlot(0,changed))
        val bOld = alone(slotB)
        val bNew = alone(changed)
        val c = alone(slotC)
        assertTrue(next.indices.any { abs(next[it]-old[it]) > .01f })
        assertArrayEquals(FloatArray(signal.size) { (slotB.amount*bNew[it]+slotC.amount*c[it])/1.25f },next,4e-6f)
        assertArrayEquals(FloatArray(signal.size) { (slotB.amount*bOld[it]+slotC.amount*c[it])/1.25f },old,4e-6f)
        val cOnly = afx.withVoiceSlot(0,changed.copy(enabled=false))
        assertArrayEquals(FloatArray(signal.size) { slotC.amount*c[it] },render(cOnly),4e-6f)
        assertArrayEquals(signal,render(cOnly.withVoiceSlot(1,slotC.copy(enabled=false))),0f)
        assertArrayEquals(signal,render(three.copy(bypass=true)),0f)
        assertArrayEquals(signal,render(three,reference=true),2e-7f)
    }

    @Test fun everyVoiceMenuChoiceProducesProcessedPcmInAnExtraSlot() {
        for (scene in VoiceScene.entries) {
            val slot = scene.toVoiceSlot(1f)
            val isolated = slotA.withVoicePrimary(enabled=false).withVoiceSlot(1,slot)
            val pcm = render(isolated)
            assertTrue(scene.name,pcm.all(Float::isFinite))
            assertTrue(scene.name,pcm.indices.any { abs(pcm[it]-signal[it]) > .01f })
            assertTrue(scene.name,pcm.any { abs(it) > .01f })
            assertArrayEquals(scene.name,alone(slot),pcm,4e-6f)
        }
    }

    @Test fun exportedPcmMatchesPreviewAtTheSameBlockSchedule() {
        val preview = render(three)
        val exported = FloatArray(signal.size)
        var written = 0
        MixRender(source,null,three,ExportSpec()).blocks({}) { samples,count ->
            samples.copyInto(exported,written,endIndex=count)
            written += count
        }
        assertEquals(signal.size,written)
        assertArrayEquals(preview,exported,0f)
    }

    @Test fun offStateAndIndependentSettingsSurviveSaveAndLegacyPairMigration() {
        val legacy = slotA.copy(voiceLayer=VoiceLayer(slotB.preset,.35f))
        val decoded = Presets.decode(Presets.encode(legacy))
        assertEquals(legacy.voiceLayer,decoded.voiceLayer)
        val migrated = decoded.withVoicePrimary()
        assertEquals(.65f,migrated.voicePrimaryAmount,1e-7f)
        assertEquals(.35f,migrated.extraVoiceSlots()[0]!!.amount,0f)
        assertArrayEquals(render(legacy),render(migrated),4e-6f)
        assertArrayEquals(render(legacy),render(legacy,changeAt=2048,after=migrated),4e-6f)
        val edited = three.withVoicePrimary(enabled=false,amount=.21f).withVoiceSlot(0,
            slotB.copy(enabled=false,amount=.86f,character=slotB.character.copy(synth=.26f,formant=.66f),
                conversion=slotB.conversion.copy(attack=23f,release=53f,tracking=false)))
        val restored = Presets.decode(Presets.encode(edited))
        assertEquals(edited.voiceSlots,restored.voiceSlots)
        assertEquals(edited.voicePrimaryEnabled,restored.voicePrimaryEnabled)
        assertEquals(edited.voicePrimaryAmount,restored.voicePrimaryAmount,0f)
        assertArrayEquals(render(edited),render(restored),0f)
        assertEquals(edited.voiceSlots,Presets.restoreVoice(Fx(),restored).voiceSlots)
    }

    @Test fun removingOneSlotReleasesRatherThanDroppingItsAudioOnTheNextFrame() {
        val before = three.withVoiceSlot(1,null)
        val after = before.withVoiceSlot(0,slotB.copy(enabled=false))
        val sustained = render(before)
        val removed = render(before,changeAt=2048,after=after)
        val solo = render(after)
        assertEquals(sustained[2048],removed[2048],.002f)
        assertTrue((2060 until 2250).any { abs(removed[it]-solo[it]) > .005f })
        assertArrayEquals(solo.copyOfRange(7680,signal.size),removed.copyOfRange(7680,signal.size),3e-5f)
    }
}
