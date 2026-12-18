package com.shubab.app

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.min

/** Checks source frame routing in the actual AudioTrack-writing player with known aligned audio. */
internal object SeekLoopClockDevice {
    fun run(test:Instrumentation) {
        val receipt=Bundle()
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main)
        var player:AudioPlayer?=null
        fun line(s:String)=test.sendStatus(2,Bundle().apply{putString("stream",s+"\n")})
        try {
            val cache=File(test.targetContext.cacheDir,"device-fixtures")
            fun wav(part:String)=File(cache,"clock-$part.wav").inputStream().use { WavAudio.read(it) }
            val source=wav("mix")
            val bass=wav("bass")
            val drums=wav("drums")
            val rate=source.sampleRate
            val total=source.frames
            check(rate==24_000 && source.channels==2 && total==44_640)
            check(listOf(bass,drums).all{it.frames==total && it.sampleRate==rate && it.channels==2})
            val a=5_760; val b=18_240; val seekTo=27_840
            val span=b-a
            val fade=rate/200
            val fx=Fx(bypass=true,wholeMixInput=true,
                originalBoost=OriginalBoostSettings(bassOn=true,bassDb=6f,drumsOn=true,drumsDb=6f),
                originalRhythm=OriginalRhythmInputs(bass,drums))
            val capture=FloatArray(2*(2*span+total-seekTo))
            val captured=AtomicInteger()
            val failure=AtomicReference<String?>()
            lateinit var playing:AudioPlayer
            playing=AudioPlayer(scope){samples,count->
                val offset=captured.get()
                check(offset+count<=capture.size) { "Excess PCM at $offset+$count" }
                samples.copyInto(capture,offset,0,count)
                captured.set(offset+count)
                if(offset+count==4*span) {
                    // Two completed (enqueued) spans, then an in-playback seek outside the loop.
                    playing.loop=null
                    playing.seek(seekTo)
                }
            }
            player=playing
            playing.settings=fx
            playing.position=a
            playing.loop=PlaybackLoop(a,b)
            line("SOURCE_CLOCK_PLAYBACK_BEGIN loop_frames=$a..$b seek_frame=$seekTo")
            playing.start(source,null,error=failure::set)
            val expires=SystemClock.elapsedRealtime()+140_000
            while ((playing.playing || captured.get()==0) && failure.get()==null && SystemClock.elapsedRealtime()<expires)
                Thread.sleep(10)
            check(!playing.playing && failure.get()==null && captured.get()==capture.size && playing.position==total) {
                "Playback incomplete: frames=${captured.get()/2}, source_pos=${playing.position}, error=${failure.get()}"
            }

            // Different path from AudioPlayer's history, using isolated source segments.
            var tested=0
            fun match(start:Int,end:Int,fadeIn:Boolean,fadeOut:Boolean) {
                val dsp=LiveDsp(source)
                val buf=FloatArray(1024)
                for(at in start until end step 512) {
                    val n=min(512,end-at)
                    dsp.floatBlock(at,n,fx,buf)
                    repeat(n) { i ->
                        val input=if(fadeIn && at+i-start<fade) 1f-(fade-(at+i-start)).toFloat()/fade else 1f
                        val output=if(fadeOut) ((end-(at+i)).toFloat()/fade).coerceAtMost(1f) else 1f
                        for(ch in 0..1) {
                            val predicted=(buf[i*2+ch]*input*output).coerceIn(-1f,1f)
                            val actual=capture[tested++]
                            check(actual.isFinite() && abs(actual-predicted)<=1e-7f) {
                                "Source frame ${at+i} ch $ch: actual=$actual expected=$predicted"
                            }
                        }
                    }
                }
            }
            match(a,b,false,true)
            match(a,b,true,true)
            match(seekTo,total,true,false)
            check(tested==capture.size)
            line("SOURCE_CLOCK_AUDIO_PASS loops=2 seek_frame=$seekTo matched_samples=$tested end_position=${playing.position}")

            val spec=ExportSpec(ExportFormat.WAV32_FLOAT,rate)
            val bytes=ByteArrayOutputStream()
            encodeMix(bytes,source,null,fx,spec){}
            val exported=WavAudio.read(bytes.toByteArray().inputStream())
            check(exported.frames==total && exported.sampleRate==rate && exported.channels==2)
            val uninterrupted=LiveDsp(source)
            val block=FloatArray(1024)
            var nChecked=0
            var peak=0f
            for(at in 0 until total step 512) {
                val n=min(512,total-at)
                uninterrupted.floatBlock(at,n,fx,block)
                repeat(n){ i -> for(ch in 0..1) {
                    val actual=exported.samples[ch][at+i]
                    val predicted=block[i*2+ch]
                    check(actual.isFinite() && abs(actual-predicted)<=1e-7f)
                    peak=maxOf(peak,abs(actual))
                    nChecked++
                } }
            }
            check(nChecked==total*2 && peak in .08f.. .9999f)
            receipt.putString("stream","SOURCE_CLOCK_RUN_PASS export_pcm_match=$nChecked export_peak=$peak\n")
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
