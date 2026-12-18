package com.shubab.app

import java.text.Normalizer
import java.util.Locale

internal enum class CoachAsk { EQ, DRUM, VOCODER, VOCODER_ACTION, DRUM_OPEN }
private val coachVocoder = Regex("보코[더드]|보커더|vocoder")
private val coachEq = Regex("이퀄|(?<![a-z])eq(?![a-z])")
private val coachAskWords = Regex("어떻|어떡|뭐가|뭐야|무슨|사용법|쓰는법|추천|좋을|좋아|설명|알려|뭘|몇|얼마|방법|세팅|설정")
private val coachNegation = Regex("하지마|건드리?지마|건들지마|지말|말고|말아|적용안|안해|그대로|취소")
private val coachAction = Regex("입혀|합성|미리듣|적용|걸어|변환|바꿔")
private val coachVocal = Regex("보컬|목소리")

internal fun studioCoachAsk(raw:String):CoachAsk? {
    val words=Normalizer.normalize(raw,Normalizer.Form.NFKC).lowercase(Locale.ROOT)
    val q=words.filter(Char::isLetterOrDigit)
    val advice=coachAskWords.containsMatchIn(q)||'?' in words
    if(coachVocoder.containsMatchIn(q)){
        return if(!advice && !coachNegation.containsMatchIn(q) && coachAction.containsMatchIn(q)) CoachAsk.VOCODER_ACTION
            else CoachAsk.VOCODER
    }
    if(coachEq.containsMatchIn(words) && advice)return CoachAsk.EQ
    if("드럼" in q && ("열어" in q || "들어가" in q) && !coachNegation.containsMatchIn(q))return CoachAsk.DRUM_OPEN
    if(Regex("드럼|하이햇|스네어|킥").containsMatchIn(q) && advice)return CoachAsk.DRUM
    return null
}

// A coaching answer never edits DSP state or changes screens. For commands the
// established proposal/apply path remains the only route that can edit a song.
internal fun studioCoachReply(ask:CoachAsk, raw:String, readings:Map<String,ToneRead>, hasVoice:Boolean):String {
    if(coachNegation.containsMatchIn(coachKey(raw)))return "설정은 그대로야. 안내만 필요하면 ‘사용법’이라고 물어봐."
    fun measured(label:String):ToneRead?=readings[label]?.takeIf{it.rms.isFinite() && it.rms> -75 && it.low.isFinite() && it.high.isFinite()}
    val vocalQuestion=coachVocal.containsMatchIn(raw)
    return when(ask){
        CoachAsk.EQ->{
            val label=if(vocalQuestion&&measured("보컬")!=null)"보컬" else
                listOf("완성곡","반주","보컬").firstOrNull{measured(it)!=null}
            val tone=label?.let(::measured)
            val step=when{
                tone==null -> "곡을 열면 음역 균형을 먼저 볼게. 지금은 한 대역씩 1 dB 안팎으로 바꾸고 같은 음량에서 비교해 봐."
                tone.low> -6 -> "이 $label 표본은 저역 비중이 큰 편이야. 저음이 벙벙하다면 125 Hz 부근을 1 dB 정도만 낮춰 비교해 봐."
                tone.high> -14 -> "이 $label 표본은 고역 비중이 큰 편이야. 귀에 쏘는 게 문제라면 4 kHz 근처를 1 dB 정도 낮춰 봐."
                tone.high< -20 -> "이 $label 표본은 고역 비중이 낮아. 먹먹하게 들릴 때만 4 kHz 부근을 1 dB 안팎 올려 원곡과 비교해 봐."
                else -> "이 $label 표본의 저역·고역만으로는 어느 EQ를 바꿔야 할지 단정하기 어려워. 먹먹함, 쏘는 소리, 저음 울림 중 실제로 거슬리는 것부터 확인해 봐."
            }
            step + if(vocalQuestion && label!="보컬" && tone!=null) "\n완성 믹스나 반주만으로는 보컬만 판단할 수 없어. 보컬 스템이 있으면 따로 확인해." else ""
        }
        CoachAsk.DRUM->{
            val drum=measured("드럼")
            val context=when{
                drum==null->"드럼 스템이 없으면 완성곡만으로 킥·스네어·하이햇 각각의 상태를 판단할 수 없어."
                drum.high> -14 -> "드럼 스템 표본은 고역 비중이 높아. 하이햇이 실제로 거슬리는지 먼저 들어봐. 이 분석만으로 하이햇 때문이라고 단정할 수는 없어."
                drum.low> -6 -> "드럼 스템 표본은 저역 비중이 높아. 킥의 저음이 베이스를 덮는지 두 소리를 함께 들어봐."
                else -> "드럼 스템 표본을 확인했어. 이 측정만으로 개별 타격이나 박자가 맞는지는 판단할 수 없어."
            }
            context+"\n원곡 드럼이 작다면 ‘드럼 2dB 올려’로 강화 제안을 받아볼 수 있어. 새 드럼을 얹는 설정과는 달라."
        }
        CoachAsk.DRUM_OPEN->"이 채팅에서 설정창을 직접 열지는 못해. 홈의 ‘비트 높이기’는 원곡 드럼을 강조하는 기능이야. 여기서 ‘드럼 2dB 올려’라고 하면 적용 전에 제안부터 볼 수 있어."
        CoachAsk.VOCODER,CoachAsk.VOCODER_ACTION->{
            val opening=if(ask==CoachAsk.VOCODER_ACTION)"이 채팅에서는 보코더를 바로 합성할 수 없어." else "보코더는 목소리의 강약을 합성음에 입히는 효과야."
            val symptom=coachKey(raw)
            val extra=when{
                Regex("높은음|고음|음이탈|음정.*튀").containsMatchIn(symptom)->" 자동 음정 추적은 실험용이라 높거나 애매한 음에서 튈 수 있어. 같은 구간을 보컬 스템만 넣고, 한 슬롯씩 일반 보코더와 비교해 봐."
                Regex("금속|쇳소리|마지막|음절|잔향").containsMatchIn(symptom)->" 끝 음절만 번지거나 쇳소리가 남으면 슬롯을 하나씩 켜서 원인을 확인하고, ‘잔류 시간’이나 뒤에 건 리버브를 먼저 줄여 봐."
                else->""
            }
            opening+extra+" "+if(hasVoice)"열어 둔 보컬 스템에 멀티 보코더를 켜고, ‘보컬 변환 비율’을 낮게 시작해서 원음과 비교해 봐."
                else "완성곡 전체에 걸기보다 보컬 스템을 먼저 열고 멀티 보코더를 써 봐. 반주에까지 효과가 걸리는 걸 피할 수 있어."
        }
    }
}

