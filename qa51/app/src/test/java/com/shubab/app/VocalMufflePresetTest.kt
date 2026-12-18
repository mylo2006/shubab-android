package com.shubab.app

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class VocalMufflePresetTest {
    @Test fun scopeAndAmountRoundTripWithProjectPreset() {
        val value=VocalMuffleSettings(true,.62f,true,72.25,88.75)
        val fx=Fx(post=PostSettings(muffle=value))
        assertEquals(value,Presets.decode(Presets.encode(fx)).post.muffle)
        assertEquals(value,StudioEffects(enabled=true,post=true).applyTo(fx).post.muffle)
        assertFalse(StudioEffects(enabled=true,post=false).applyTo(fx).post.muffle.enabled)
    }

    @Test fun doubleHasIndependentRangeAndAmount() {
        val muffle=VocalMuffleSettings(true,.62f,true,72.25,88.75)
        val double=VocalDoubleSettings(true,.37f,true,11.0,15.5)
        val post=PostSettings(muffle=muffle,doubleTrack=double)
        val decoded=Presets.decode(Presets.encode(Fx(post=post))).post
        assertEquals(muffle,decoded.muffle)
        assertEquals(double,decoded.doubleTrack)
    }

    @Test fun oldPresetIsOffAndUnfinishedSectionDoesNotBecomeWholeSong() {
        val legacy=JSONObject(Presets.encode(Fx()))
        legacy.getJSONObject("post").remove("muffle")
        legacy.getJSONObject("post").remove("doubleTrack")
        assertFalse(Presets.decode(legacy.toString()).post.doubleTrack.enabled)
        assertFalse(Presets.decode(legacy.toString()).post.muffle.enabled)
        val pending=VocalMuffleSettings(true,.45f,true,60.0,null)
        val restored=Presets.decode(Presets.encode(Fx(post=PostSettings(muffle=pending)))).post.muffle
        assertEquals(pending,restored)
        assertFalse(restored.hasValidSection())
    }
}
