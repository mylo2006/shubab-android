package com.shubab.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlin.math.floor

internal data class VocalTimedUi(
    val enabled:Boolean, val amount:Float, val sectionOnly:Boolean, val startSeconds:Double?, val endSeconds:Double?,
) {
    fun validSection()=startSeconds!=null && endSeconds!=null && startSeconds.isFinite() &&
        endSeconds.isFinite() && startSeconds>=0.0 && endSeconds>startSeconds
}

internal enum class VocalTimedFx(val title: GuideLine,val strength: GuideLine,val hint: GuideLine,val accent:Color) {
    MUFFLE(
        GuideLine("보컬 먹먹함","Vocal Muffle"),GuideLine("먹먹함 세기","Muffle strength"),
        GuideLine("고음을 부드럽게 줄여 목소리를 뒤로 보내요. 잡음은 더하지 않아요.",
            "Softens the highs and sets the vocal back without adding noise."),Color(0xFF77D9C8),
    ),
    DOUBLE(
        GuideLine("보컬 더블트래킹","Vocal Double Tracking"),GuideLine("겹치는 세기","Double strength"),
        GuideLine("같은 멜로디를 부르는 두 번째 목소리처럼 겹쳐요. 화음이나 반복 에코가 아니에요.",
            "Adds a slightly offset voice on the same melody, not a harmony or repeating echo."),Color(0xFFC1A5F5),
    ),
}

@Composable
internal fun VocalTimedShortcuts(open:(VocalTimedFx)->Unit) {
    val language=LocalStudioLanguage.current
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        for(effect in VocalTimedFx.entries) StudioFilledTonalButton({ open(effect) },
            modifier=Modifier.weight(1f).height(60.dp),
            colors=ButtonDefaults.filledTonalButtonColors(containerColor=Color(0xFF254557),contentColor=effect.accent)) {
            PresetGlyph(null,effect.title.ko,0,24.dp)
            DualName(effect.title.ko,effect.title.en,Modifier.weight(1f).padding(start=5.dp),
                lines=2,englishLines=2)
        }
    }
}

@Composable
internal fun VocalTimedEffectPanel(
    effect:VocalTimedFx,value: VocalTimedUi, vocalAvailable: Boolean, routeEnabled: Boolean, hasWet: Boolean,
    currentSeconds: ()->Double, duration: Double, loopSeconds: Pair<Double,Double>?,
    openVocal: (()->Unit)?, update: (VocalTimedUi)->Unit,
) {
    val lang=LocalStudioLanguage.current
    fun label(ko:String,en:String)=lang.primary(ko,en)
    val accent=effect.accent
    val body=MaterialTheme.colorScheme
    fun stamp(seconds:Double?):String {
        seconds ?: return label("미지정","Not set")
        val t=floor(seconds.coerceAtLeast(0.0)*10).toLong()
        return "${timestamp(t/10.0)}.${t%10}"
    }
    fun playhead():Double = currentSeconds().takeIf(Double::isFinite)?.coerceIn(0.0,duration) ?: 0.0
    val validSection=value.validSection()
    androidx.compose.runtime.CompositionLocalProvider(LocalControlAccent provides accent) {
    Surface(shape=StudioControlShape,border=BorderStroke(1.dp,accent.copy(alpha=.62f)),
        color=body.surfaceContainerHigh,modifier=Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                PresetGlyph(null,effect.title.ko,0)
                Column(Modifier.weight(1f)) {
                    Text(label(effect.title.ko,effect.title.en),style=MaterialTheme.typography.titleMedium)
                    lang.secondary(effect.title.en)?.let { Text(it,style=MaterialTheme.typography.labelSmall) }
                }
                StudioSwitch(value.enabled && vocalAvailable,{ update(value.copy(enabled=it)) },enabled=vocalAvailable)
            }
            Text(label(effect.hint.ko,effect.hint.en),
                style=MaterialTheme.typography.bodySmall)
            if (!vocalAvailable) {
                Text(label("분리한 보컬을 먼저 열어 주세요. 반주나 완성곡 전체에는 걸리지 않아요.",
                    "Open an isolated vocal first. This leaves backing tracks and full songs untouched."),
                    style=MaterialTheme.typography.bodySmall)
                if(openVocal!=null) StudioButton("보컬만 불러오기",true,openVocal)
            } else {
                RangeControl(label(effect.strength.ko,effect.strength.en),value.amount*100f,0f..100f,"%",
                    reset={ update(value.copy(amount=.45f)) }) { update(value.copy(amount=it/100f)) }
                StudioScopePicker(value.sectionOnly, label("전체 곡","Whole song"),
                    label("일부 구간","Selected section")) { update(value.copy(sectionOnly=it)) }
                if(value.sectionOnly) {
                    Text(label("위 재생바를 움직여 시작과 끝을 찍어 주세요.",
                        "Move the playhead to set the start and end."),style=MaterialTheme.typography.bodySmall)
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        StudioTimePoint(label("시작 지정","Set start"),stamp(value.startSeconds),
                            Modifier.weight(1f),duration>0.0) { update(value.copy(startSeconds=playhead())) }
                        StudioTimePoint(label("끝 지정","Set end"),stamp(value.endSeconds),
                            Modifier.weight(1f),duration>0.0) { update(value.copy(endSeconds=playhead())) }
                    }
                    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        val loop=loopSeconds?.let { (a,b) -> a.coerceIn(0.0,duration) to b.coerceIn(0.0,duration) }
                        if(loop!=null && loop.second>loop.first) TextButton({
                            update(value.copy(startSeconds=loop.first,endSeconds=loop.second))
                        }) { Text(label("반복 구간 가져오기","Use loop points")) }
                        if(value.startSeconds!=null || value.endSeconds!=null) TextButton({
                            update(value.copy(startSeconds=null,endSeconds=null))
                        }) { Text(label("구간 초기화","Clear section")) }
                    }
                }
                val state=when {
                    !value.enabled -> label("효과 꺼짐","Effect off")
                    value.sectionOnly && !validSection -> label("시작과 끝을 지정해야 적용돼요. 끝은 시작보다 뒤여야 해요.",
                        "Set both points to hear the effect. End must be after start.")
                    !routeEnabled || !hasWet || value.amount<=0f -> label("효과 미적용","Effect inactive")
                    value.sectionOnly -> label("${stamp(value.startSeconds)}–${stamp(value.endSeconds)}에만 적용",
                        "Only applies at ${stamp(value.startSeconds)}–${stamp(value.endSeconds)}")
                    else -> label("전체 곡의 보컬에 적용","Applied to the vocal throughout")
                }
                Text(state,style=MaterialTheme.typography.labelMedium,color=accent)
            }
        }
    }
}
}
