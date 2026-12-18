package com.shubab.app

import java.io.ByteArrayOutputStream
import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class BackingOnlyTest {
    @Test fun backingAloneHasCorrectLengthAndStereoInPreviewAndExport() {
        val frames=6000
        val rate=24000
        val silent=AudioData(arrayOf(FloatArray(0)),rate)
        val left=FloatArray(frames){ (.14*sin(2*PI*220*it/rate)).toFloat() }
        val right=FloatArray(frames){ (.09*sin(2*PI*440*it/rate)).toFloat() }
        val backing=AudioData(arrayOf(left,right),rate)
        val dsp=LiveDsp(silent,backing)
        assertEquals(frames,mixFrames(silent,backing))
        assertEquals(2,dsp.channels)
        val settings=Fx(backing=1f,bypass=true)
        val block=FloatArray(1024)
        dsp.floatBlock(512,512,settings,block)
        assertTrue(block.any { abs(it)>.05f })
        assertTrue((0 until 512).any { abs(block[2*it]-block[2*it+1])>.05f })
        for(stem in listOf(false,true)) {
            val bytes=ByteArrayOutputStream()
            encodeMix(bytes,silent,backing,settings,ExportSpec(backingOnly=stem)) {}
            val wav=bytes.toByteArray()
            assertEquals(frames*4+44,wav.size)
            assertTrue(wav.drop(44).any { it.toInt()!=0 })
        }
    }
    @Test fun pickerLabelsAndAllVocoderPresetsHaveBothNames() {
        val names=listOf("완성곡 불러오기","보컬만 불러오기","반주만 불러오기").map { it to studioEnglish(null,it) } +
            VoiceScene.entries.map { it.title to studioEnglish(it,it.title) }
        for((ko,en) in names) {
            assertFalse(en.isNullOrBlank())
            assertEquals(ko,StudioLanguage.BOTH.primary(ko,en))
            assertEquals(en,StudioLanguage.BOTH.secondary(en))
            assertNull(StudioLanguage.KO.secondary(en))
            assertEquals(en,StudioLanguage.EN.primary(ko,en))
        }
    }
}
