package com.shubab.app

import android.app.Activity
import android.app.Instrumentation
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/** Explicit runner-only exercise. It never changes the default app route. */
internal object SoftSnareDeviceTest {
    private const val quietTime = 1.24

    fun run(test:Instrumentation, quick:Boolean=false) {
        val receipt=Bundle()
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main)
        var player:AudioPlayer?=null
        fun line(s:String) {
            test.sendStatus(2,Bundle().apply{ putString("stream",s+"\n") })
        }
        try {
            val context=test.targetContext
            RecordedKit.prepare { context.assets.open(it) }
            val clip=context.assets.open("kit/Snare-Med.wav").use{WavAudio.read(it)}
            val anchors=(1..6).map{Strike(it*.5,.8f)}
            val guide=FollowMap(arrayOf(listOf(Strike(.12,.8f,35,.2)),
                emptyList(),anchors,emptyList()),doubleArrayOf(.5,1.0,1.5),emptyList(),emptyList())
            var playedSource:AudioData?=null
            var playedGuide:FollowMap?=null
            var covered=0
            for(rate in listOf(44100,48000)) {
                val pcm=FloatArray(rate*4)
                fun add(time:Double, gain:Float) {
                    val j=(time*rate).roundToInt()
                    for(i in 0 until min((rate*.18).toInt(),pcm.size-j)) {
                        val src=(i*clip.sampleRate.toDouble()/rate).roundToInt()
                        pcm[j+i]+=gain*clip.samples[0].getOrElse(src){0f}
                    }
                }
                anchors.forEach{add(it.time,.62f)}
                add(quietTime,.19f)
                val sample=AudioData(arrayOf(pcm),rate)
                val trial=SoftSnareTrial.augment(sample,guide)
                check(trial.beats===guide.beats)
                check(listOf(0,1,3).all{trial.tracks[it]===guide.tracks[it]})
                check(trial.tracks[2].containsAll(anchors))
                val recovered=(trial.tracks[2]-anchors.toSet()).single()
                check(abs(recovered.time-quietTime)<=.025) { "rate=$rate quiet hit=${recovered.time}" }
                val noAnchors=FollowMap(arrayOf(emptyList(),emptyList(),emptyList(),emptyList()),
                    doubleArrayOf(),emptyList(),emptyList())
                check(SoftSnareTrial.augment(sample,noAnchors)===noAnchors)
                line("SYNTH_SAMPLE_RATE $rate snare_time=${recovered.time} nonSnareIdentical=true")
                covered++
                playedSource=AudioData(arrayOf(FloatArray(pcm.size),FloatArray(pcm.size)),rate)
                playedGuide=trial
            }
            val source=checkNotNull(playedSource)
            val newMap=checkNotNull(playedGuide)
            fun fx(map:FollowMap)=Fx(bypass=true,wholeMixInput=true,rhythm=RhythmSettings(120,
                BassSettings(strength=0f, mode=FollowMode.FREE),
                BeatSettings(strength=.63f,mode=FollowMode.SOURCE),guide=map))
            fun extract(map:FollowMap):FloatArray {
                val dsp=LiveDsp(source)
                val data=FloatArray(source.frames*2)
                val buf=FloatArray(1024)
                for(i in 0 until source.frames step 512) {
                    val n=min(512,source.frames-i)
                    dsp.floatBlock(i,n,fx(map),buf)
                    buf.copyInto(data,i*2,0,n*2)
                }
                return data
            }
            val oldPcm=extract(guide)
            val trialPcm=extract(newMap)
            val first=oldPcm.indices.firstOrNull{abs(oldPcm[it]-trialPcm[it])>1e-5f}
            check(first!=null && abs(first/(2.0*source.sampleRate)-quietTime)<.05) { "First changed PCM index=$first" }
            line("RENDER_CHANGED_FRAME ${first/2}")
            val samples=AtomicInteger()
            val errors=AtomicReference<String?>()
            val current=AudioPlayer(scope) { data,n ->
                check((0 until n).all{data[it].isFinite()})
                samples.addAndGet(n)
            }
            player=current
            current.settings=fx(newMap)
            current.start(source,null,error=errors::set)
            val deadline=SystemClock.elapsedRealtime()+90000
            while((current.playing || samples.get()==0) && errors.get()==null &&
                SystemClock.elapsedRealtime()<deadline) Thread.sleep(20)
            check(errors.get()==null && !current.playing && current.position==source.frames &&
                samples.get()==source.frames*2) {
                "AudioTrack pos=${current.position}, samples=${samples.get()}, error=${errors.get()}"
            }
            line("SOFT_SNARE_PLAYBACK_PASS rates=$covered samples=${samples.get()}")
            var musicEvents=0
            // Exercise the short playback path first so a slow full-track
            // analysis cannot obscure whether Android delivered audio.
            if(!quick) {
                val fixture=File(context.cacheDir,"device-fixtures/FreeJazz.wav")
                check(fixture.length()>1_000_000) { "The expected local FreeJazz test input is missing" }
                val media=AudioImport.read(context,Uri.fromFile(fixture)) {}
                val music=MusicAnalysis.analyze(media,media)
                val pulse=TrackRhythmFeatures.analyze(media,music.bpm)
                val base=FollowAnalysis.read(media,music.copy(rhythmPulse=pulse,rhythmClockAnalyzed=true))
                val start=SystemClock.elapsedRealtime()
                val analysis=SoftSnareTrial.augment(media,base)
                val elapsed=SystemClock.elapsedRealtime()-start
                val newSnare=analysis.tracks[2]-base.tracks[2].toSet()
                check(analysis.beats===base.beats && listOf(0,1,3).all{analysis.tracks[it]===base.tracks[it]})
                check(analysis.tracks[2].containsAll(base.tracks[2]))
                check(newSnare.size==49) { "Unexpected real recording candidate count=${newSnare.size}" }
                line("REAL_RECORDING rate=${media.sampleRate} frames=${media.frames} old=${base.tracks[2].size} new=${newSnare.size} analysis_ms=$elapsed")
                for(e in newSnare) line("REAL_EVENT ${e.time}")
                musicEvents=newSnare.size
            }
            receipt.putString("stream","SOFT_SNARE_DEVICE_PASS rates=$covered music_events=$musicEvents samples=${samples.get()} quick=$quick\n")
            test.finish(Activity.RESULT_OK,receipt)
        } catch(e:Throwable) {
            receipt.putString("stream",e.stackTraceToString())
            test.finish(Activity.RESULT_CANCELED,receipt)
        } finally {
            player?.stop()
            scope.cancel()
        }
    }
}
