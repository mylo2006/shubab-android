package com.shubab.app

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class MidiSourceTimingTest {
    private val notes=listOf(MelodyNote(39,.207,1.191),MelodyNote(41,27.184,28.917),MelodyNote(43,259.071,259.507))
    private val accepted=MusicResult(notes,emptyList(),132,null,rhythmClockAnalyzed=true,
        rhythmPulse=RhythmPulse(List(12){.207+it*60.0/86},86,.85,4,0,false))

    private fun writtenMicros(bytes:ByteArray):Int = DataInputStream(bytes.inputStream()).use { input ->
        assertEquals(0x4d546864,input.readInt()) // MThd
        assertEquals(6,input.readInt())
        input.skipBytes(6)
        assertEquals(0x4d54726b,input.readInt()) // MTrk
        assertTrue(input.readInt()>7)
        assertEquals(0x00ff5103,input.readInt()) // zero delta, Set Tempo, length 3
        (input.readUnsignedByte() shl 16) or (input.readUnsignedByte() shl 8) or input.readUnsignedByte()
    }

    @Test fun sourceGuideWritesMeasuredBpmInsteadOfManualBeatAndKeepsSeconds() {
        val map=FollowMap(arrayOf(notes.map{Strike(it.start,1f,it.midi,it.end-it.start)},
            notes.map{Strike(it.start,1f)},emptyList(),emptyList()),doubleArrayOf(),emptyList(),emptyList())
        for (bass in listOf(true,false)) {
            val timing=MidiExportTiming.forSource(accepted,110)
            val bytes=ByteArrayOutputStream().also { map.writePart(it,bass,InstrumentFx(offsetMs=13),timing) }.toByteArray()
            assertEquals(60_000_000/86,writtenMicros(bytes))
            val read=MidiAudio.readPart(bytes.inputStream(),drums=!bass)
            assertEquals(notes.size,read.size)
            for ((a,b) in notes.zip(read)) {
                assertEquals(a.start+.013,b.start,.00010)
                assertEquals(if(bass) a.end+.013 else a.start+.013+.055,b.end,.00010)
            }
        }
    }

    @Test fun melodyUsesSameClockWithoutMovingFirstOrLateNote() {
        val bytes=ByteArrayOutputStream().also { MusicAnalysis.writeMidi(accepted,it) }.toByteArray()
        assertEquals(60_000_000/86,writtenMicros(bytes))
        val played=MidiAudio.read(bytes.inputStream())
        assertEquals(notes.map{it.midi},played.map{it.midi})
        for ((expected,actual) in notes.zip(played)) {
            assertTrue(abs(expected.start-actual.start)<.001)
            assertTrue(abs(expected.end-actual.end)<.001)
        }
    }

    @Test fun untrustedAnalysisIsNotAnOriginalTempoAndVariableIsLabeled() {
        val unresolved=MidiExportTiming.forSource(accepted.copy(rhythmPulse=null),110)
        assertEquals(110,unresolved.bpm)
        assertFalse(unresolved.fromSource)
        assertTrue(unresolved.description.contains("미확인"))
        val variable=MidiExportTiming.forSource(accepted.copy(rhythmPulse=accepted.rhythmPulse!!.copy(varying=true)),110)
        assertEquals(86,variable.bpm)
        assertTrue(variable.representative)
        assertTrue(variable.description.contains("기록되지 않음"))
    }
}
