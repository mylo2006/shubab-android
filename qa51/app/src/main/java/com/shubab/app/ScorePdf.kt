package com.shubab.app

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import java.io.OutputStream
import kotlin.math.max
import kotlin.math.min

internal object ScorePdf {
    private const val pageWidth = 595
    private const val pageHeight = 842
    private val sharps = setOf(1,3,6,8,10)

    fun write(score: ScoreExport, output: OutputStream, check: () -> Unit = {}) {
        val plan = scorePrintPlan(score)
        val total = plan.notation.size + plan.harmony.size
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        var pageNumber = 0
        val pdf = PdfDocument()
        try {
            fun page(title: String, content: (Canvas) -> Unit) {
                check()
                val page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth,pageHeight,++pageNumber).create())
                try {
                    val canvas = page.canvas
                    text(canvas,paint,"SHUBAB · $title",36f,52f,22f,bold=true)
                    val name = score.name.replace(Regex("""\p{Cntrl}""")," ").take(90).ifBlank { "제목 없음" }
                    text(canvas,paint,name,36f,78f,13f)
                    text(canvas,paint,"BPM: ${score.bpm ?: "미확인"}   ·   조성: ${score.key ?: "미확인"}",36f,99f,11f)
                    content(canvas)
                    text(canvas,paint,"$pageNumber / $total",510f,802f,11f)
                } finally {
                    pdf.finishPage(page)
                }
            }
            plan.notation.forEach { rows ->
                page("멜로디 간이 악보") { canvas ->
                    text(canvas,paint,"시간축 기준 · 음표의 오른쪽 선은 재생 길이 · →는 다음 시간대로 이어지는 음",36f,121f,10f)
                    if (plan.harmony.isEmpty()) {
                        val status = if (score.imported) "MIDI에서 가져온 음표 · 별도의 코드 분석 없음"
                        else "분석에서 확인된 코드 없음"
                        text(canvas,paint,status,36f,141f,10f)
                    }
                    rows.forEachIndexed { i, row ->
                        check()
                        staff(canvas,paint,row,166f+i*202f)
                    }
                }
            }
            plan.harmony.forEach { chords ->
                page("코드 진행") { canvas ->
                    text(canvas,paint,"곡 분석으로 추정한 코드입니다. 시간은 곡 시작 기준입니다.",36f,125f,11f)
                    chords.forEachIndexed { index, chord ->
                        check()
                        val x = if (index < 25) 36f else 309f
                        val y = 157f + (index%25)*24f
                        text(canvas,paint,scoreTime(chord.start),x,y,11f)
                        text(canvas,paint,chord.name.take(22),x+101f,y,13f,bold=true)
                    }
                }
            }
            check()
            pdf.writeTo(output)
        } finally {
            pdf.close()
        }
    }

    private fun staff(canvas: Canvas, paint: Paint, row: ScoreRow, top: Float) {
        val e4 = scoreStaffDegree(64)
        val lower = min(e4-2,row.notes.minOf { scoreStaffDegree(it.midi) })
        val upper = max(e4+10,row.notes.maxOf { scoreStaffDegree(it.midi) })
        val spacing = min(7f,144f/(upper-lower))
        val left = 75f
        val right = 548f
        fun x(t: Double): Float = left + ((t-row.start)/(row.end-row.start)).coerceIn(0.0,1.0).toFloat()*(right-left)
        fun y(step: Int): Float = top+101f+((lower+upper)*.5f-step)*spacing
        text(canvas,paint,"${scoreTime(row.start)} – ${scoreTime(row.end)}",38f,top,11f,bold=true)
        text(canvas,paint,"Treble",38f,y(e4+4)+3f,9f)
        paint.color = Color.DKGRAY
        paint.strokeWidth = .65f
        for (line in 0..4) canvas.drawLine(left,y(e4+2*line),right,y(e4+2*line),paint)
        paint.color = 0xFFCBD5E1.toInt()
        for (i in 0..4) {
            val t = row.start+2*i
            val cursor = x(t)
            canvas.drawLine(cursor,top+23f,cursor,top+176f,paint)
            text(canvas,paint,"${t.toLong()}s",cursor-3f,top+191f,8f)
            paint.color = 0xFFCBD5E1.toInt()
        }
        for (note in row.notes) {
            val degree = scoreStaffDegree(note.midi)
            val pos = x(note.start)
            val cy = y(degree)
            paint.color = Color.DKGRAY
            if (degree < e4) for (step in e4-2 downTo degree step 2) canvas.drawLine(pos-5f,y(step),pos+5f,y(step),paint)
            if (degree > e4+8) for (step in e4+10..degree step 2) canvas.drawLine(pos-5f,y(step),pos+5f,y(step),paint)
            if (note.midi%12 in sharps) text(canvas,paint,"♯",pos-9f,cy+2f,8f)
            paint.color = 0xFF163C60.toInt()
            paint.strokeWidth = 1.15f
            val end = min(row.end,note.end)
            canvas.drawLine(pos,cy,x(end),cy,paint)
            canvas.drawOval(pos-3f,cy-2f,pos+3f,cy+2f,paint)
            if (note.end > row.end) text(canvas,paint,"→",right+3f,cy+3f,8f)
        }
    }

    private fun text(canvas: Canvas, paint: Paint, value: String, x: Float, y: Float, size: Float, bold: Boolean = false) {
        paint.color = Color.BLACK
        paint.style = Paint.Style.FILL
        paint.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        paint.textSize = size
        val count = paint.breakText(value,true,pageWidth-36f-x,null)
        if (count > 0) canvas.drawText(value,0,count,x,y,paint)
    }
}
