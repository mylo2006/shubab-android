package com.shubab.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.*

@Composable
internal fun AnalysisPanel(result: MusicResult) {
    var roll by remember(result) { mutableStateOf(false) }
    var page by remember(result) { mutableIntStateOf(0) }
    Text("BPM: ${(result.rhythmPulse?.bpm ?: result.bpm) ?: "미확정 / Unknown"} · 조성 / Key: ${result.key ?: "미확정 / Unknown"}")
    val source=result.rhythmPulse
    val displayPulse=if(result.rhythmClockAnalyzed) source?.let {
        PulseEstimate(it.beats,it.confidence,it.beatsPerBar,it.downbeatIndex)
    } else result.pulse
    displayPulse?.let { pulse ->
        Text("추정 박자 ${pulse.beatsPerBar?.let { "$it/4" } ?: "미확정"} · 박 위치 ${pulse.beats.size}개")
        if(source==null) Text("박 주변에서 어택을 찾은 비율 ${(pulse.confidence*100).roundToInt()}%", style=MaterialTheme.typography.labelSmall)
    }
    if (result.notes.isEmpty()) Text("감지된 멜로디 없음 / No melody detected")
    else {
        val pageTime = 8.0
        val maxPage = ((result.notes.last().end - 0.001) / pageTime).toInt().coerceAtLeast(0)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StudioFilterChip(!roll, { roll = false }, { Text("악보 / Score") })
            StudioFilterChip(roll, { roll = true }, { Text("피아노롤 / Piano roll") })
        }
        val start = page * pageTime
        val end = start + pageTime
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TextButton({ page-- }, enabled = page > 0) { Text("이전 / Prev") }
            TextButton({ page++ }, enabled = page < maxPage) { Text("다음 / Next") }
            Text("${timestamp(start)}–${timestamp(end)}", modifier = Modifier.padding(top = 12.dp))
        }
        Notation(result.notes.filter { it.start < end && it.end > start }, start, end, (result.rhythmPulse?.bpm ?: result.bpm) ?: 120, roll)
    }
    Text("코드 진행 / Chord progression", style = MaterialTheme.typography.titleMedium)
    if (result.chords.isEmpty() || result.chords.all { it.name == "N.C." }) {
        Text("감지된 코드 없음 / No chords detected")
    } else {
        result.chords.forEach { Text("${timestamp(it.start)}  ${it.name}") }
    }
}

private val scalePosition = intArrayOf(0, 0, 1, 2, 2, 3, 3, 4, 5, 5, 6, 6)
private fun degree(midi: Int) = midi / 12 * 7 + scalePosition[midi % 12]

@Composable
private fun Notation(notes: List<MelodyNote>, start: Double, end: Double, bpm: Int, roll: Boolean) {
    val ink = MaterialTheme.colorScheme.onSurface
    val accent = MaterialTheme.colorScheme.primary
    val grid = ink.copy(alpha = 0.23f)
    val label = if (roll) "피아노롤 / Piano roll" else "멜로디 악보 / Melody score"
    val paint = remember(ink) { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = ink.toArgb() } }
    Canvas(Modifier.fillMaxWidth().height(210.dp).semantics { contentDescription = label }) {
        val left = 42.dp.toPx()
        val right = size.width - 8.dp.toPx()
        val beat = 60.0 / bpm
        fun x(time: Double) = left + ((time - start) / (end - start)).toFloat() * (right - left)
        fun DrawScope.text(value: String, x: Float, y: Float, sp: Float = 12f) {
            paint.textSize = sp.dp.toPx()
            drawContext.canvas.nativeCanvas.drawText(value, x, y, paint)
        }
        var line = ceil(start / beat / 4) * beat * 4
        while (line < end) {
            drawLine(grid, Offset(x(line), 12.dp.toPx()), Offset(x(line), size.height - 16.dp.toPx()))
            line += beat * 4
        }
        if (roll) {
            val low = (notes.minOfOrNull { it.midi } ?: 60).minus(1).coerceAtLeast(0)
            val high = (notes.maxOfOrNull { it.midi } ?: 72).plus(1).coerceAtMost(127)
            val row = (size.height - 20.dp.toPx()) / (high - low + 1)
            fun y(midi: Int) = (high - midi) * row
            for (midi in low..high) {
                if (midi % 12 in listOf(1, 3, 6, 8, 10)) {
                    drawRect(grid.copy(alpha = 0.12f), Offset(left, y(midi)), Size(right - left, row))
                }
                if (midi % 12 == 0 || midi == low) text(noteName(midi), 2.dp.toPx(), y(midi) + row * 0.8f)
                drawLine(grid, Offset(left, y(midi)), Offset(right, y(midi)))
            }
            for (note in notes) {
                val from = x(max(note.start, start))
                val to = x(min(note.end, end))
                drawRect(accent, Offset(from, y(note.midi) + row * 0.12f), Size(max(to - from, 1f), row * 0.75f))
            }
        } else {
            val e4 = degree(64)
            val low = min(e4 - 2, notes.minOfOrNull { degree(it.midi) } ?: e4)
            val high = max(e4 + 10, notes.maxOfOrNull { degree(it.midi) } ?: e4)
            val spacing = min(9.dp.toPx(), (size.height - 40.dp.toPx()) / (high - low))
            fun y(degree: Int) = size.height / 2 + ((high + low) / 2f - degree) * spacing
            for (index in 0..4) {
                val lineY = y(e4 + index * 2)
                drawLine(ink, Offset(left, lineY), Offset(right, lineY))
            }
            text("𝄞", 2.dp.toPx(), y(e4 + 1), 35f)
            clipRect(left - 3.dp.toPx(), 0f, right + 4.dp.toPx(), size.height) {
                for (note in notes) {
                    val d = degree(note.midi)
                    val center = x(max(start, note.start)) + 5.dp.toPx()
                    val level = y(d)
                    for (ledger in (e4 - 2 downTo d step 2) + (e4 + 10..d step 2)) {
                        drawLine(ink, Offset(center - 8.dp.toPx(), y(ledger)), Offset(center + 8.dp.toPx(), y(ledger)))
                    }
                    val beats = (note.end - note.start) / beat
                    if (note.midi % 12 in listOf(1, 3, 6, 8, 10)) {
                        text(if (note.midi % 12 in listOf(1, 6)) "♯" else "♭", center - 13.dp.toPx(), level + 4.dp.toPx())
                    }
                    drawOval(accent, Offset(center - 4.5.dp.toPx(), level - 2.8.dp.toPx()),
                        Size(9.dp.toPx(), 5.6.dp.toPx()),
                        style = if (beats >= 1.65) androidx.compose.ui.graphics.drawscope.Stroke(1.4.dp.toPx())
                            else androidx.compose.ui.graphics.drawscope.Fill)
                    if (beats < 3.5) {
                        val up = d < e4 + 4
                        val stemX = center + (if (up) 4 else -4).dp.toPx()
                        val tip = level + (if (up) -1 else 1) * 22.dp.toPx()
                        drawLine(accent, Offset(stemX, level), Offset(stemX, tip), 1.3.dp.toPx())
                        if (beats < 0.75) {
                            drawLine(accent, Offset(stemX, tip), Offset(stemX + 6.dp.toPx(), tip + (if (up) 7 else -7).dp.toPx()), 1.3.dp.toPx())
                        }
                    }
                }
            }
        }
    }
}
