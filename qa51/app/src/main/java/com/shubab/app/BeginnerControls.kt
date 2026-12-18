package com.shubab.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
internal fun StudioButton(label: String, enabled: Boolean, action: () -> Unit) {
    StudioFilledTonalButton(action, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = enabled, shape=RoundedCornerShape(12.dp),colors=ButtonDefaults.filledTonalButtonColors(containerColor=MaterialTheme.colorScheme.surfaceContainerHighest,contentColor=MaterialTheme.colorScheme.onSurface)) { StudioActionGlyph(label); Spacer(Modifier.width(8.dp)); StudioLabel(label) }
}

@Composable
internal fun StudioSection(title: String, reset: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                DetailGlyph(title)
                Spacer(Modifier.width(8.dp))
                StudioHeading(title,Modifier.weight(1f))
                if (reset != null) ResetIcon(reset,"$title 초기화")
            }
            content()
        }
    }
}

@Composable
internal fun ExpertSection(title: String, reset: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min=50.dp).clickable { open = !open }.padding(8.dp),verticalAlignment=Alignment.CenterVertically) {
                DetailGlyph(title)
                Spacer(Modifier.width(8.dp))
                StudioHeading(title,Modifier.weight(1f))
                Column(horizontalAlignment = Alignment.End) {
                    Text(if (open) "접기" else "펼치기", style = MaterialTheme.typography.labelMedium)
                }
            }
            if (open) {
                if (reset != null) ResetIcon(reset,"$title 초기화")
                content()
            }
        }
    }
}

@Composable
internal fun PlaybackPosition(position: Int, length: Int, rate: Int, enabled: Boolean, seek: (Int) -> Unit,
                              showTime: Boolean = true, compact: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StudioSlider(position.coerceIn(0, length).toFloat() / length.coerceAtLeast(1),
            { seek((it * length).roundToInt()) }, modifier = (if(compact) Modifier.height(44.dp) else Modifier).weight(1f).semantics { contentDescription = "재생 위치" }, enabled = length > 0 && enabled)
        if(showTime) Text("${timestamp(position.toDouble() / rate)} / ${timestamp(length.toDouble() / rate)}")
    }
}

internal fun voiceLabel(engine: VoiceEngine) = when (engine) {
    VoiceEngine.CLASSIC -> "전자 로봇 목소리"
    VoiceEngine.SPECTRAL -> "몽환적인 목소리"
    VoiceEngine.GRANULAR -> "겹겹이 퍼지는 목소리"
    VoiceEngine.FILTER_BANK -> "부드러운 전자 목소리"
    VoiceEngine.EXTERNAL -> "합성 보코더"
    VoiceEngine.VOCODER_11 -> "11번 보코더"
    VoiceEngine.LEGACY -> "기존 목소리 효과"
}

@Composable
internal fun BasicPostControls(post: PostSettings, update: (PostSettings) -> Unit) {
    Level("목소리 뭉개기", if (post.smearOn) post.smear else 0f, reset = {
        update(post.copy(smearOn = false, smear = PostSettings().smear))
    }) { update(post.copy(smearOn = it > 0f, smear = it)) }
    Level("목소리 겹치기", if (post.chorusOn) post.chorus else 0f, reset = {
        update(post.copy(chorusOn = false, chorus = PostSettings().chorus))
    }) { update(post.copy(chorusOn = it > 0f, chorus = it)) }
    Level("부드러운 잔향", if (post.reverbOn) post.reverb else 0f, reset = {
        update(post.copy(reverbOn = false, reverb = PostSettings().reverb))
    }) { update(post.copy(reverbOn = it > 0f, reverb = it)) }
}

