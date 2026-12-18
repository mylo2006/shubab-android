package com.shubab.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.*

@Composable
internal fun SongControls(tempo: SongTempo, detected: Int?, duration: Double, update: (SongTempo)->Unit) {
    val source = tempo.originalBpm ?: detected
    val target = source?.let { it*tempo.factor }
    var dialog by remember { mutableStateOf(false) }
    StudioSection("완성곡 속도", reset={ update(SongTempo()) }) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Text("%.2f배".format(Locale.ROOT,tempo.factor),style=MaterialTheme.typography.titleLarge,modifier=Modifier.weight(1f))
            Text("${timestamp(duration)} → ${timestamp(duration/tempo.factor)}",style=MaterialTheme.typography.bodyMedium)
        }
        StudioSlider(tempo.factor.toFloat(),{update(tempo.copy(factor=(it*100).roundToInt()/100.0))},
            modifier=Modifier.fillMaxWidth(),valueRange=.5f..2f,steps=149)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            for (x in listOf(.5,.75,1.0,1.25,1.5,2.0)) {
                TextButton({update(tempo.copy(factor=x))}, Modifier.weight(1f),contentPadding=PaddingValues(0.dp)) {
                    Text(if (x==1.0) "원속" else "${x}×")
                }
            }
        }
        EffectToggle16("음정 유지",tempo.keepPitch) {update(tempo.copy(keepPitch=it))}
        Row(verticalAlignment=Alignment.CenterVertically) {
            val label=if (target==null) "원곡 BPM 직접 지정" else
                (if (tempo.originalBpm==null) "추정 " else "") + "$source → %.1f BPM".format(Locale.ROOT,target)
            Text(label,Modifier.weight(1f))
            TextButton({dialog=true}) { Text("BPM 입력") }
        }
    }
    if (dialog) {
        var from by remember { mutableStateOf(source?.toString().orEmpty()) }
        var to by remember { mutableStateOf(target?.roundToInt()?.toString().orEmpty()) }
        val original=from.toIntOrNull()?.takeIf { it in 20..400 }
        val desired=to.toIntOrNull()
        val factor=if (original!=null && desired!=null) desired.toDouble()/original else null
        val valid=factor!=null && factor in .5..2.0
        StudioDialog(onDismissRequest={dialog=false}, title={Text("완성곡 BPM")},text={
            Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(from,{from=it.filter(Char::isDigit).take(3)},label={Text("원곡 BPM")},singleLine=true,
                    keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
                OutlinedTextField(to,{to=it.filter(Char::isDigit).take(3)},label={Text("목표 BPM")},singleLine=true,
                    keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
                Text(if(original==null) "원곡은 20~400 BPM으로 입력하세요."
                     else "목표 범위 ${(original+1)/2}~${original*2} BPM")
            }
        },confirmButton={TextButton({
            if(valid) {update(tempo.copy(originalBpm=original,factor=requireNotNull(factor)));dialog=false}
        },enabled=valid){Text("적용")}},dismissButton={TextButton({dialog=false}){Text("취소")}})
    }
}
data class SongTempo(val factor: Double = 1.0, val keepPitch: Boolean = true, val originalBpm: Int? = null) {
    init { require(factor in .5..2.0) }
    fun outputFrames(input: Int): Int {
        if (input == 0) return 0
        val length = (input/factor).roundToLong().coerceAtLeast(1)
        require(length <= Int.MAX_VALUE) { "변환할 곡이 너무 깁니다" }
        return length.toInt()
    }
}
