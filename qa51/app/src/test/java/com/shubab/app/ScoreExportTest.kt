package com.shubab.app

import org.junit.Assert.*
import org.junit.Test

class ScoreExportTest {
    @Test fun groupsEveryNoteWithoutProducingBlankPagesForSilence() {
        val notes = listOf(MelodyNote(64,1000.1,1002.0),MelodyNote(60,7.5,9.0),
            MelodyNote(61,8.0,8.1),MelodyNote(62,8.0,8.8),MelodyNote(63,16.0,16.3))
        val plan = scorePrintPlan(importedScore("clip.mid",notes))
        assertEquals(listOf(3,1),plan.notation.map(List<ScoreRow>::size))
        val rows = plan.notation.flatten()
        assertEquals(listOf(0.0,8.0,16.0,1000.0),rows.map(ScoreRow::start))
        assertEquals(notes.toSet(),rows.flatMap(ScoreRow::notes).toSet())
        assertEquals(9.0,rows.first().notes.first().end,0.0)
        assertTrue(plan.harmony.isEmpty())
    }

    @Test fun chordOnlyChartsWorkAndUnknownCodeIsNeverInvented() {
        val chords = (0..50).map { ChordSpan(if(it%2 == 0) "Dm" else "G",it.toDouble()) }.reversed()
        val analysis = MusicResult(emptyList(),chords,87,"D minor")
        val plan = scorePrintPlan(analyzedScore("Song.wav",analysis))
        assertTrue(plan.notation.isEmpty())
        assertEquals(listOf(50,1),plan.harmony.map(List<ChordSpan>::size))
        assertEquals(chords.reversed(),plan.harmony.flatten())
        val notes = listOf(MelodyNote(80,0.0,1.0))
        assertTrue(scorePrintPlan(analyzedScore("No chords",analysis.copy(notes=notes,chords=listOf(ChordSpan("N.C.",0.0))))).harmony.isEmpty())
        assertTrue(importedScore("x.mid",notes).chords.isEmpty())
    }

    @Test fun pitchPositionTimesAndSafeDocumentNames() {
        assertEquals(scoreStaffDegree(60),scoreStaffDegree(61))
        assertEquals(7,scoreStaffDegree(72)-scoreStaffDegree(60))
        assertEquals("1:00.000",scoreTime(59.9996))
        assertEquals("악보_테스트_1-악보-코드.pdf",scoreFileName("악보/테스트:1"))
        assertFalse(importedScore("Empty",emptyList()).hasContent)
        assertThrows(IllegalArgumentException::class.java) {
            scorePrintPlan(importedScore("Empty",emptyList()))
        }
    }
}
