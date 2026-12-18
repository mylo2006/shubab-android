package com.shubab.app

import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TrackAnalysisCacheTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun completeTrackIdentityAndRoundTrip() {
        val folder = temp.newFolder()
        val first = TrackAnalysisCache(folder)
        val source = AudioData(arrayOf(FloatArray(90_000)), 44100)
        val key = first.key(source, source, true) {}
        assertEquals(key, first.key(source, source, true) {})
        assertNotEquals(key, first.key(source, source, false) {})
        val replacement = AudioData(arrayOf(FloatArray(90_000).also { it[89_001] = .01f }), 44100)
        assertNotEquals(key, first.key(replacement, replacement, true) {})
        val beatTimes = listOf(.08, .58, 1.08, 1.70, 2.32, 2.95)
        val music = MusicResult(listOf(MelodyNote(38,.015,.24)), listOf(ChordSpan("Dm",0.0)), 120, "Dm",
            PulseEstimate(beatTimes,.7,4,1), RhythmPulse(beatTimes,106,.83,4,1,true),true)
        val bass = Strike(.015,.76f,38,.225,doubleArrayOf(0.0,1.20,2.50),StrikeColor(.1f,.3f,.15f),.014)
        val kick = Strike(.074,.69f)
        val map = FollowMap(arrayOf(listOf(bass),listOf(kick),emptyList(),emptyList()),beatTimes.toDoubleArray(),
            listOf(Strike(.0,1f,38)),listOf(kick),1,4)
        first.put(key,TrackAnalysisCache.Entry(music,map)) {}
        val restored = requireNotNull(TrackAnalysisCache(folder).get(key))
        assertEquals(music,restored.music)
        assertArrayEquals(beatTimes.toDoubleArray(),restored.map.beats,0.0)
        assertEquals(1,restored.map.downbeatIndex)
        assertEquals(4,restored.map.beatsPerBar)
        val got = restored.map.tracks[0].single()
        assertEquals(bass.cycles(.02),got.cycles(.02),0.0)
        assertEquals(bass.duration,got.duration,0.0)
        assertEquals(bass.color,got.color)
        assertEquals(kick.time,restored.map.tracks[1].single().time,0.0)
        File(folder,"$key.map").appendBytes(byteArrayOf(1,2,3))
        assertNull(first.get(key))
        assertFalse(File(folder,"$key.map").exists())
    }

    @Test fun cancelledWriteDoesNotPublish() {
        val folder = temp.newFolder()
        val cache = TrackAnalysisCache(folder)
        val key = cache.key(AudioData(arrayOf(floatArrayOf(0f)), 44100),
            AudioData(arrayOf(floatArrayOf(0f)),44100),true) {}
        try {
            cache.put(key,TrackAnalysisCache.Entry(MusicResult(emptyList(),emptyList(),null,null),
                FollowMap(Array(4) { emptyList() },doubleArrayOf(),emptyList(),emptyList()))) {
                error("cancel")
            }
            fail("Cancellation was suppressed")
        } catch (e: IllegalStateException) { assertEquals("cancel",e.message) }
        assertNull(cache.get(key))
        assertTrue(folder.list().isNullOrEmpty())
    }
}
