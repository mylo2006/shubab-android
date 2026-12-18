package com.shubab.app

import org.junit.Assert.*
import org.junit.Test

class AiMusicReportTest {
    @Test fun reportUsesSourceClockAndMusicalFindings() {
        val notes=listOf(MelodyNote(60,0.0,.3),MelodyNote(67,.4,.8))
        val clock=RhythmPulse(listOf(.2,.644,1.089,1.533),135,.82,4,0,false)
        val result=MusicResult(notes,listOf(ChordSpan("F♯m",0.0),ChordSpan("B7",1.0)),68,"F♯ minor",rhythmPulse=clock,rhythmClockAnalyzed=true)
        val report=aiMusicReport(AiMusicStatus(result,false),"UK Garage",AiLevel(-27.7,-12.0),"완성곡")
        for (expected in listOf("135 BPM","4박","0.2초","F♯ minor","C4 · G4","C4 ~ G4","F♯m → B7",
            "UK Garage (파일에 적힌 정보)","-27.7 LUFS","-12.0 dBTP")) assertTrue(expected,report.contains(expected))
        assertFalse(report.contains("68 BPM"))
    }
    @Test fun roughTempoIsNeverLabelledAsAConfirmedBeatMap() {
        val rough=PulseEstimate(listOf(.1,.6),.6,4,0)
        val result=MusicResult(emptyList(),emptyList(),136,null,pulse=rough,rhythmClockAnalyzed=true)
        val report=aiMusicReport(AiMusicStatus(result,false),null,null,"완성곡")
        assertTrue(report.contains("참고 수치 136 BPM, 박 위치 미확정"))
        assertTrue(report.contains("박자: 미확정"))
        assertFalse(report.contains("첫 마디"))
        assertTrue(report.contains("표시할 파일 태그 없음"))
    }
    @Test fun blockedAndSilentInputsHaveNoInventedFields() {
        val pending=aiMusicReport(AiMusicStatus(null,false),null,null,"완성곡")
        assertTrue(pending.contains("아직 분석 중"))
        val failed=aiMusicReport(AiMusicStatus(null,true),"unknown",AiLevel(null,Double.NaN),"보컬")
        assertTrue(failed.contains("끝내지 못했어"))
        assertFalse(failed.contains("NaN")||failed.contains("unknown"))
        assertEquals("UK Garage",cleanGenre("  UK\nGarage "))
        assertNull(cleanGenre("17"))
    }
    @Test fun recognizesNaturalHelpAndKeepsItReadOnly() {
        for (q in listOf("가능한거 나열해줘","할 수 있는 거 알려줘?", "뭐 할 수 있어?","도움말")) assertTrue(q,isAiHelpRequest(q))
        assertTrue(isMusicReportRequest("BPM 알려줘?"))
        assertFalse(isMusicReportRequest("음량 3dB 올려"))
        assertFalse(isAiHelpRequest("리버브 올려"))
        val empty=aiHelpGroups(false,false,false,false,false).flatMap{it.actions}
        assertEquals(listOf("완성곡 열기","사용설명서"),empty.map{it.label})
        val backing=aiHelpGroups(true,false,false,false,false).flatMap{it.actions}.map{it.command}
        assertTrue(backing.containsAll(listOf("음원 분석","원곡 듣기","보정음 듣기","음량만 맞춰줘")))
        assertFalse(backing.any{it in listOf("전체 최적화","드럼 2dB 올려","적용","방금 효과 취소해")})
        val mix=aiHelpGroups(true,true,true,true,true).flatMap{it.actions}.map{it.command}
        assertTrue(mix.containsAll(listOf("전체 최적화","드럼 2dB 올려","적용","방금 효과 취소해")))
        assertTrue(isAiHelpRequest("가능한거 나열"))
    }
}
