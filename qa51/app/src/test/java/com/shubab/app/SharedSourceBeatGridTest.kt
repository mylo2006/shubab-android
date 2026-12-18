package com.shubab.app

import java.io.File
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import kotlin.math.roundToInt

class SharedSourceBeatGridTest {
    private val slow=RhythmPulse(List(34){.2+it*.88},68,.86,4,2,false)

    @Test fun acceptsRepeatedStrongMidpointsButRejectsSlowAndOffbeatControls() {
        fun bands(mid:Double,quarter:Double):DoubleArray {
            val x=DoubleArray(3200)
            slow.beats.forEach{a->
                x[(a*100).roundToInt()]=1.0
                x[((a+.44)*100).roundToInt()]=mid
                x[((a+.22)*100).roundToInt()]=quarter
            }
            return x
        }
        assertEquals(68,RhythmPulseTracker.resolveHalfTime(slow,bands(.12,0.0),100.0).bpm)
        assertEquals(68,RhythmPulseTracker.resolveHalfTime(slow,bands(.65,.92),100.0).bpm)
        val quick=RhythmPulseTracker.resolveHalfTime(slow,bands(.68,.12),100.0)
        assertEquals(136,quick.bpm)
        assertEquals(2*slow.beats.size-1,quick.beats.size)
        assertEquals(slow.beats,quick.beats.filterIndexed { i,_ -> i%2==0 })
        assertEquals(68,RhythmPulseTracker.resolveHalfTime(slow.copy(varying=true),bands(.68,.12),100.0).bpm)
    }

    @Test fun manualTempoSharesSourceOffsetsWithoutRetimingMidiNotes() {
        val fast=SourceBeatGrid.adjust(slow,1)!!
        assertEquals(136,fast.bpm)
        assertEquals(4,fast.downbeatIndex)
        assertEquals(slow.beats[2],fast.beats[fast.downbeatIndex!!],0.0)
        assertEquals(slow,SourceBeatGrid.adjust(fast,-1))
        assertNull(SourceBeatGrid.adjust(slow,-1))
        val notes=listOf(MelodyNote(48,.425,.665),MelodyNote(51,1.3,1.92))
        val score=MusicResult(notes,emptyList(),68,null,rhythmPulse=fast,rhythmClockAnalyzed=true)
        val timing=MidiExportTiming.forSource(score)
        assertEquals(136,timing.bpm)
        val out=java.io.ByteArrayOutputStream()
        MusicAnalysis.writeMidi(score,out,timing)
        val reread=MidiAudio.read(out.toByteArray().inputStream())
        for ((a,b) in notes.zip(reread)) {
            assertEquals(a.midi,b.midi)
            assertEquals(a.start,b.start,.0011)
            assertEquals(a.end,b.end,.0011)
        }
        val rate=48000
        val marks=fast.beats.toDoubleArray()
        assertEquals((fast.beats[3]*rate).roundToInt(),
            SourceBeatGrid.nearestFrame(marks,(fast.beats[3]*rate).roundToInt()+450,rate,rate*30))
        assertEquals(0,SourceBeatGrid.nearestFrame(marks,0,rate,rate*30))
    }

    @Test fun slowDrumAndHatFixtureKeeps68AndCorrectsHatPhase() {
        val path=System.getenv("SHUBAB_SLOW_QA")
        assumeTrue(path!=null)
        val song=File(requireNotNull(path)).inputStream().use { WavAudio.read(it) }
        val clock=TrackRhythmFeatures.analyze(song,68)!!
        assertEquals(68,clock.bpm)
        assertEquals(.170,clock.beats.first(),.025)
        assertTrue(clock.beats.take(32).withIndex().all { (i,t) ->
            kotlin.math.abs(t-(.17+i*60.0/68))<.030
        })
    }

    @Test fun drumsBassAndLoopAllUseTheCorrectedFirstBar() {
        val fast=SourceBeatGrid.adjust(slow.copy(downbeatIndex=1),1)!!
        val meter=fast.downbeatIndex!!
        val base=fast.beats[meter]
        val rate=12000
        val map=FollowMap(Array(4){emptyList()},fast.beats.toDoubleArray(),
            emptyList(),emptyList(),meter,fast.beatsPerBar)
        val steps=List(16){if(it==0) 3 else 0}
        for (isBass in listOf(false,true)) {
            val spec=RhythmSettings(guide=map,
                bass=BassSettings(custom=steps, mode=FollowMode.GRID, strength=if(isBass).5f else 0f),
                beat=BeatSettings(kickSteps=steps,snareSteps=List(16){0},hatSteps=List(16){0},
                    mode=FollowMode.GRID,strength=if(isBass)0f else .5f))
            val engine=RhythmSynth(rate).apply { configure(spec) }
            val start=(base*rate).roundToInt()
            val values=FloatArray(start+rate/10){engine.sample(it,spec)}
            assertTrue(values.take(start-1).all{it==0f})
            assertTrue(values.drop(start+5).any{kotlin.math.abs(it)>.002})
            assertEquals(start,SourceBeatGrid.nearestFrame(map.beats,start+300,rate,values.size))
        }
    }

    @Test fun bucketListRealWavTracksFastPulse() {
        val path=System.getenv("SHUBAB_BUCKET_QA")
        assumeTrue(path!=null)
        val cache=kotlin.io.path.createTempDirectory("bucket-grid-test").toFile()
        try {
            val song=File(requireNotNull(path)).inputStream().use { WavAudio.read(it,cache) }
            val analysis=MusicAnalysis.analyzeSource(song,song,true)
            val clock=analysis.rhythmPulse!!
            assertTrue("Detected ${clock.bpm} (legacy hint ${analysis.bpm})",clock.bpm in 134..137)
            assertTrue(clock.beats.size in 260..280)
            assertEquals(clock.bpm,MidiExportTiming.forSource(analysis).bpm)
            val out=java.io.ByteArrayOutputStream()
            MusicAnalysis.writeMidi(analysis,out)
            assertTrue(MidiAudio.read(out.toByteArray().inputStream()).isNotEmpty())
            println("Bucket host: ${clock.bpm} BPM; ${clock.beats.size} anchors; meter=${clock.beatsPerBar}; firstBar=${clock.downbeatIndex}")
        } finally { cache.deleteRecursively() }
    }
}
