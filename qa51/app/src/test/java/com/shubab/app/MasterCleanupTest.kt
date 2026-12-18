package com.shubab.app

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.sin
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MasterCleanupTest {
    private val rate = 48_000
    private val frames = rate
    private val bassHz = 160
    private val harshHz = 3_200
    private val essHz = 7_000

    private fun tone(hz: Int, level: Double): FloatArray =
        FloatArray(frames) { i -> (level * sin(2 * PI * hz * i / rate)).toFloat() }

    private fun render(p: MasterSettings, input: FloatArray): FloatArray {
        val bus = MasterBus(rate, 1).also { it.configure(p) }
        val frame = FloatArray(1)
        return FloatArray(input.size) { i ->
            frame[0] = input[i]
            bus.sample(frame,p)
            frame[0]
        }
    }

    private fun at(signal: FloatArray, hz: Int): Double {
        var real = 0.0
        var imag = 0.0
        for (i in rate / 2 until frames) {
            val phase = 2 * PI * hz * i / rate
            real += signal[i] * cos(phase)
            imag -= signal[i] * sin(phase)
        }
        return hypot(real,imag)
    }

    private fun gainDb(input: FloatArray, output: FloatArray, hz: Int): Double =
        20 * log10(at(output,hz) / at(input,hz))

    @Test fun deEsserAndHarshnessReductionReactToTheirOwnHotBand() {
        val esses = tone(essHz,.68)
        val harsh = tone(harshHz,.68)
        val deEss = MasterSettings(deEss=1f)
        val deHarsh = MasterSettings(deHarsh=1f)
        val esseCut = gainDb(esses,render(deEss,esses),essHz)
        val harshCut = gainDb(harsh,render(deHarsh,harsh),harshHz)
        assertTrue("de-esser changed its own band by $esseCut dB",esseCut < -1.5)
        assertTrue("harshness reduction changed its own band by $harshCut dB",harshCut < -1.5)
        val esseOther = gainDb(harsh,render(deEss,harsh),harshHz)
        val harshOther = gainDb(esses,render(deHarsh,esses),essHz)
        assertTrue("de-esser own vs other band: $esseCut / $esseOther dB",esseOther > esseCut + 1.0)
        assertTrue("harshness own vs other band: $harshCut / $harshOther dB",harshOther > harshCut + 1.0)
    }

    @Test fun quietTonesAndLowEndAreNotMateriallyReducedAndAmountScales() {
        val both = MasterSettings(deEss=1f,deHarsh=1f)
        for (hz in listOf(harshHz,essHz)) {
            val quiet = tone(hz,.01)
            val change = gainDb(quiet,render(both,quiet),hz)
            assertTrue("$hz Hz quiet tone changed by $change dB",abs(change) < .3)
        }
        val bass = tone(bassHz,.6)
        val lowChange = gainDb(bass,render(both,bass),bassHz)
        assertTrue("bass changed by $lowChange dB",abs(lowChange) < .5)
        val esses = tone(essHz,.68)
        val half = gainDb(esses,render(MasterSettings(deEss=.5f),esses),essHz)
        val full = gainDb(esses,render(MasterSettings(deEss=1f),esses),essHz)
        assertTrue("half=$half dB, full=$full dB",half < -.45 && full < half-.45)
    }

    @Test fun bothCleanupControlsCanReduceTheirBandsInOneRender() {
        val low = tone(bassHz,.12)
        val esses = tone(essHz,.38)
        val harsh = tone(harshHz,.38)
        val input = FloatArray(frames) { i -> low[i] + esses[i] + harsh[i] }
        assertArrayEquals(input,render(MasterSettings(),input),0f)
        val clean = render(MasterSettings(deEss=1f,deHarsh=1f),input)
        for (hz in listOf(harshHz,essHz)) {
            val change = gainDb(input,clean,hz)
            assertTrue("$hz Hz changed by $change dB",change < -1.0)
        }
        val lowChange = gainDb(input,clean,bassHz)
        assertTrue("mixed bass changed by $lowChange dB",abs(lowChange) < .5)
        assertTrue(clean.all(Float::isFinite))
    }

    @Test fun savedCleanupSettingsAndExistingEffectGatesStayIndependent() {
        val settings = Fx(bypass=true,master=MasterSettings(deEss=.34f,deHarsh=.67f))
        val restored = Presets.decode(Presets.encode(settings))
        assertEquals(settings.master,restored.master)
        assertEquals(
            restored.master,
            StudioEffects(enabled=true,quality=true).applyTo(restored).master,
        )
        for (switches in listOf(StudioEffects(enabled=false,quality=true),StudioEffects(enabled=true,quality=false))) {
            assertEquals(MasterSettings(),switches.applyTo(restored).master)
        }
        val legacy = JSONObject(Presets.encode(settings))
        legacy.getJSONObject("master").also {
            it.remove("deEss")
            it.remove("deHarsh")
        }
        val legacyMaster = Presets.decode(legacy.toString()).master
        assertEquals(0f,legacyMaster.deEss,0f)
        assertEquals(0f,legacyMaster.deHarsh,0f)
    }
}