private val coachManualTerms=Regex("사용법|사용설명서|쓰는법|하는법|방법|어디|메뉴|설명|알려")
private val coachManualAreas=listOf(
    "start" to Regex("처음|시작"),
    "play" to Regex("재생|원곡비교|원본변환음|구간반복"),
    "voice" to Regex("보코[더드]|보커더"),
    "eq" to Regex("이퀄|eq"),
    "sound" to Regex("타격감|음질개선"),
    "finish" to Regex("완성곡|소리다듬기"),
    "bass" to Regex("베이스추가|808"),
    "beat" to Regex("드럼추가|비트추가|스네어"),
    "mix" to Regex("믹싱|믹서|보컬볼륨|반주볼륨"),
    "fx" to Regex("리버브|울림|후단효과"),
    "sfx" to Regex("효과음넣|특수효과"),
    "library" to Regex("라이브러리|효과음찾"),
    "timeline" to Regex("타임라인|삽입음"),
    "analysis" to Regex("곡분석|음원분석|조성|bpm"),
    "midi" to Regex("미디|midi|음표"),
    "split" to Regex("스템분리|음원분리|보컬분리"),
    "export" to Regex("wav|mp3|내보내|합성본|오디오저장"),
    "files" to Regex("파일|프로젝트|편집작업")
)
private fun coachKey(raw:String)=Normalizer.normalize(raw,Normalizer.Form.NFKC).lowercase(Locale.ROOT).filter(Char::isLetterOrDigit)
internal fun isExplicitStudioManual(raw:String):Boolean = Regex("사용법|사용설명서|쓰는법").containsMatchIn(coachKey(raw))
internal fun studioManualReply(raw:String):String? {
    val q=coachKey(raw)
    if(q in setOf("사용법","사용설명서","전체사용법","전체사용설명서","기능사용법")){
        return "어떤 기능이 궁금해? 예를 들어 ‘리버브 사용법’이라고 물어봐.\n"+
            studioGuide.joinToString(" · "){it.title.ko}
    }
    if(!coachManualTerms.containsMatchIn(q) || coachNegation.containsMatchIn(q))return null
    val topic=studioGuide.firstOrNull { coachKey(it.title.ko) in q }
        ?:coachManualAreas.firstOrNull { it.second.containsMatchIn(q) }?.first?.let { id -> studioGuide.firstOrNull { it.id==id } }
        ?:return null
    return buildString {
        append(topic.title.ko).append(" · ").append(topic.purpose.ko)
        for((i,step) in topic.steps.withIndex())append("\n").append(i+1).append(". ").append(step.ko)
        append("\n").append(topic.tip.ko)
    }
}

/** Use the exact built-in engine, but only offer a reviewable edit for isolated voice. */
internal fun coachVocoderProposal(raw:String, hasMix:Boolean, hasVoice:Boolean, fx:Fx, effects:StudioEffects):AiEdit? {
    if(hasMix||!hasVoice||studioCoachAsk(raw)!=CoachAsk.VOCODER_ACTION)return null
    val q=coachKey(raw)
    if(!Regex("합성|적용|걸어|입혀|변환|바꿔").containsMatchIn(q)||q.any(Char::isDigit))return null
    if(fx.midiPitch!=null)return null
    if(!effects.enabled && (effects.copy(voice=false)!=StudioEffects() || fx.originalBoost.bassOn || fx.originalBoost.drumsOn))return null
    val scene=if(Regex("로봇|클래식|고정").containsMatchIn(q))VoiceScene.CLASSIC else VoiceScene.SOFT_MELODY_VOCODER
    val next=scene.apply(fx.withVoicePrimary(enabled=true)).copy(wet=.25f)
    return AiEdit(next,effects.copy(enabled=true,voice=true),
        "보컬 스템 · ${scene.title} 25% 혼합\n보정 적용을 누르면 1번 보코더만 바뀌어. 원본 파일과 반주는 그대로야. 적용한 뒤 원곡과 비교해 봐.")
}
