package com.shubab.app

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class SourceMatchSelectionTest {
    private val hint=SourceMatch(96,.180,"G major",4,
        SourceBassMatch(8,.4,.54f,.47f,.82f,7.8f),
        SourceDrumMatch(12,8,25,.48f,.58f,7.1f),.10f)

    @Test fun automaticScreenMatchesDoNotArmAnyEffectAndManualEditsPersist() {
        val initial=Fx(bypass=true,sourceManual=emptySet())
        val bass=SourceMatchSelection.fit(initial,WorkTab.BASS,hint,true)
        assertEquals(FollowMode.SOURCE,bass.rhythm.bass.mode)
        assertEquals(96,bass.rhythm.bpm)
        assertEquals(.18,bass.rhythm.startSeconds,1e-8)
        assertEquals(.82f,bass.rhythm.bass.sustain,0f)
        assertEquals(initial.rhythm.beat,bass.rhythm.beat)

        val manual=SourceMatchSelection.record(bass,bass.copy(rhythm=bass.rhythm.copy(
            bpm=102,bass=bass.rhythm.bass.copy(brightness=.91f))))
        assertEquals(setOf("BASS","TEMPO"),manual.sourceManual)
        val saved=Presets.decode(Presets.encode(manual))
        assertEquals(manual.sourceManual,saved.sourceManual)
        assertEquals(saved,SourceMatchSelection.fit(saved,WorkTab.BASS,hint,true))
        val beat=SourceMatchSelection.fit(saved,WorkTab.BEAT,hint,true)
        assertEquals(102,beat.rhythm.bpm)
        assertEquals(FollowMode.SOURCE,beat.rhythm.beat.mode)
        assertEquals(.91f,beat.rhythm.bass.brightness,0f)

        val post=SourceMatchSelection.fit(beat,WorkTab.FX,hint,true)
        val home=SourceMatchSelection.fit(post,null,hint,true)
        assertEquals(.10f,home.post.reverb,0f)
        assertFalse(home.post.reverbOn)
        assertFalse(home.post.chopOn)
        assertFalse(home.post.crushOn)
        assertFalse(home.originalBoost.bassOn)
        assertFalse(home.originalBoost.drumsOn)
        val safe=StudioEffects(enabled=true).applyTo(home)
        assertEquals(0f,safe.rhythm.bass.strength,0f)
        assertEquals(0f,safe.rhythm.beat.strength,0f)
        assertEquals(home,SourceMatchSelection.fit(home,WorkTab.VOICE,hint,true))
        assertEquals(home,SourceMatchSelection.fit(home,WorkTab.BASS,hint,false))
    }

    @Test fun aDifferentSongCannotReuseAnOldAutomaticLane() {
        val base=Fx(sourceManual=emptySet())
        var full=base
        for(tab in listOf(null,WorkTab.BASS,WorkTab.BEAT,WorkTab.FX)) {
            full=SourceMatchSelection.fit(full,tab,hint,true)
        }
        assertEquals(7.1f,full.originalBoost.db(false),0f)
        val newSong=SourceMatchSelection.newInput(full,full,base)
        assertEquals(base.rhythm,newSong.rhythm)
        assertEquals(base.originalBoost,newSong.originalBoost)
        assertEquals(base.post.reverb,newSong.post.reverb,0f)

        val onlyBass=hint.copy(bpm=118,firstBeat=.03,drums=null,
            bass=hint.bass!!.copy(boostDb=8.2f))
        val changed=SourceMatchSelection.fit(newSong,null,onlyBass,true)
        assertEquals(8.2f,changed.originalBoost.db(true),0f)
        assertEquals(base.originalBoost.db(false),changed.originalBoost.db(false),0f)
        val lines=sourceMatchGauges(null,changed,StudioEffects(),onlyBass,StemBoostState.IDLE,StemBoostState.IDLE,
            reference=false,externalGuide=false,manualTempo=false)
        assertTrue(lines.all { it.shown == "적용 0 dB · 꺼짐" && it.progress == 0f })
        val armed=changed.copy(originalBoost=changed.originalBoost.change(true,enabled=true))
        val active=sourceMatchGauges(null,armed,StudioEffects(enabled=true),onlyBass,StemBoostState.ESTIMATED,StemBoostState.IDLE,
            reference=false,externalGuide=false,manualTempo=false)
        assertEquals("적용 +8.2 dB",active.first().shown)
        assertEquals("적용 0 dB · 꺼짐",active.last().shown)
        val preview=sourceMatchGauges(null,armed,StudioEffects(enabled=true),onlyBass,StemBoostState.ESTIMATED,StemBoostState.IDLE,
            reference=true,externalGuide=false,manualTempo=false)
        assertEquals("적용 0 dB · 원본 듣기",preview.first().shown)
    }

    @Test fun soloVocalHasNoBoostRowsAndManualLanesRemainIndependent() {
        val base=Fx(sourceManual=emptySet())
        val old=SourceMatchSelection.fit(base,null,hint,true)
        val edited=SourceMatchSelection.record(old,old.copy(originalBoost=old.originalBoost.change(true,amount=3.5f),
            rhythm=old.rhythm.copy(bpm=141,startSeconds=.47)))
        val next=SourceMatchSelection.newInput(edited,base,base)
        val matched=SourceMatchSelection.fit(next,null,hint,true)
        assertEquals(3.5f,matched.originalBoost.db(true),0f)
        assertEquals(7.1f,matched.originalBoost.db(false),0f)
        assertEquals(141,matched.rhythm.bpm)
        assertEquals(.47,matched.rhythm.startSeconds,1e-8)
        assertFalse(matched.originalBoost.bassOn)
        assertTrue(sourceMatchGauges(null,matched,StudioEffects(),hint,StemBoostState.IDLE,StemBoostState.IDLE,
            reference=false,externalGuide=false,manualTempo=true,canOriginalRhythm=false).isEmpty())
        val pending=sourceMatchGauges(null,next,StudioEffects(),null,StemBoostState.IDLE,StemBoostState.IDLE,
            reference=false,externalGuide=false,manualTempo=true,analyzing=true)
        assertTrue(pending.all { it.shown == "적용 0 dB · 꺼짐" && it.progress == 0f })
        val solo=FollowAnalysis.timingOnly(MusicResult(emptyList(),emptyList(),null,null))
        assertFalse(solo.available(FollowMode.SOURCE,true))
        assertFalse(solo.available(FollowMode.SOURCE,false))
    }

    @Test fun newSourceRecommendationsNeverActivateEffectsUntilExplicitlyEnabled() {
        val clean=Fx(bypass=true,backing=1f,sourceManual=emptySet())
        for(tab in listOf(null,WorkTab.BASS,WorkTab.BEAT,WorkTab.FX)) {
            assertEquals(clean,SourceMatchSelection.fitEnabled(clean,StudioEffects(),tab,hint,true))
            assertEquals(clean,SourceMatchSelection.fitEnabled(clean,StudioEffects(enabled=true),tab,hint,true))
        }
        val armed=clean.copy(originalBoost=clean.originalBoost.change(false,enabled=true))
        val prepared=SourceMatchSelection.fitEnabled(armed,StudioEffects(enabled=true),null,hint,true)
        assertEquals(7.1f,prepared.originalBoost.db(false),0f)
        assertEquals(clean.originalBoost.db(true),prepared.originalBoost.db(true),0f)
        assertFalse(prepared.originalBoost.bassOn)
        val rhythm=SourceMatchSelection.fitEnabled(clean,StudioEffects(enabled=true,beat=true),WorkTab.BEAT,hint,true).rhythm
        assertEquals(96,rhythm.bpm)
        assertEquals(.18,rhythm.startSeconds,1e-8)
        assertEquals(FollowMode.SOURCE,rhythm.beat.mode)
        assertEquals(clean.rhythm.bass,rhythm.bass)
        val chopOnly=clean.copy(post=clean.post.copy(chopOn=true))
        assertEquals(chopOnly,SourceMatchSelection.fitEnabled(chopOnly,StudioEffects(enabled=true,post=true),WorkTab.FX,hint,true))
    }

    @Test fun intactSongRejectsTheNewVocalOnlyPresetInAnySlot() {
        val input=AudioData(arrayOf(FloatArray(12000) { (.22*sin(2*PI*220*it/12000)).toFloat() }),12000)
        val plain=Fx(bypass=true,wholeMixInput=true)
        val primary=VoiceScene.MELODY_VEIL.apply(plain)
        val extra=plain.copy(bypass=false,voicePrimaryEnabled=false,voiceSlots=listOf(VoiceScene.MELODY_VEIL.toVoiceSlot().copy(enabled=true)))
        fun listen(fx:Fx):FloatArray {
            val timeline=FloatArray(input.frames)
            val block=FloatArray(512)
            val renderer=LiveDsp(input)
            for(start in 0 until input.frames step 512) {
                val n=min(512,input.frames-start)
                renderer.floatBlock(start,n,fx,block)
                block.copyInto(timeline,start,0,n)
            }
            return timeline
        }
        assertArrayEquals(listen(plain),listen(primary),1e-7f)
        assertArrayEquals(listen(plain),listen(extra),1e-7f)
        val isolated=listen(primary.copy(wholeMixInput=false))
        val original=listen(plain)
        assertTrue(isolated.indices.any { abs(isolated[it]-original[it])>.04f })
    }
}
