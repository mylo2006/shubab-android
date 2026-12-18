package com.shubab.app

import java.io.File
import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class SoftSnareTrialTest {
    private val rate=44100
    private fun follow(snare:List<Strike>)=FollowMap(
        arrayOf(listOf(Strike(.12,.8f,35,.2)),emptyList(),snare,emptyList()),
        doubleArrayOf(.5,1.0,1.5),emptyList(),emptyList()
    )

    @Test fun unclassifiedBackingCannotBootstrapItsOwnSnareTemplates() {
        val baseline=follow(emptyList())
        val audio=AudioData(arrayOf(FloatArray(rate){i ->
            (.23*sin(2*PI*146.8*i/rate)+.10*sin(2*PI*293.6*i/rate)).toFloat()
        }),rate)
        assertSame(baseline,SoftSnareTrial.augment(audio,baseline))
    }

    @Test fun recurringQuietSnareFillsAGapWithoutReplacingEstablishedHits() {
        val clip=File("src/main/assets/kit/Snare-Med.wav").inputStream().use{WavAudio.read(it)}
        val anchors=(1..6).map{Strike(it*.5,.8f)}
        val baseline=follow(anchors)
        val quietTime=1.24
        val pcm=FloatArray(rate*4)
        fun add(time:Double, amplitude:Float) {
            val j=(time*rate).roundToInt()
            for(i in 0 until min((rate*.18).toInt(),pcm.size-j)) {
                val src=(i*clip.sampleRate.toDouble()/rate).roundToInt()
                pcm[j+i]+=amplitude*clip.samples[0].getOrElse(src){0f}
            }
        }
        anchors.forEach{add(it.time,.62f)}
        add(quietTime,.19f)
        val trial=SoftSnareTrial.augment(AudioData(arrayOf(pcm),rate),baseline)
        assertSame(baseline.beats,trial.beats)
        assertSame(baseline.tracks[0],trial.tracks[0])
        assertSame(baseline.tracks[1],trial.tracks[1])
        assertSame(baseline.tracks[3],trial.tracks[3])
        assertTrue(trial.tracks[2].containsAll(anchors))
        assertEquals(quietTime,(trial.tracks[2]-anchors.toSet()).single().time,.025)
    }
}
