package com.shubab.app

/** Conservative local context resolver: only explicit follow-ups are expanded. */
internal object AiConversation {
    private val follow = Regex("^(조금\\s*더|좀\\s*더|더|조금\\s*줄여|좀\\s*줄여|반대로)[.! ]*$")
    private val direction = Regex("(올려|높여|늘려|줄여|낮춰)$")
    fun resolve(input:String, previous:String?):String {
        val t=input.trim()
        when(t.trimEnd('.','!')){
            "베이스가 너무 약해","베이스가 약해","저음이 약해" -> return "베이스 2dB 올려"
            "보컬이 반주에 묻혀","보컬이 반주에 묻히는 것 같아","목소리가 답답해","보컬이 답답해" -> return "보컬 선명하게"
            "리버브가 보컬을 잡아먹어","너무 울려" -> return "리버브 10% 줄여"
            "아까보다 부드럽게","좀 부드럽게" -> return "치찰음 줄여"
        }
        if(!follow.matches(t)) return t
        require(previous!=null){"먼저 조절할 효과를 알려 줘."}
        val p=previous.trim()
        if(p=="보컬 선명하게" && t.contains("더")) return p
        val m=direction.find(p) ?: error("어떤 효과를 더 조절할지 알려 줘.")
        val subject=p.substring(0,m.range.first).trim().replace(Regex("\\s*\\d+(?:\\.\\d+)?\\s*(?:dB|%)\\s*$",RegexOption.IGNORE_CASE),"").trim()
        require(subject in listOf("베이스","드럼","리버브","딜레이","치찰음","디에서","스테레오 폭","압축","출력")){"조절할 효과를 구체적으로 알려 줘."}
        val verb=when {
            t.contains("줄여")->"줄여"
            t.startsWith("반대로")->if(m.value in listOf("줄여","낮춰")) "올려" else "줄여"
            else->m.value
        }
        return "$subject $verb"
    }
    fun explain(command:String):String=when{
        "마스터링" in command -> "피크가 넘치지 않도록 여유를 두고 전체 음량을 맞춰."
        "베이스" in command || "드럼" in command -> "새 음표를 추가하지 않고 원곡의 해당 파트를 강조해. 분리 상태에 따라 효과가 달라져."
        "리버브" in command -> "잔향이 길면 다음 음절이 묻힐 수 있어. 짧은 구간을 비교해 봐."
        "선명" in command -> "전체 믹스의 4.2 kHz 부근을 살려. 악기 고음도 함께 바뀌어."
        "치찰음" in command -> "날카로운 발음이 튈 때 고음을 눌러. 다른 고음도 영향을 받을 수 있어."
        else -> "요청한 방향으로 기존 조절값을 바꿔. 원곡과 비교한 뒤 필요하면 되돌려."
    }
    fun isUndo(input:String)=input.trim().trimEnd('.','!') in listOf("취소","방금 효과 취소해","방금 취소해","실행 취소","되돌려")
}
