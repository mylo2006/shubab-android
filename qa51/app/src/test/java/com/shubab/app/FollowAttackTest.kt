package com.shubab.app

import java.io.File
import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class FollowAttackTest {
    private val rate = 44100
    private val music = MusicResult(emptyList(),emptyList(),120,null)
    private val onset = .2

    private fun analyse(signal:(Double)->Double):FollowMap {
        val pcm=FloatArray(rate*2){signal(it.toDouble()/rate-onset).toFloat()}
        return FollowAnalysis.read(AudioData(arrayOf(pcm),rate),music)
    }

    @Test fun concurrentRecordedSnareAndHatKeepSeparateAttacks() {
        fun load(name:String)=File("src/main/assets/kit/$name.wav").inputStream().use { WavAudio.read(it) }
        val snare=load("Snare-Med")
        val hat=load("HatClosed-Med")
        fun at(audio:AudioData,t:Double)=audio.samples[0].getOrElse((t*audio.sampleRate).roundToInt()){0f}
        val map=analyse { t -> at(snare,t)+.66*at(hat,t) }
        assertEquals(onset,map.tracks[2].single().time,.015)
        assertEquals(onset,map.tracks[3].single().time,.015)
        assertTrue(map.kicks.isEmpty())
    }

    @Test fun recordedSnareHasAnIndependentBodyUnderACarryingCymbalSound() {
        val snare=File("src/main/assets/kit/Snare-Med.wav").inputStream().use { WavAudio.read(it) }
        fun cymbal(t:Double)=if(t in 0.0.. .45)
            .03*(.65*sin(2*PI*1400*t)+sin(2*PI*6000*t)+.28*sin(2*PI*7401*t)) else 0.0
        val tailOnly=analyse(::cymbal)
        assertTrue(tailOnly.tracks[2].isEmpty())
        val overlap=analyse { t ->
            cymbal(t)+.08*snare.samples[0].getOrElse((t*snare.sampleRate).roundToInt()){0f}
        }
        assertEquals(onset,overlap.tracks[2].single().time,.015)
        assertTrue(overlap.tracks[0].isEmpty())
        assertTrue(overlap.kicks.isEmpty())
    }

    @Test fun weakFundamentalDoesNotCreateOctaveEventsOrRetriggerAHeldBass() {
        val map=analyse { t ->
            if(t !in 0.0.. .75) 0.0 else {
                val fundamental=if(t in .25.. .39) .12 else 1.0
                .30*min(1.0,t/.02)*(fundamental*sin(2*PI*48*t)+.9*sin(2*PI*96*t))
            }
        }
        val strikes=map.tracks[0]
        assertEquals(listOf(31),strikes.map{it.note})
        assertEquals(onset,strikes[0].time,.026)
        assertTrue(strikes[0].duration>.62)
        assertTrue("The changing overtone is not a kick",map.kicks.isEmpty())
    }

    @Test fun genuineLegatoOctaveChangeStillCreatesTheHigherBassNote() {
        val map=analyse { t ->
            if(t !in 0.0.. .80) 0.0 else {
                val cycles = if(t<.4) 48*t else 48*.4+96*(t-.4)
                .25*sin(2*PI*cycles)
            }
        }
        assertEquals(listOf(31,43),map.tracks[0].map{it.note})
        assertEquals(onset+.40,map.tracks[0][1].time,.055)
    }

    @Test fun repeatedSamePitchAfterSilenceStillCreatesANewEvent() {
        val map=analyse { t ->
            when(t) {
                in 0.0.. .25, in .41.. .73 -> .25*sin(2*PI*55*t)
                else -> 0.0
            }
        }
        assertEquals(listOf(33,33),map.tracks[0].map{it.note})
        assertEquals(onset+.41,map.tracks[0][1].time,.04)
    }

    private fun decayingBass(t:Double, decay:Double):Double =
        if(t !in 0.0.. .60) 0.0 else
            (.03+exp(-t/decay))*.35*min(1.0,t/.003)*sin(2*PI*55*t)

    @Test fun decayingBassAttackDoesNotCreateAKickOrKickFollowEvent() {
        val map=analyse { decayingBass(it,.095) }
        assertEquals(listOf(33),map.tracks[0].map{it.note})
        assertEquals(onset,map.tracks[0].single().time,.025)
        assertTrue("Bass should not arm the drums",map.tracks[1].isEmpty())
        assertTrue("Bass should not arm Kick Follow",map.kicks.isEmpty())
    }

    @Test fun recordedKickSurvivesWhenItStartsTogetherWithSustainedBass() {
        val kick=File("src/main/assets/kit/Kick-Hard.wav").inputStream().use { WavAudio.read(it) }
        val map=analyse { t ->
            val i=(t*rate).roundToInt()
            val transient=kick.samples[0].getOrElse(i){0f}
            decayingBass(t,.20)+.65*transient
        }
        assertEquals("Kick must survive the overlap",1,map.tracks[1].size)
        assertEquals(onset,map.kicks.single().time,.025)
        assertTrue("The sustained bass is still detected",map.tracks[0].any{it.note==33 && it.duration>.25})
    }
    @Test fun shortRecordedBassAndKickCanStillBeDetectedAtTheSameOnset() {
        fun load(name:String)=File("src/main/assets/kit/$name.wav").inputStream().use { WavAudio.read(it) }
        val kick=load("Kick-Hard")
        val bass=load("pizz36")
        val map=analyse { t ->
            val i=(t*rate).roundToInt()
            val taper=((.18-t)/.015).coerceIn(0.0,1.0)
            .78*taper*bass.samples[0].getOrElse(i){0f}+.65*kick.samples[0].getOrElse(i){0f}
        }
        assertEquals(1,map.kicks.size)
        assertEquals(onset,map.kicks[0].time,.025)
        assertEquals(listOf(36),map.tracks[0].map{it.note})
        assertEquals(onset,map.tracks[0][0].time,.03)
    }

    @Test fun explicitlyImportedBassStemKeepsQuietShortNotesWithoutInventingDrums() {
        val pcm=FloatArray(rate) { i ->
            val t=i.toDouble()/rate-onset
            if(t !in 0.0.. .105) 0f else {
                val phase=2*PI*65.406*t
                val envelope=min(1.0,t/.005)*min(1.0,(.105-t)/.01)
                (.09*envelope*(sin(phase)+.42*sin(phase*2)+.21*sin(phase*3))).toFloat()
            }
        }
        val audio=AudioData(arrayOf(pcm),rate)
        assertTrue(FollowAnalysis.read(audio,music).tracks[0].isEmpty())
        val imported=FollowAnalysis.readBassReference(audio)
        assertTrue(imported.tracks.drop(1).all { it.isEmpty() })
        val note=imported.tracks[0].single()
        assertEquals(36,note.note)
        assertEquals(onset,note.time,.012)
    }

    @Test fun trueUpperOctaveWithoutOddSubharmonicsIsNotLowered() {
        val map=analyse { t ->
            if(t !in 0.0.. .56) 0.0 else {
                val p=2*PI*103.826*t
                val amp=min(1.0,t/.008)*min(1.0,(.56-t)/.015)
                amp*(.17*sin(p)+.08*sin(2*p)+.035*sin(3*p))
            }
        }
        assertEquals(44,map.tracks[0].single().note)
    }


}
