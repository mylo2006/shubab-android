package com.shubab.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** [shown] is the value in this control's own units; [progress] is display-only, on a 0…1 scale. */
internal data class MatchGauge(val name: GuideLine, val shown: String, val progress: Float? = null)

@Composable
internal fun SourceMatchCard(
    hasSong: Boolean,
    analyzing: Boolean,
    soloInput: Boolean,
    bpm: Int?,
    key: String?,
    rows: List<MatchGauge>,
    managed: Boolean,
    automatic: Boolean,
    enabled: Boolean?,
    ready: Boolean,
    onAutomatic: (Boolean) -> Unit,
) {
    val lang = LocalStudioLanguage.current
    fun l(ko: String, en: String) = lang.primary(ko,en)
    val c = MaterialTheme.colorScheme
    val mode = when {
        !managed -> l("원곡 정보", "Source info")
        automatic -> l("자동 맞춤", "Auto match")
        else -> l("수동 유지", "Manual")
    }
    val status = when {
        !hasSong -> l("완성곡이나 반주를 열면 값을 보여줘요.", "Open a song or backing track to see a match.")
        soloInput -> l("보컬만 열림 · 원곡 베이스·드럼 자동 맞춤 없음", "Vocal only · no original bass or drums to match")
        managed && !automatic && enabled == false ->
            l("수동 값 유지 · 효과 꺼짐", "Manual settings kept · effect off")
        managed && !automatic -> l("직접 바꾼 값을 그대로 유지해요.", "Your manual settings are kept.")
        analyzing -> l("새 음원 분석 중 · 자동값 계산 대기", "Analyzing the current audio · automatic values pending")
        !managed -> l("원곡의 정보만 표시해요. 설정은 바꾸지 않아요.", "Source info only. Settings are unchanged.")
        !ready -> l("이 음원에서 자동 맞춤 근거가 부족해요.", "Not enough evidence in this audio to match automatically.")
        enabled == false -> l("새 음원 분석값만 표시 · 효과 적용 0", "Current audio analysis only · no effect applied")
        enabled == true -> l("원곡 기준 값 적용 중", "Source-matched settings in use")
        else -> l("원곡 기준 값이 설정됐어요.", "Source-matched settings ready")
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = c.surfaceContainerHigh,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp,c.outline.copy(alpha=.55f)),
    ) {
        Column(
            Modifier.padding(horizontal=12.dp,vertical=9.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f).semantics { heading() }) {
                    Text(mode, style=MaterialTheme.typography.titleSmall)
                    if (lang == StudioLanguage.BOTH) {
                        val en = if (!managed) "Source info" else if (automatic) "Auto match" else "Manual"
                        Text(en,style=MaterialTheme.typography.labelSmall,color=c.onSurfaceVariant)
                    }
                }
                if (managed) {
                    // These controls choose a value source, not whether a sound effect is audible.
                    StudioOutlinedButton(
                        onClick = { onAutomatic(!automatic) },
                        modifier = Modifier.heightIn(min=48.dp),
                    ) {
                        Text(
                            if (automatic) l("수동 유지", "Keep manual") else l("자동 맞춤", "Auto match"),
                            textAlign=TextAlign.Center,
                        )
                    }
                }
            }
            val measures = listOfNotNull(
                bpm?.takeIf { it > 0 }?.let { "$it BPM" },
                key?.takeIf { it.isNotBlank() }?.let { l("조성 $it", "Key $it") },
            )
            if (hasSong && measures.isNotEmpty()) {
                Text(measures.joinToString(" · "),style=MaterialTheme.typography.labelLarge,color=c.primary)
            }
            Text(
                status,
                Modifier.semantics { liveRegion=LiveRegionMode.Polite },
                style=MaterialTheme.typography.bodySmall,
                color=if (ready && enabled!=false && automatic && hasSong) c.primary else c.onSurfaceVariant,
            )
            if (hasSong && rows.isNotEmpty()) {
                for (gauge in rows) {
                    Column(
                        Modifier.fillMaxWidth().semantics(mergeDescendants=true) {},
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(l(gauge.name.ko,gauge.name.en),Modifier.weight(1f),
                                style=MaterialTheme.typography.bodySmall)
                            Text(gauge.shown,style=MaterialTheme.typography.labelLarge,color=c.primary)
                        }
                        val amount = gauge.progress?.takeIf { it.isFinite() }?.coerceIn(0f,1f)
                        if (amount!=null) {
                            val fill = if (enabled==false) c.onSurfaceVariant else c.primary
                            val track = c.onSurfaceVariant.copy(alpha=.22f)
                            // TalkBack reads the merged row's named value, not a second rounded percentage.
                            Canvas(Modifier.fillMaxWidth().height(5.dp)) {
                                val bar = 3.dp.toPx()
                                val margin = bar/2
                                val end = (size.width-margin).coerceAtLeast(margin)
                                val y = size.height/2
                                drawLine(track,Offset(margin,y),Offset(end,y),bar,StrokeCap.Round)
                                if (amount>0f) drawLine(fill,Offset(margin,y),Offset(margin+(end-margin)*amount,y),bar,StrokeCap.Round)
                            }
                        }
                    }
                }
            }
        }
    }
}
