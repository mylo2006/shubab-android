package com.shubab.app

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class MelodicRobotTest {
    private val rate = 24000

    private fun render(src: AudioData, fx: Fx): FloatArray {
        val runner=LiveDsp(src)
        val y=FloatArray(src.frames)
        val block=FloatArray(512)
        for (i in y.indices step 512) {
            val n=min(512,y.size-i)
            runner.floatBlock(i,n,fx,block)
            block.copyInto(y,i,0,n)
        }
        assertTrue(y.all { it.isFinite() })
        return y
    }

    @Test fun robotMelodySurvivesMaxStrengthAndOctaveTransitions() {
        val notes=doubleArrayOf(130.81,261.63,196.0,392.0,146.83,523.25)
        val segment=rate/2
        var phase=0.0
        val src=AudioData(arrayOf(FloatArray(notes.size*segment) { frame ->
            phase += 2*PI*notes[frame/segment]/rate
            val offset=frame%segment
            val edge=min(1.0,min(offset,segment-offset)/180.0)
            (edge*(.11*sin(phase)+.15*sin(2*phase)+.06*sin(3*phase))).toFloat()
        }),rate)
        val tracker=PitchTracker(rate)
        val melodic=VoiceScene.MELODIC_ROBOT.apply(Fx())
        for (strength in listOf(.5f,1f)) {
            val fx=melodic.copy(conversion=melodic.conversion.copy(strength=strength))
            val audio=AudioData(arrayOf(render(src,fx)),rate)
            notes.forEachIndexed { index,note ->
                val actual=tracker.estimate(audio,index*segment+segment*3/4)
                assertNotNull(actual)
                assertEquals(note,actual!!,note*.018)
            }
        }
        val fixed=AudioData(arrayOf(render(src,VoiceScene.ROBOT.apply(Fx()))),rate)
        notes.indices.forEach { index ->
            assertEquals(104.0,tracker.estimate(fixed,index*segment+segment*3/4) ?: 0.0,.7)
        }
    }

}
