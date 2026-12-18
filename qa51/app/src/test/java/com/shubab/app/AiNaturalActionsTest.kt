package com.shubab.app

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class AiNaturalActionsTest {
    @Test fun capabilityPhrasingFromGalaxyAndUnseenVariants() {
        for(q in listOf("가능한거 전부","가능한거 전부나열","기능 싹 보여줘","지금 할 수 있는 거 다 알려줄래?",
            "슈밥아 사용 가능한 기능을 한 번에 정리해줘", "가능한 거 전부 나열좀"))
            assertTrue(q,isAiHelpRequest(q))
        for(q in listOf("가능한거 전부 적용해줘","할 수 있는 거 말고 리버브 줘","기능은 알아",
            "리버브 조금 줄여줘","가능한 명령어 보여주지 마"))
            assertFalse(q,isAiHelpRequest(q))
    }

    @Test fun separatesSafeQuestionsDenialsAndActions() {
        for(q in listOf("이곡을 보커더로 합성해줘","이 곡을 보코더로 합성해줘","보코더 걸어줘",
            "보코더 미리듣기","vocoder로 들려줘","보코드로 바꿔줘"))
            assertEquals(q,AiNaturalAction.VOCODER_PREVIEW,aiNaturalAction(q))
        for(q in listOf("보코더 걸지 마","보커더 적용하지마","보코더 말고 EQ 어떻게 해?"))
            assertEquals(q,AiNaturalAction.NO_CHANGE,aiNaturalAction(q))
        assertEquals(AiNaturalAction.VOCODER_INFO,aiNaturalAction("보코더가 뭐야?"))
        assertEquals(AiNaturalAction.VOCODER_INFO,aiNaturalAction("보코더는 어떻게 써?"))
        assertEquals(AiNaturalAction.EQ_ADVICE,aiNaturalAction("Eq를 어떻게 조정하는거 좋아"))
        assertEquals(AiNaturalAction.EQ_ADVICE,aiNaturalAction("ＥＱ 조정 방법"))
        assertNull(aiNaturalAction("EQ 125Hz -2dB"))
        assertNull(aiNaturalAction("볼륨 올려"))
    }

    @Test fun showsWorkOnlyForAppropriateTracks() {
        assertEquals(VocoderInput.MIX,vocoderInput(true,true))
        assertEquals(VocoderInput.STEM,vocoderInput(false,true))
        assertEquals(VocoderInput.NONE,vocoderInput(false,false))
        assertTrue(aiHelpGroups(true,true,false,false,false,canVocode=true).flatMap{it.actions}.any{it.label=="보코더 미리듣기"})
        assertFalse(aiHelpGroups(true,false,false,false,false).flatMap{it.actions}.any{it.label=="보코더 미리듣기"})
    }

    @Test fun copiesExcerptWithoutShiftingShortBackingOrWritingSource() {
        val data=FloatArray(100){it.toFloat()}
        val vocal=AudioData(arrayOf(data),5)
        val bed=AudioData(arrayOf(FloatArray(49){it.toFloat()}),5)
        val start=vocoderExcerptStart(vocal,19.9)
        assertEquals(8.0,start,0.0)
        val part=vocoderExcerpt(vocal,start)
        val backing=vocoderExcerpt(bed,start)
        assertEquals(60,part.frames)
        assertEquals(40f,part.samples[0][0],0f)
        assertEquals(9,backing.frames)
        assertEquals(40f,backing.samples[0][0],0f)
        assertArrayEquals(FloatArray(100){it.toFloat()},data,0f)
    }

    @Test fun previewUsesActualVocoderProcessor() {
        val rate=24000
        val n=12000
        val dry=FloatArray(n){i->(.37*sin(2*PI*160*i/rate)+.12*sin(2*PI*480*i/rate)).toFloat()}
        val audio=AudioData(arrayOf(dry),rate)
        val rendered=FloatArray(n)
        val settings=vocoderPreviewSettings()
        val dsp=LiveDsp(audio)
        for(start in 0 until n step 256){
            val count=min(256,n-start)
            val buf=FloatArray(count)
            dsp.floatBlock(start,count,settings,buf)
            buf.copyInto(rendered,start)
        }
        assertTrue(rendered.all{it.isFinite() && abs(it)<=1f})
        assertTrue(rendered.maxOf{abs(it)}>.002f)
        assertTrue((1000 until n).map{abs(rendered[it]-dry[it]*settings.vocal)}.average()>.02)
    }
}
