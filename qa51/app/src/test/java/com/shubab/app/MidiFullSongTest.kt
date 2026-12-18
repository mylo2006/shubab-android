package com.shubab.app

import java.io.File
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class MidiFullSongTest {
    @Test fun longSongKeepsLateNotesAndSilence() {
        val a = MidiAudio.synthesize(listOf(MelodyNote(60,0.0,0.2), MelodyNote(66,203.0,203.42)))
        assertEquals("3:23",timestamp(a.frames.toDouble()/a.sampleRate))
        assertTrue((203*a.sampleRate until a.frames).any { abs(a.samples[0][it]) > .1f })
        assertEquals(0f,a.samples[0][181*a.sampleRate],0f)
        assertThrows(IllegalArgumentException::class.java) {
            MidiAudio.synthesize(listOf(MelodyNote(60,600.0,601.0)))
        }
    }
    @Test fun exportedMidiRoundTrip() {
        val file = System.getenv("SHUBAB_MIDI_203")
        assumeTrue(file != null)
        val notes = File(file!!).inputStream().use { MidiAudio.read(it) }
        val a = MidiAudio.synthesize(notes)
        val end = notes.maxOf { it.end }
        assertEquals(203.42,end,.02)
        val late = (180*a.sampleRate until a.frames).maxOf { abs(a.samples[0][it]) }
        assertTrue(late > .05f)
        println("notes=${notes.size} end=$end rate=${a.sampleRate} frames=${a.frames} peakAfter180=$late")
        File(file).resolveSibling("midi-full.wav").outputStream().use { writeStem(it,a) {} }
    }
}
