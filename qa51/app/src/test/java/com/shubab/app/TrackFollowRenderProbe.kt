package com.shubab.app

import java.io.File
import kotlin.math.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Analyze the entire selected input on the actual analysis path, then render an aligned excerpt. */
class TrackFollowRenderProbe {
    @Test fun fullPrivateOrLiveSong() {
        val output = File(System.getenv("SHUBAB_FOLLOW_QA") ?: "/dev/null")
        val inFile = File(output,"input.wav")
        assumeTrue(inFile.isFile)
        val song = inFile.inputStream().use { WavAudio.read(it,output) {} }
        val rate = song.sampleRate
        val length = song.frames.toDouble()/rate
        RecordedKit.prepare { File("src/main/assets",it).inputStream() }
        val now=System.nanoTime()
        val old=MusicAnalysis.analyze(song,song)
        val rhythm=TrackRhythmFeatures.analyze(song,old.bpm)
        val candidate=old.copy(rhythmPulse=rhythm,rhythmClockAnalyzed=true)
        val oldMap=FollowAnalysis.read(song,old)
        val map=FollowAnalysis.read(song,candidate)
        val analysisMs=(System.nanoTime()-now)/1e6
        val range=(System.getenv("SHUBAB_FOLLOW_START")?.toDoubleOrNull() ?: 0.0)
        val begin=(range*rate).roundToInt().coerceIn(0,song.frames)
        val end=(begin+rate*18).coerceAtMost(song.frames)
        require(end>begin)
        val noSound=AudioData(Array(song.channels) { object : Samples(song.frames) { override fun get(index: Int) = 0f } },rate)
        for ((label,g) in listOf("legacy-clock" to oldMap,"candidate-clock" to map)) {
            val ref=if(g===oldMap) old else candidate
            val reported=SourceAutoMatch.infer(ref,g)
            println("FOLLOW_REAL $label length=$length oldBpm=${old.bpm} report=${reported?.bpm} first=${g.beats.firstOrNull()} last=${g.beats.lastOrNull()} beats=${g.beats.size} downbeat=${g.downbeatIndex} variation=${ref.rhythmPulse?.varying} confidence=${ref.rhythmPulse?.confidence} events=${g.tracks.map{it.size}} analysisMs=$analysisMs")
            File(output,"$label-events.tsv").printWriter().use { p ->
                p.println("track\ttime\tmidi\tduration\tlevel")
                g.beats.forEach { p.println("beat\t$it\t0\t0\t0") }
                val names=listOf("bass","kick","snare","hat")
                g.tracks.forEachIndexed { lane,events ->
                    events.forEach { p.println("${names[lane]}\t${it.time}\t${it.note}\t${it.duration}\t${it.level}") }
                }
            }
            if(g===oldMap) continue
            for (bass in listOf(true,false)) {
                val settings=RhythmSettings(bpm=reported?.bpm ?: 110,guide=g,
                    beat=BeatSettings(pattern=BeatPattern.STRAIGHT,strength=if(bass) 0f else 1f,mode=FollowMode.SOURCE),
                    bass=BassSettings(kind=BassKind.ELECTRIC,strength=if(bass) 1f else 0f,mode=FollowMode.SOURCE))
                val fx=Fx(bypass=true,wholeMixInput=true,rhythm=settings)
                val live=LiveDsp(noSound)
                val copy=Array(song.channels){FloatArray(end-begin)}
                val buffer=FloatArray(512*song.channels)
                // Start 1 s earlier so the excerpt preserves attack tails crossing its boundary.
                var pos=max(0,begin-rate)
                val blockTimes=mutableListOf<Double>()
                while(pos<end) {
                    val n=min(512,end-pos)
                    val clock=System.nanoTime()
                    live.floatBlock(pos,n,fx,buffer)
                    blockTimes+=(System.nanoTime()-clock)/1e6
                    for(i in 0 until n) if(pos+i>=begin) for(ch in copy.indices) {
                        val value=buffer[i*song.channels+ch]
                        assertTrue(value.isFinite())
                        copy[ch][pos+i-begin]=value
                    }
                    pos+=n
                }
                val track=if(bass) "bass" else "drums"
                val peak=copy.maxOf { array -> array.maxOf { abs(it) } }
                val sorted=blockTimes.sorted()
                println("FOLLOW_RENDER ${track} start=$range peak=$peak p95ms=${sorted[sorted.lastIndex*95/100]} maxms=${sorted.last()}")
                File(output,"$track-only.wav").writeBytes(WavAudio.writePcm16(AudioData(copy,rate)))
            }
        }
        val dry=Array(song.channels){ch -> FloatArray(end-begin){song.samples[ch][it+begin]} }
        File(output,"same-original.wav").writeBytes(WavAudio.writePcm16(AudioData(dry,rate)))
    }
}
