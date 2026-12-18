package com.shubab.app

import java.text.Normalizer
import java.util.Locale

internal fun aiCompact(raw: String): String = Normalizer.normalize(raw, Normalizer.Form.NFKC)
    .lowercase(Locale.ROOT).filter(Char::isLetterOrDigit)

internal enum class AiNaturalAction { VOCODER_PREVIEW, VOCODER_INFO, EQ_ADVICE, NO_CHANGE }

private val vocoderWord = Regex("보코[더드]|보커더|보코딩|vocoder")
private val eqWord = Regex("이퀄라이[저져]|이퀄|(?<![a-z])eq(?![a-z])")
private val askWords = Regex("뭐야|무엇|뭔지|무슨효과|설명|뜻|원리|어떻게|어떡|사용법|쓰는법|하는법|몇|얼마|좋아|좋을|추천|어떤")
private val negativeWords = Regex("지말|지마|지않|별로|말아|말고|하지|취소|끄지|끄[고면]|꺼[줘라]|빼줘|빼고|하면안|필요없|않[게아고]")
private val previewWords = Regex("미리듣|합성|변환|적용|바꿔|입혀|걸어|걸고|만들|들려|들어|해줘|해봐|써줘|붙여|넣어|해줄|해주|가능|수있")

internal fun aiNaturalAction(raw: String): AiNaturalAction? {
    val q = aiCompact(raw)
    if (vocoderWord.containsMatchIn(q)) {
        if (negativeWords.containsMatchIn(q)) return AiNaturalAction.NO_CHANGE
        if (askWords.containsMatchIn(q)) return AiNaturalAction.VOCODER_INFO
        return if (previewWords.containsMatchIn(q)) AiNaturalAction.VOCODER_PREVIEW
            else AiNaturalAction.VOCODER_INFO
    }
    if (!eqWord.containsMatchIn(Normalizer.normalize(raw, Normalizer.Form.NFKC).lowercase(Locale.ROOT))) return null
    if (negativeWords.containsMatchIn(q)) return AiNaturalAction.NO_CHANGE
    return if(askWords.containsMatchIn(q) || Regex("조정방법|조절방법|설정방법").containsMatchIn(q))
        AiNaturalAction.EQ_ADVICE else null
}

internal fun isNaturalCapabilityRequest(raw: String): Boolean {
    val q=aiCompact(raw)
    if (negativeWords.containsMatchIn(q)) return false
    val prefix=Regex("^(?:지금|슈밥(?:아|이)?|여기(?:서)?|니가|네가|너가|너는|이앱에서|그럼)*(?:사용)?(?:가능한(?:거|것|기능|명령어|작업)(?:들(?:을|은|도)?|을|는|도)?|할수있는(?:거|것|기능|일|작업)(?:들(?:을|은|도)?|을|는|도)?|기능(?:목록)?|명령어(?:목록|예시)?)")
    val hit=prefix.find(q) ?: return false
    val rest=q.substring(hit.range.last+1)
    return Regex("^(?:전부|모두|다|싹|쭉|한번|한번에|몽땅)*(?:나열|보여|알려|정리|말해|뭐[야가있]*|뭔[가지]*|리스트)?(?:해|해줘|줘|줘봐|좀|줘요|주세요|해줄래|줄래|줄수있어|있어|있니)?$").matches(rest)
}

internal enum class VocoderInput { MIX, STEM, NONE }
internal fun vocoderInput(hasMix: Boolean, hasVoice: Boolean): VocoderInput = when {
    hasMix -> VocoderInput.MIX
    hasVoice -> VocoderInput.STEM
    else -> VocoderInput.NONE
}

internal const val VOCODER_PREVIEW_SECONDS=12
internal fun vocoderExcerptStart(source:AudioData,startSeconds:Double):Double {
    val length=minOf(source.frames.toLong(),source.sampleRate.toLong()*VOCODER_PREVIEW_SECONDS).toInt()
    return (startSeconds.coerceAtLeast(0.0)*source.sampleRate).toInt()
        .coerceAtMost(source.frames-length).toDouble()/source.sampleRate
}

internal fun vocoderExcerpt(source:AudioData, startSeconds:Double):AudioData {
    val start=kotlin.math.round(startSeconds.coerceAtLeast(0.0)*source.sampleRate).toInt().coerceAtMost(source.frames)
    val length=minOf((source.frames-start).toLong(),source.sampleRate.toLong()*VOCODER_PREVIEW_SECONDS).toInt()
    return AudioData(Array(source.channels) { c -> FloatArray(length) { i -> source.samples[c][i+start] } },source.sampleRate)
}

internal fun vocoderPreviewSettings() = Presets.classic(Fx(vocal=.75f,backing=.75f))