@Composable
internal fun PreviewWaveform(audio: AudioData, position: Int, height: androidx.compose.ui.unit.Dp = 44.dp,
                    loopStart: Int? = null, loopEnd: Int? = null, timelineLength: Int = audio.frames, seek: ((Int)->Unit)? = null) {
    val peaks = remember(audio) {
        val samples = audio.samples.firstOrNull()
        FloatArray(64) { bar ->
            var peak = 0f
            if (samples != null && samples.size > 0) {
                for (offset in 0 until 48) {
                    val index = ((bar * 48 + offset).toLong() * samples.size / (64 * 48)).toInt()
                    peak = maxOf(peak, abs(samples[index]))
                }
            }
            peak.coerceIn(0f, 1f)
        }
    }
    val played = androidx.compose.ui.graphics.Color(0xFF398EFF)
    val upcoming = MaterialTheme.colorScheme.outline
    val latestSeek by rememberUpdatedState(seek)
    val waveformModifier=Modifier.fillMaxWidth().height(height).semantics {
        contentDescription = "음원 파형 · 재생 위치"
        if(seek!=null && timelineLength>0) {
            progressBarRangeInfo=ProgressBarRangeInfo(position.toFloat().coerceIn(0f,timelineLength.toFloat()),0f..timelineLength.toFloat())
            setProgress { frame -> latestSeek?.invoke(frame.roundToInt().coerceIn(0,timelineLength)); true }
        }
    }
    Canvas(if(seek==null) waveformModifier else waveformModifier.pointerInput(timelineLength) {
        detectTapGestures { point -> latestSeek?.invoke((point.x/size.width.coerceAtLeast(1)*timelineLength).roundToInt().coerceIn(0,timelineLength)) }
    }.pointerInput(timelineLength) {
        detectHorizontalDragGestures { change, _ ->
            change.consume()
            latestSeek?.invoke((change.position.x / size.width.coerceAtLeast(1) * timelineLength).roundToInt().coerceIn(0,timelineLength))
        }
    }) {
        val gap = size.width / peaks.size
        val cursor = position.toFloat() / timelineLength.coerceAtLeast(1) * peaks.size
        if (loopStart != null && loopEnd != null && timelineLength > 0) {
            val left=size.width*loopStart/timelineLength
            val width=size.width*(loopEnd-loopStart)/timelineLength
            drawRect(played.copy(alpha=.17f),Offset(left,0f),androidx.compose.ui.geometry.Size(width,size.height))
        }
        peaks.forEachIndexed { index, amplitude ->
            val x = (index + .5f) * gap
            val half = size.height * (.025f + amplitude * .45f)
            drawLine(if (index < cursor) played else upcoming,
                Offset(x, center.y - half), Offset(x, center.y + half), strokeWidth = gap * .55f)
        }
    }
}

internal fun activeEffectSummary(fx: Fx): String = buildList {
    if (fx.post.smearOn && fx.post.smear > 0f) add("번짐")
    if (fx.post.chorusOn && fx.post.chorus > 0f) add("겹침")
    if (fx.post.reverbOn && fx.post.reverb > 0f) add("울림")
    if (fx.master.mud > 0f) add("먹먹함 줄이기")
    if (fx.master.clarity > 0f) add("높은 소리 선명도")
    if (fx.master.compression > 0f) add("음량 균일화")
    if (fx.master.width != .5f) add("스테레오 폭")
    if (fx.master.limiter) add("최대 음량 제한")
    if (fx.master.output != .5f) add("출력 음량")
    if (fx.master.eq != TrackSettings()) add("전체 음색 필터")
    if (fx.vocalFilter != TrackSettings()) add("목소리 필터")
    if (fx.backingFilter != TrackSettings()) add("반주 필터")
    if (fx.vocal != 1f || fx.backing != .7f || fx.stems != StemSwitches()) add("개별 음량·믹스")
    if (fx.midiPitch != null && !fx.bypass &&
        fx.conversion.engine in listOf(VoiceEngine.CLASSIC,VoiceEngine.EXTERNAL,VoiceEngine.VOCODER_11)) add("MIDI 음정")
    if (fx.rhythm.bass.strength>0f) add("베이스 추가")
    if (fx.rhythm.beat.strength>0f) add("비트 추가")
}.joinToString(" · ")
