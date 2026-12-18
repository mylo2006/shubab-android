package com.shubab.app

import org.junit.Assert.*
import org.junit.Test

class VocoderSwitchTest {
    @Test fun switchingEverySoundKeepsOtherChannelsAndSharedControls() {
        val original = VoiceScene.CLASSIC.apply(Fx()).withVoicePrimary(amount=.64f)
            .withVoiceSlot(0, VoiceScene.ROBOT.toVoiceSlot(.27f))
            .withVoiceSlot(1, VoiceScene.SPECTRAL.toVoiceSlot(.15f).copy(enabled=false))
            .copy(wet=.72f, enhancedTexture=false)
        for (channel in 0..2) for (preset in VoiceScene.entries) {
            val next = original.replaceVocoderSound(channel,preset)
            assertEquals(original.wet,next.wet)
            assertEquals(original.enhancedTexture,next.enhancedTexture)
            assertEquals(original.voicePrimaryAmount,next.voicePrimaryAmount)
            assertEquals(original.voicePrimaryEnabled,next.voicePrimaryEnabled)
            assertEquals(if(channel==0) preset.name else original.scene,next.scene)
            if(channel!=0) {
                assertEquals(original.conversion,next.conversion)
                assertEquals(original.character,next.character)
            }
            for (i in 0..1) {
                val old=original.voiceSlots[i]!!
                val now=next.voiceSlots[i]!!
                assertEquals(old.enabled,now.enabled)
                assertEquals(old.amount,now.amount)
                if (i+1==channel) assertEquals(preset.name,now.preset) else assertEquals(old,now)
            }
            assertSame(next,next.replaceVocoderSound(channel,preset))
        }
    }

    @Test fun switchingAnUnusedThirdSlotDoesNotStartSecondOrThird() {
        val next=Fx(bypass=true).replaceVocoderSound(2,VoiceScene.HARD)
        assertNull(next.voiceSlots[0])
        assertFalse(next.voiceSlots[1]!!.enabled)
        assertTrue(next.bypass)
    }
}
