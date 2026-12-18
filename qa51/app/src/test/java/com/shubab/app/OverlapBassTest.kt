package com.shubab.app
import java.io.File
import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class OverlapBassTest {
    private val rate=44100
    private val onset=.20
    private fun read(kit:String)=File("src/main/assets/kit/$kit.wav").inputStream().use { WavAudio.read(it) }
    private fun analyze(name:String?,kick:String,bassGain:Double=.78,dur:Double=.12):FollowMap {
        val drum=read(kick).samples[0]
        val bass=name?.let { read(it).samples[0] }
        val pcm=FloatArray(rate){ i ->
            val t=i.toDouble()/rate-onset
            val j=(t*rate).roundToInt()
            val release=((dur-t)/.015).coerceIn(0.0,1.0)
            (.65*drum.getOrElse(j){0f}+release*bassGain*(bass?.getOrElse(j){0f}?:0f)).toFloat()
        }
        return FollowAnalysis.read(AudioData(arrayOf(pcm),rate),MusicResult(emptyList(),emptyList(),120,null))
    }
    private fun assertShortNote(note:Int,gain:Double) {
        val map=analyze("pizz$note","Kick-Hard",gain)
        val notes=map.tracks[0]
        assertEquals("Kick must survive",1,map.kicks.size)
        assertEquals(listOf(note),notes.map{it.note})
        assertEquals(onset,notes.single().time,.026)
        assertEquals(.12,notes.single().duration,.027)
    }
    @Test fun briefBassCanShareRecordedKickOnset() = assertShortNote(36,.78)
    @Test fun quieterBassCanShareRecordedKickOnset() = assertShortNote(36,.47)
    @Test fun upperBriefBassCanShareRecordedKickOnset() = assertShortNote(40,.47)
    @Test fun lowerBriefBassCanShareRecordedKickOnset() = assertShortNote(28,.47)
    @Test fun noBassCreatedByRecordedKickAlone() {
        for (kick in listOf("Kick-Hard","Kick-Med","Kick-Soft")) {
            val map=analyze(null,kick)
            assertTrue(kick,map.tracks[0].isEmpty())
        }
    }
}
