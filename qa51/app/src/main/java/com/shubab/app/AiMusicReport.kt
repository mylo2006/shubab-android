package com.shubab.app

import java.util.Locale

/** Cached song-analysis data, never an unrelated MIDI file or a prior song. */
internal data class AiMusicSnapshot(val source:AudioData,val music:MusicResult)
internal data class AiMusicStatus(val music:MusicResult?,val failed:Boolean)

internal fun isMusicReportRequest(raw:String):Boolean {
    val q=raw.trim().lowercase(Locale.ROOT).filterNot(Char::isWhitespace)
        .trimEnd('!','?','.', '。','？')
    return q in setOf("음원분석","음원분석해줘","곡분석","곡분석해줘","노래분석","음악분석",
        "곡정보","음원정보","bpm","bpm알려줘","박자","박자알려줘","음정","음정알려줘",
        "조성","장르","장르알려줘","무슨장르야")
}

internal fun cleanGenre(raw:String?):String? = raw?.replace(Regex("[\\p{Cc}\\p{Cf}]+")," ")
    ?.trim()?.take(64)?.trim()?.takeUnless{
        it.isBlank() || it.equals("unknown",ignoreCase=true) ||
            it.equals("unspecified",ignoreCase=true) || it.equals("none",ignoreCase=true) ||
            it == "미정" || it == "기타" || it.all(Char::isDigit)
    }

private fun decimal(value:Double):String = String.format(Locale.US,"%.1f",value)

internal fun aiMusicReport(status:AiMusicStatus, genreTag:String?, level:AiLevel?, sourceLabel:String):String = buildString {
    val m=status.music
    appendLine("$sourceLabel · 곡 분석")
    if(m==null) {
        appendLine(if(status.failed) "박자·음정 분석을 끝내지 못했어." else "박자·음정은 아직 분석 중이야.")
    } else {
        val clock=m.rhythmPulse
        val meter=clock?.beatsPerBar ?: m.pulse?.beatsPerBar?.takeUnless{m.rhythmClockAnalyzed}
        val beats=clock?.beats ?: m.pulse?.beats?.takeUnless{m.rhythmClockAnalyzed}
        val downbeat=clock?.downbeatIndex ?: m.pulse?.downbeatIndex?.takeUnless{m.rhythmClockAnalyzed}
        val first=downbeat?.let{beats?.getOrNull(it)}?.takeIf{it.isFinite() && it>=0}
        val tempo=when {
            clock!=null -> "${clock.bpm} BPM"+if(clock.varying) " (대표값·박 간격 변화)" else " (추정)"
            m.rhythmClockAnalyzed -> "미확정"+(m.bpm?.let{" · 참고 수치 $it BPM, 박 위치 미확정"}.orEmpty())
            m.bpm!=null -> "${m.bpm} BPM (참고 추정)"
            else -> "미확정"
        }
        appendLine("속도: $tempo")
        appendLine("박자: "+(meter?.let{"${it}박 계열 (추정)"} ?: "미확정"))
        first?.let { appendLine("첫 마디 추정: ${decimal(it)}초") }
        appendLine("조성: "+(m.key?.let{"$it (추정)"} ?: "미확정"))
        val notes=m.notes.filter{it.midi in 0..127}
        if(notes.isEmpty()) appendLine("멜로디 음정: 감지 안 됨")
        else {
            val preview=notes.take(6).joinToString(" · "){noteName(it.midi)}
            appendLine("멜로디: $preview${if(notes.size>6) " …" else ""} (추정 ${notes.size}음)")
            appendLine("음역: ${noteName(notes.minOf{it.midi})} ~ ${noteName(notes.maxOf{it.midi})}")
        }
        val chords=m.chords.asSequence().map{it.name}.filter{it.isNotBlank() && it!="N.C."}
            .fold(mutableListOf<String>()){xs,c->xs.apply{if(size<5 && lastOrNull()!=c)add(c)}}
        if(chords.isNotEmpty()) appendLine("코드 앞부분: ${chords.joinToString(" → ")} (추정)")
    }
    val genre=cleanGenre(genreTag)
    appendLine(if(genre!=null) "장르: $genre (파일에 적힌 정보)" else "장르: 표시할 파일 태그 없음")
    appendLine()
    if(level==null) append("음량: 측정할 수 없음")
    else {
        val lufs=level.lufs?.takeIf{it.isFinite()}?.let{"${decimal(it)} LUFS"} ?: "측정 불가"
        val peak=level.peak.takeIf{it.isFinite()}?.let{"${decimal(it)} dBTP"} ?: "측정 불가"
        append("평균 체감 음량: $lufs\n가장 큰 순간(추정): $peak")
    }
}

internal fun isAiHelpRequest(raw:String):Boolean {
    val q=raw.trim().filterNot(Char::isWhitespace).trimEnd('!','?','.', '。','？')
    return isNaturalCapabilityRequest(raw) || q in setOf("도움말","명령어","명령어예시","할수있는것","할수있는거","뭐할수있어",
        "어떤거할수있어","가능한거","가능한것","가능한기능","기능목록",
        "가능한거나열","가능한것나열","가능한거나열해줘","가능한것나열해줘","가능한기능나열해줘","할수있는거알려줘",
        "할수있는것알려줘","가능한거알려줘","가능한명령어알려줘","명령어알려줘")
}

internal data class AiHelpAction(val label:String,val command:String=label)
internal data class AiHelpGroup(val title:String,val actions:List<AiHelpAction>)

/** Show only buttons that are available for the current input and pending edit. */
internal fun aiHelpGroups(hasSong:Boolean, wholeMix:Boolean, canBoost:Boolean, canApply:Boolean, canUndo:Boolean, canLevel:Boolean=true, canVocode:Boolean=false):List<AiHelpGroup> {
    if(!hasSong) return listOf(AiHelpGroup("시작하기",listOf(AiHelpAction("완성곡 열기"))))
    return buildList {
        add(AiHelpGroup("곡 확인",listOf(AiHelpAction("음원 분석"),AiHelpAction("원곡 듣기"),AiHelpAction("보정음 듣기"))))
        add(AiHelpGroup("소리 다듬기",buildList {
            if(wholeMix)add(AiHelpAction("전체 최적화"))
            if(canLevel)add(AiHelpAction("음량만 맞춰줘"))
            add(AiHelpAction("보컬이 먹먹해"))
            add(AiHelpAction("소리가 쨍해"))
            add(AiHelpAction("리버브 10% 올려"))
            if(canVocode)add(AiHelpAction("보코더 미리듣기"))
            add(AiHelpAction("EQ 조정 방법"))
            if(canBoost){
                add(AiHelpAction("베이스 2dB 올려"))
                add(AiHelpAction("드럼 2dB 올려"))
            }
        }))
        if(canApply||canUndo)add(AiHelpGroup("적용·되돌리기",buildList {
            if(canApply)add(AiHelpAction("보정 적용","적용"))
            if(canUndo)add(AiHelpAction("방금 효과 취소해"))
        }))
        add(AiHelpGroup("다른 파일",listOf(AiHelpAction("완성곡 열기"))))
    }
}
