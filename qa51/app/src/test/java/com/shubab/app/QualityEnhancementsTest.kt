package com.shubab.app

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class QualityEnhancementsTest {
    private val bass = 0
    private val snare = 3
    private val beat = 5
    private val rate = 24000

    @Test fun togglesComposeAndRemoveOnlyTheirOwnContribution() {
        val initial = MasterSettings()
        val low = initial.toggleQualityPreset(bass)
        val both = low.toggleQualityPreset(snare)
        assertEquals(low, initial.toggleQualityPreset(snare).toggleQualityPreset(bass).toggleQualityPreset(snare))
        assertEquals((1 shl bass) or (1 shl snare), both.activeQualityPresetMask())
        assertEquals(listOf(0f,5f,4f,3f,0f,0f,5f,0f,0f,0f),both.qualityCurve.eq)
        assertEquals(initial.toggleQualityPreset(snare),both.toggleQualityPreset(bass))
        assertEquals(TrackSettings(),both.toggleQualityPreset(bass).toggleQualityPreset(snare).qualityCurve)
        assertEquals(7.5f,both.setQualityPresets(both.activeQualityPresetMask(),150).qualityCurve.eq[1],0f)
        val all = initial.setQualityPresets(allQualityPresetsMask,150)
        assertTrue(all.qualityCurve.eq.all { it in -12f..12f })
    }

    @Test fun persistenceKeepsStackAndReadsOlderSinglePreset() {
        val both = MasterSettings().toggleQualityPreset(bass).toggleQualityPreset(snare)
            .setQualityPresets((1 shl bass) or (1 shl snare),135)
        assertEquals(both,Presets.decode(Presets.encode(Fx(master=both))).master)
        val single = MasterSettings().toggleQualityPreset(bass)
        val legacyJson = JSONObject(Presets.encode(Fx(master=single)))
        legacyJson.getJSONObject("master").let {
            it.remove("qualityPresetMask")
            it.remove("qualityPercent")
        }
        val restored = Presets.decode(legacyJson.toString()).master
        assertEquals(single.qualityCurve,restored.qualityCurve)
        assertEquals(1 shl bass,restored.activeQualityPresetMask())
        assertEquals(single.toggleQualityPreset(snare),restored.toggleQualityPreset(snare))
    }

    @Test fun independentBassAndBeatStrengthsPreserveOverallAndOneAnother() {
        val initial = MasterSettings().setQualityPresets(0,80)
        assertEquals(100,initial.qualityPresetPercent(bass))
        assertEquals(100,initial.qualityPresetPercent(beat))
        val both = initial.setQualityPresetPercent(bass,120).setQualityPresetPercent(beat,65)
        assertEquals((1 shl bass) or (1 shl beat),both.activeQualityPresetMask())
        assertEquals(80,both.qualityPercent)
        assertEquals(120,both.qualityPresetPercent(bass))
        assertEquals(65,both.qualityPresetPercent(beat))
        assertEquals(6.88f,both.qualityCurve.eq[1],1e-5f)
        assertEquals(3.84f,both.qualityCurve.eq[2],1e-5f)
        assertEquals(2.08f,both.qualityCurve.eq[7],1e-5f)
        val bassOff = both.setQualityPresetPercent(bass,0)
        assertEquals(1 shl beat,bassOff.activeQualityPresetMask())
        assertEquals(65,bassOff.qualityPresetPercent(beat))
        assertEquals(2.08f,bassOff.qualityCurve.eq[1],1e-5f)
        assertEquals(0f,bassOff.qualityCurve.eq[2],0f)
        assertEquals(100,bassOff.toggleQualityPreset(bass).qualityPresetPercent(bass))
        assertEquals(both,both.toggleQualityPreset(bass).toggleQualityPreset(bass))
        val louderOverall = both.setQualityPresets(both.activeQualityPresetMask(),100)
        assertEquals(120,louderOverall.qualityPresetPercent(bass))
        assertEquals(65,louderOverall.qualityPresetPercent(beat))
        assertEquals(8.6f,louderOverall.qualityCurve.eq[1],1e-5f)
    }

    @Test fun independentStrengthsPersistAndLegacyStrengthsDefaultWithoutChangingTheCurve() {
        val defaultStack = MasterSettings().toggleQualityPreset(bass).toggleQualityPreset(beat)
            .setQualityPresets((1 shl bass) or (1 shl beat),115)
        val custom = defaultStack.setQualityPresetPercent(bass,0).setQualityPresetPercent(beat,135)
        assertEquals(custom,Presets.decode(Presets.encode(Fx(master=custom))).master)
        val legacy = JSONObject(Presets.encode(Fx(master=defaultStack)))
        legacy.getJSONObject("master").also {
            it.remove("bassQualityPercent")
            it.remove("beatQualityPercent")
        }
        assertEquals(defaultStack,Presets.decode(legacy.toString()).master)
    }

    @Test fun individuallyBoostedSinglePresetGetsPeakProtection() {
        val hot = FloatArray(rate) { (.94*sin(2*PI*63*it/rate)).toFloat() }
        val boosted = MasterSettings().setQualityPresetPercent(bass,145)
        assertTrue(boosted.needsQualityPeakProtection())
        assertTrue(render(boosted,hot).maxOf { abs(it) } in 0.9f..0.966f)
        assertFalse(MasterSettings().setQualityPresetPercent(bass,95).needsQualityPeakProtection())
    }

    private fun render(p:MasterSettings, sample:FloatArray, enabled:Boolean=true, quality:Boolean=true):FloatArray {
        val audio = AudioData(arrayOf(sample),rate)
        val plan = StudioEffects(enabled=enabled,quality=quality).applyTo(
            Fx(bypass=true,master=p,wholeMixInput=true))
        return FloatArray(audio.frames).also { LiveDsp(audio).floatBlock(0,audio.frames,plan,it) }
    }

    private fun amplitude(signal:FloatArray, hz:Int):Double {
        val start = rate / 2
        var x = 0.0
        var y = 0.0
        for (i in start until rate) {
            val phase = 2*PI*hz*i/rate
            x += signal[i]*cos(phase)
            y += signal[i]*sin(phase)
        }
        return hypot(x,y)*2/(rate-start)
    }

    @Test fun sameRenderContainsBothBandsAndBypassLeavesSourceUntouched() {
        val sample=FloatArray(rate) { (.05*sin(2*PI*63*it/rate)+.05*sin(2*PI*2000*it/rate)).toFloat() }
        val both=MasterSettings().toggleQualityPreset(bass).toggleQualityPreset(snare)
        val boosted=render(both,sample)
        for (hz in listOf(63,2000)) {
            val gain=20*log10(amplitude(boosted,hz)/amplitude(sample,hz))
            assertTrue("${hz}Hz: ${gain}dB",gain in 4.8..6.3)
        }
        assertArrayEquals(sample,render(both,sample,quality=false),0f)
        assertArrayEquals(sample,render(both,sample,enabled=false),0f)
        val hot=FloatArray(rate) { (.94*sin(2*PI*63*it/rate)).toFloat() }
        val protected=render(both,hot)
        assertTrue(protected.maxOf { abs(it) } in 0.9f..0.966f)
    }
}
