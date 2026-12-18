package com.shubab.app

import java.io.File
import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class BassOffsetTest {
    @Test fun pluckedBassAfterKick() {
        fun load(name:String)=File("src/main/assets/kit/$name.wav").inputStream().use { WavAudio.read(it) }
        val kick=load("Kick-Hard")
        val rate=kick.sampleRate
        var matched=0
        var extras=0
        for(note in listOf(28,36,40)) {
            val bass=load("pizz$note")
            assertEquals(rate,bass.sampleRate)
            for(delay in listOf(0,60,90,110,150)) {
                val start=rate*(250+delay)/1000
                val pcm=FloatArray(rate) { i ->
                    .65f*kick.samples[0].getOrElse(i-rate/4){0f}+
                        .75f*bass.samples[0].getOrElse(i-start){0f}
                }
                val hits=FollowAnalysis.read(AudioData(arrayOf(pcm),rate),MusicResult(emptyList(),emptyList(),null,null)).tracks[0]
                if(hits.any { it.note==note && abs(it.time-start.toDouble()/rate)<=.050 }) matched++
                extras+=max(0,hits.size-1)
                println("note=$note delay=$delay found="+hits.map { it.note to ((it.time-start.toDouble()/rate)*1000).roundToInt() })
            }
        }
        assertTrue("Matched onsets: $matched of 15",matched>=14)
        assertTrue("Extra attacks: $extras",extras<=4)
    }
}
