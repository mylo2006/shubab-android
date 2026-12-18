package com.shubab.app

import org.junit.Assert.*
import org.junit.Test

class StudioGuideTest {
    @Test fun allWorkScreensHaveUniqueReachableBeginnerTopics() {
        val ids = studioGuide.map { it.id }
        assertEquals(ids.size, ids.distinct().size)
        assertTrue(WorkTab.entries.all { guideIdFor(it) in ids })
        assertTrue(listOf("start","play","split","files","export","finish").all { it in ids })
        assertTrue(studioGuide.all {
            it.steps.size in 2..3 && (listOf(it.title,it.purpose,it.tip) + it.steps).all { line ->
                line.ko.isNotBlank() && line.en.isNotBlank()
            }
        })
    }

    @Test fun openingNamedVoicePresetRestoresBothVoicesWithoutReplacingOtherBuses() {
        val current = Fx(backing=.29f, post=PostSettings(reverbOn=true),master=MasterSettings(width=.67f))
        val named = VoiceScene.SOFT_MELODY_VOCODER.apply(Fx())
            .copy(voiceLayer=VoiceLayer(VoiceScene.CLASSIC.name,.31f))
        val restored = Presets.restoreVoice(current,Presets.decode(Presets.encode(named)))
        assertEquals(named.voiceLayer,restored.voiceLayer)
        assertEquals(named.conversion,restored.conversion)
        assertEquals(current.backing,restored.backing,0f)
        assertEquals(current.post,restored.post)
        assertEquals(current.master,restored.master)
        assertNull(Presets.restoreVoice(restored,named.copy(voiceLayer=null)).voiceLayer)
    }
}
