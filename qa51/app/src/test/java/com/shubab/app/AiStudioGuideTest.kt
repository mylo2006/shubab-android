package com.shubab.app

import org.junit.Assert.*
import org.junit.Test

class AiStudioGuideTest {
    private val mix=AiGuideState(true,true,false,false,false,StudioEffects())
    @Test fun currentManualTopics() {
        val queries=listOf("처음 사용법","재생바 어디","보컬 변환 방법","EQ 설명","음질 개선 사용법",
            "완성곡 사용법","베이스 추가 방법","드럼 세팅","믹서 어디","리버브 설정","특수효과 사용법",
            "라이브러리 어디","타임라인 설정","곡 분석 방법","MIDI 사용법","음원 분리 어떻게",
            "내보내기 방법","프로젝트 사용법")
        assertEquals(studioGuide.map{it.id}.toSet(),aiGuideIds())
        assertEquals(studioGuide.map{it.id},queries.map{aiGuideReply(it,mix)?.topic})
    }
    @Test fun scenarios() {
        assertTrue(aiGuideReply("효과가 안 들려",mix.copy(original=true))!!.text.contains("지금 원곡 듣기"))
        assertTrue(aiGuideReply("효과가 안 들려",mix.copy(fx=StudioEffects(enabled=false)))!!.text.contains("지금 전체 FX가 꺼져"))
        assertTrue(aiGuideReply("EQ 설정",mix.copy(song=false))!!.text.contains("아직 곡이 없어"))
        assertEquals("beat",aiGuideReply("드럼이 점점 밀려",mix)?.topic)
        assertEquals("analysis",aiGuideReply("BPM이 절반으로 나와",mix)?.topic)
        assertEquals("split",aiGuideReply("반주에 보컬이 작게 남아",mix)?.topic)
        assertEquals("midi",aiGuideReply("미디가 재생이 안 되네",mix)?.topic)
        assertTrue(aiGuideReply("드럼 설정 열어줘",mix)!!.open)
        assertFalse(aiGuideReply("드럼 세팅",mix)!!.open)
        assertNull(aiGuideReply("드럼 메뉴 열지 마",mix))
        assertNull(aiGuideReply("아무 말이나",mix))
        assertTrue(aiGuideIndex("전체 사용설명서"))
    }
}
