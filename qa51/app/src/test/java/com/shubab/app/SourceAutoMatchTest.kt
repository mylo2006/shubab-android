package com.shubab.app

import org.junit.Assert.*
import org.junit.Test

class SourceAutoMatchTest {
    private val time = listOf(.18,.68,1.18,1.68,2.18,2.68,3.18)
    private val music = MusicResult(emptyList(),listOf(ChordSpan("Am",0.0),ChordSpan("C",2.0)),
        120,"Am",PulseEstimate(time,.84,4,0))
    private fun events(darker:Boolean=false,wet:Float=.10f): FollowMap {
        val color=StrikeColor(wet,if(darker) -.50f else .65f,.2f)
        fun shots(c:Int,phase:Double) = List(c) { Strike(it*.5+phase,.58f+it*.02f,color=color) }
        val bass=List(4) { Strike(.18+it*.55,.45f+it*.1f,36+it,
            if(darker) .38 else .16,color=color) }
        return FollowMap(arrayOf(bass,shots(3,.18),shots(3,.42),shots(8,.33)),
            time.toDoubleArray(),emptyList(),emptyList())
    }

    @Test fun measuredGuidesSetOnlyRelatedGauges() {
        val match=requireNotNull(SourceAutoMatch.infer(music,events()))
        assertEquals(120,match.bpm)
        assertEquals(.18,requireNotNull(match.firstBeat),1e-8)
        assertEquals("Am",match.key)
        assertEquals(4,match.meter)
        assertEquals(4,match.bass!!.notes)
        assertEquals(3,match.drums!!.kicks)
        assertEquals(3,match.drums.snares)
        assertEquals(8,match.drums.hats)
        val before=Fx(bypass=true,
            rhythm=RhythmSettings(bpm=95,bass=BassSettings(kind=BassKind.ELECTRIC,gainDb=15f,depth=.8f,
                bus=InstrumentFx(boostOn=true),strength=.43f),
                beat=BeatSettings(pattern=BeatPattern.JAZZ,strength=.68f), startSeconds=.13),
            originalBoost=OriginalBoostSettings(bassOn=false,bassDb=8f,drumsOn=true,drumsDb=7f))
        val bass=SourceAutoMatch.apply(before,WorkTab.BASS,match)
        assertEquals(FollowMode.SOURCE,bass.rhythm.bass.mode)
        assertEquals(match.bass.brightness,bass.rhythm.bass.brightness,0f)
        assertEquals(.8f,bass.rhythm.bass.depth,0f)
        assertEquals(15f,bass.rhythm.bass.gainDb,0f)
        assertEquals(before.rhythm.bass.strength,bass.rhythm.bass.strength,0f)
        assertEquals(before.rhythm.bass.bus,bass.rhythm.bass.bus)
        assertEquals(before.rhythm.beat,bass.rhythm.beat)
        assertEquals(120,bass.rhythm.bpm)
        assertEquals(.18,bass.rhythm.startSeconds,1e-8)
        val beats=SourceAutoMatch.apply(before,WorkTab.BEAT,match,allowTempo=false)
        assertEquals(FollowMode.SOURCE,beats.rhythm.beat.mode)
        assertEquals(BeatPattern.JAZZ,beats.rhythm.beat.pattern)
        assertEquals(before.rhythm.bpm,beats.rhythm.bpm)
        assertEquals(before.rhythm.startSeconds,beats.rhythm.startSeconds,0.0)
        assertEquals(before.rhythm.bass,beats.rhythm.bass)
        val home=SourceAutoMatch.apply(before,null,match)
        assertFalse(home.originalBoost.bassOn)
        assertTrue(home.originalBoost.drumsOn)
        assertEquals(match.bass.boostDb,home.originalBoost.bassDb,0f)
        assertEquals(match.drums.boostDb,home.originalBoost.drumsDb,0f)
        assertEquals(before.rhythm,home.rhythm)
    }

    @Test fun alternativeMusicalSourceSetsDifferentValuesWithoutArmingReverb() {
        val bright=requireNotNull(SourceAutoMatch.infer(music,events(wet=.04f)))
        val dark=requireNotNull(SourceAutoMatch.infer(music,events(darker=true,wet=.16f)))
        assertTrue(bright.bass!!.brightness > dark.bass!!.brightness)
        assertTrue(bright.drums!!.clarity > dark.drums!!.clarity)
        assertTrue(dark.bass.sustain > bright.bass.sustain)
        assertTrue(bright.space!! > dark.space!!)
        val fx=Fx(post=PostSettings(reverbOn=false,delayOn=true,delay=.45f,target=FxTarget.BACKING,wet=.66f))
        val changed=SourceAutoMatch.apply(fx,WorkTab.FX,dark)
        assertEquals(fx.post.copy(reverb=dark.space),changed.post)
        assertFalse(changed.post.reverbOn)
        assertEquals(fx,SourceAutoMatch.apply(fx,WorkTab.VOICE,dark))
        assertEquals(fx,SourceAutoMatch.apply(fx,WorkTab.EQ,dark))
    }

    @Test fun lowConfidenceDoesNotInventEffectsAndReliableGridIsFallbackOnly() {
        val weak=MusicResult(emptyList(),emptyList(),120,null,PulseEstimate(time,.12,4,0))
        assertNull(SourceAutoMatch.infer(weak,null))
        val mislabeled=weak.copy(bpm=90,pulse=weak.pulse!!.copy(confidence=.92))
        assertNull(SourceAutoMatch.infer(mislabeled,null))
        val match=requireNotNull(SourceAutoMatch.infer(music,null))
        val base=Fx(rhythm=RhythmSettings(93))
        assertFalse(SourceAutoMatch.canApply(WorkTab.FX,match))
        assertFalse(SourceAutoMatch.canApply(null,match))
        assertEquals(base,SourceAutoMatch.apply(base,WorkTab.FX,match))
        val bass=SourceAutoMatch.apply(base,WorkTab.BASS,match)
        assertEquals(FollowMode.GRID,bass.rhythm.bass.mode)
        assertEquals(FollowMode.FREE,bass.rhythm.beat.mode)
        assertEquals(120,bass.rhythm.bpm)
    }
}
