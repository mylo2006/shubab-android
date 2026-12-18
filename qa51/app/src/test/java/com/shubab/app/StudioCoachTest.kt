package com.shubab.app

import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.runBlocking
import kotlin.math.PI
import kotlin.math.sin
import java.io.File
import shubab.ai.CommandModel

class StudioCoachTest {
    @Test fun classifiesRealQuestionsWithoutStealingActions(){
        assertEquals(CoachAsk.EQ,studioCoachAsk("이 곡 ＥＱ를 어떻게 조정하는 거 좋아?"))
        assertEquals(CoachAsk.DRUM,studioCoachAsk("드럼세팅 어떻게 해"))
        assertEquals(CoachAsk.DRUM_OPEN,studioCoachAsk("드럼 설정 열어줘"))
        assertEquals(CoachAsk.VOCODER_ACTION,studioCoachAsk("이곡을 보커더로 합성해줘"))
        assertEquals(CoachAsk.VOCODER,studioCoachAsk("보코더 쓰는법 알려줘"))
        assertEquals(CoachAsk.VOCODER,studioCoachAsk("보코더 합성 하지 마"))
        for(input in listOf("드럼 2dB 올려","전체 최적화","보컬이 먹먹해","저음 좀 내려"))
            assertNull(input,studioCoachAsk(input))
    }

    @Test fun eqAdviceDependsOnMeasuredSignalAndRejectsSilentSamples(){
        val darkU=studioCoachReply(CoachAsk.EQ,"EQ?",mapOf("완성곡" to ToneRead(-20.0,-10.0,-26.0,10.0)),false)
        val brightU=studioCoachReply(CoachAsk.EQ,"EQ?",mapOf("완성곡" to ToneRead(-20.0,-12.0,-8.0,10.0)),false)
        assertTrue(darkU.contains("올려"))
        assertTrue(brightU.contains("낮춰"))
        assertNotEquals(darkU,brightU)
        val silent=studioCoachReply(CoachAsk.EQ,"EQ?",mapOf("완성곡" to ToneRead(-120.0,-100.0,-100.0,0.0)),false)
        assertTrue(silent.contains("곡을 열면"))
    }

    @Test fun choosesVocalStemAndDoesNotClaimIsolationFromMix(){
        val mix=ToneRead(-16.0,-8.0,-8.0,10.0)
        val vox=ToneRead(-22.0,-9.0,-26.0,10.0)
        assertTrue(studioCoachReply(CoachAsk.EQ,"보컬 EQ?",mapOf("완성곡" to mix,"보컬" to vox),true).contains("보컬 표본"))
        assertTrue(studioCoachReply(CoachAsk.EQ,"보컬 EQ?",mapOf("완성곡" to mix),false).contains("보컬만 판단할 수 없어"))
    }

    @Test fun onlyClaimWhatCurrentFeatureAndTrackCanDo(){
        val drums=studioCoachReply(CoachAsk.DRUM,"드럼?",emptyMap(),false)
        assertTrue(drums.contains("각각의 상태를 판단할 수 없어"))
        assertTrue(drums.contains("드럼 2dB 올려"))
        val answer=studioCoachReply(CoachAsk.VOCODER_ACTION,"이곡 보커더로",emptyMap(),true)
        assertTrue(answer.contains("바로 합성할 수 없어"))
        assertTrue(answer.contains("열어 둔 보컬 스템"))
        assertTrue(studioCoachReply(CoachAsk.VOCODER,"보코더 하지 마",emptyMap(),true).contains("설정은 그대로"))
        assertTrue(isExplicitStudioManual("보코더 쓰는 법 알려줘"))
        val model=CommandModel(File("src/main/assets/model.bin").inputStream())
        val before=Fx()
        val proposal=proposeAi(model,"드럼 2dB 올려",before,StudioEffects(),null,true)
        assertEquals(2f,proposal.fx.originalBoost.drumsDb,0.001f)
        assertFalse(before.originalBoost.drumsOn)
    }
    @Test fun measuredSignalsLeadToDifferentAdvice()=runBlocking {
        fun audio(hz:Double)=AudioData(arrayOf(FloatArray(24000){(.15*sin(2*PI*hz*it/24000)).toFloat()}),24000)
        val bass=studioCoachReply(CoachAsk.EQ,"EQ?",mapOf("완성곡" to readTone(audio(85.0))),false)
        val bright=studioCoachReply(CoachAsk.EQ,"EQ?",mapOf("완성곡" to readTone(audio(6500.0))),false)
        assertTrue(bass,bass.contains("125 Hz"))
        assertTrue(bright,bright.contains("4 kHz"))
    }

    @Test fun currentHandbookIsQueryableByTopic(){
        assertEquals(18,studioGuide.size)
        assertTrue(isAiHelpRequest("가능한거 전부나열"))
        assertFalse(isAiHelpRequest("가능한거 전부 적용해"))
        for(topic in studioGuide){
            val reply=studioManualReply(topic.title.ko+" 사용법")
            assertNotNull(topic.id,reply)
            assertTrue(topic.id,reply!!.startsWith(topic.title.ko))
            assertTrue(topic.id,reply.contains(topic.steps.first().ko))
        }
        assertTrue(studioManualReply("리버브 사용법")!!.contains("후단 효과"))
        assertNull(studioManualReply("리버브 10% 올려"))
    }
    @Test fun vocoderProposalOnlyChangesVoiceAfterExistingApplyGate(){
        val request="이곡을 보커더로 합성해줘"
        val fx=Fx(post=PostSettings(reverbOn=true,reverb=.34f),master=MasterSettings(output=.4f))
        assertNull(coachVocoderProposal(request,true,true,fx,StudioEffects()))
        assertNull(coachVocoderProposal(request,false,false,fx,StudioEffects()))
        assertNull(coachVocoderProposal("보코더 미리듣기",false,true,fx,StudioEffects()))
        assertNull(coachVocoderProposal("보코더 합성 하지 마",false,true,fx,StudioEffects()))
        assertNull(coachVocoderProposal(request,false,true,fx,StudioEffects(post=true)))
        val edit=coachVocoderProposal(request,false,true,fx,StudioEffects())!!
        assertEquals(VoiceEngine.CLASSIC,edit.fx.conversion.engine)
        assertEquals(VoiceScene.SOFT_MELODY_VOCODER.name,edit.fx.scene)
        assertEquals(.25f,edit.fx.wet,.001f)
        assertFalse(edit.switches.applyTo(edit.fx).bypass)
        assertEquals(fx.post,edit.fx.post)
        assertEquals(fx.master,edit.fx.master)
        assertEquals(fx.backingFilter,edit.fx.backingFilter)
        assertEquals(fx.extraVoiceSlots(),edit.fx.extraVoiceSlots())
        assertFalse(StudioEffects().voice)
    }
}
