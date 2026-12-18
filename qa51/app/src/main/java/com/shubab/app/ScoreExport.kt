package com.shubab.app

import kotlin.math.roundToLong
import java.util.Locale

internal data class ScoreExport(
    val name: String,
    val notes: List<MelodyNote>,
    val chords: List<ChordSpan>,
    val bpm: Int?,
    val key: String?,
    val imported: Boolean,
) {
    val hasContent: Boolean get() = notes.isNotEmpty() || chords.any { it.name != "N.C." }
}

internal data class ScoreRow(val start: Double, val end: Double, val notes: List<MelodyNote>)
internal data class ScorePrintPlan(val notation: List<List<ScoreRow>>, val harmony: List<List<ChordSpan>>)

internal fun analyzedScore(name: String, analysis: MusicResult): ScoreExport =
    ScoreExport(name,analysis.notes,analysis.chords,analysis.rhythmPulse?.bpm ?: analysis.bpm,analysis.key,false)

internal fun importedScore(name: String, notes: List<MelodyNote>): ScoreExport =
    ScoreExport(name,notes,emptyList(),null,null,true)

internal fun scorePrintPlan(score: ScoreExport): ScorePrintPlan {
    val notes = score.notes.filter {
        it.midi in 0..127 && it.start.isFinite() && it.end.isFinite() && it.start >= 0.0 && it.end > it.start
    }.sortedWith(compareBy(MelodyNote::start,MelodyNote::midi))
    val chords = score.chords.filter { it.start.isFinite() && it.start >= 0 && it.name.isNotBlank() }
        .sortedBy(ChordSpan::start).takeIf { list -> list.any { it.name != "N.C." } }.orEmpty()
    require(notes.isNotEmpty() || chords.isNotEmpty()) { "저장할 음표나 코드가 없습니다." }
    // Sparse pages: a silent gap creates no blank pages. Sustained notes show a right arrow when they run beyond the row.
    val sections = notes.groupBy { (it.start / 8.0).toLong() }
    require(sections.size <= 720 && chords.size <= 10000) { "악보가 너무 깁니다. 더 짧은 파일로 저장해 주세요." }
    val rows = sections.entries.map { (i, part) -> ScoreRow(i*8.0,(i+1)*8.0,part) }
    return ScorePrintPlan(rows.chunked(3),chords.chunked(50))
}

internal fun scoreTime(seconds: Double): String {
    val millis = (seconds*1000.0).roundToLong().coerceAtLeast(0L)
    return String.format(Locale.ROOT,"%d:%02d.%03d",millis/60000,(millis/1000)%60,millis%1000)
}

private val scoreDegrees = intArrayOf(0,0,1,1,2,3,3,4,4,5,5,6)
internal fun scoreStaffDegree(midi: Int): Int = (midi/12)*7+scoreDegrees[midi%12]

internal fun scoreFileName(title: String): String {
    val name = title.replace(Regex("""[\p{Cntrl}<>:"/\\|?*]"""),"_").trim().trimEnd('.').take(70)
    return "${name.ifBlank { "SHUBAB" }}-악보-코드.pdf"
}
