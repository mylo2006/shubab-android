package com.shubab.app

import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class WorkRouteTest {
    private val rate=24000
    private val tone=AudioData(Array(2) { ch ->
        FloatArray(rate) { frame -> (.27*sin(2*PI*(72+ch*44)*frame/rate)+.043*cos(frame*.119)).toFloat() }
    },rate)

    private fun render(settings:Fx):FloatArray =
        FloatArray(tone.frames*2).also { LiveDsp(tone).floatBlock(0,tone.frames,settings,it) }

    @Test fun dryStereoIsExactAndSingleMixReductionHasAnExplicitTarget() {
        val dry=Fx(bypass=true)
        val original=FloatArray(tone.frames*2) { tone.samples[it%2][it/2] }
        assertArrayEquals(original,render(dry),0f)
        val cut=dry.copy(reduction=TrackReductionSettings(bass=1f))
        assertArrayEquals(original,render(cut),0f)
        val mixed=render(cut.copy(wholeMixInput=true))
        assertTrue(mixed.indices.sumOf { abs(mixed[it]-original[it]).toDouble() }/mixed.size>.03)
    }

    @Test fun presetRoundTripKeepsFxTargetMixAndIndependentQualityCurve() {
        val settings=Fx(post=PostSettings(target=FxTarget.BACKING,wet=.42f,delayOn=true),
            master=MasterSettings(qualityCurve=TrackSettings(eq=List(10){if(it==2)4f else 0f})))
        val restored=Presets.decode(Presets.encode(settings))
        assertEquals(settings.post,restored.post)
        assertEquals(settings.master,restored.master)
        val effective=StudioEffects(enabled=true,quality=true).applyTo(restored)
        assertEquals(TrackSettings(),effective.master.eq)
        assertEquals(settings.master.qualityCurve,effective.master.qualityCurve)
        assertFalse(effective.post.delayOn)
    }

    @Test fun splitPreservesPitchAndSpeedAcrossBothSides() {
        val clip=TimelineClip(1,"clip",tone,0.0,.8,enabled=true,speed=1.2,semitones=-3.0)
        val (left,right)=clip.splitAt(.35,2)
        for(i in 0 until rate) {
            val time=i.toDouble()/rate
            assertEquals(clip.sample(time,0,2),left.sample(time,0,2)+right.sample(time,0,2),.0001f)
        }
    }
}
