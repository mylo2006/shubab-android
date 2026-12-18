package com.shubab.app

import android.app.Activity
import android.app.Instrumentation
import android.net.Uri
import android.os.Bundle
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** The real preview and export paths, continuously clocked from source frames, on Android. */
internal object VocalMuffleDeviceTest {
    private const val rate = 24_000
    private const val low = 260
    private const val high = 7_800
    private const val start = .6
    private const val end = 1.4
    private const val doubleStart = 1.50
    private const val doubleEnd = 1.88

    fun run(test: Instrumentation) {
        val receipt = Bundle()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val file = File(test.targetContext.cacheDir, "shubab-vocal-muffle-smoke-177.wav")
        var player: AudioPlayer? = null
        try {
            val frames=2*rate
            val voice=AudioData(arrayOf(FloatArray(frames) { i ->
                (.13*sin(2*PI*low*i/rate)+.11*sin(2*PI*high*i/rate)).toFloat()
            }),rate)
            val backing=AudioData(arrayOf(FloatArray(frames) { i ->
                (.07*sin(2*PI*930*i/rate)).toFloat()
            }),rate)
            // FX target is deliberately set to the backing; the muffle must still affect only voice.
            val neutral=Fx(bypass=true,backing=1f,post=PostSettings(target=FxTarget.BACKING))
            val fx=neutral.copy(post=neutral.post.copy(muffle=VocalMuffleSettings(
                enabled=true, amount=1f, sectionOnly=true, startSeconds=start, endSeconds=end,
            )))
            val dry=render(voice,null,neutral)
            val ranged=render(voice,null,fx)
            assertSection(dry,ranged,"LiveDsp")
            val whole=render(voice,null,fx.copy(post=fx.post.copy(muffle=fx.post.muffle.copy(sectionOnly=false))))
            check(amplitude(whole,high,.22,.42)<amplitude(dry,high,.22,.42)*.70) { "Whole-track mode inactive" }
            val wholeMix=render(voice,backing,fx.copy(wholeMixInput=true))
            val dryMix=render(voice,backing,neutral.copy(wholeMixInput=true))
            assertSame(dryMix,wholeMix,dryMix.indices,1e-6f,"intact mix bypass")
            val routed=render(voice,backing,fx)
            val dryRouted=render(voice,backing,neutral)
            check(routed.indices.all { abs((routed[it]-ranged[it])-(dryRouted[it]-dry[it]))<2e-6f }) {
                "Applying the vocal effect changes what the backing contributes"
            }

            // Two different intervals confirm that each effect owns its own range.
            val doublePost=VocalDoubleSettings(enabled=true,amount=1f,sectionOnly=true,
                startSeconds=doubleStart,endSeconds=doubleEnd)
            val withDouble=neutral.copy(post=neutral.post.copy(doubleTrack=doublePost))
            val doubled=render(voice,null,withDouble)
            val combinedFx=fx.copy(post=fx.post.copy(doubleTrack=doublePost))
            val combined=render(voice,null,combinedFx)
            assertDouble(dry,doubled,"LiveDsp")
            val doubleWhole=render(voice,null,withDouble.copy(post=withDouble.post.copy(
                doubleTrack=doublePost.copy(sectionOnly=false))))
            check((rate/4 until rate/2).any { abs(doubleWhole[it]-dry[it]) > .004f }) {
                "Whole-track double inactive"
            }
            assertIndependent(dry,ranged,doubled,combined)
            assertSame(dryMix,render(voice,backing,combinedFx.copy(wholeMixInput=true)),dryMix.indices,
                1e-6f,"intact mix bypass when both effects enabled")
            val bothRouted=render(voice,backing,combinedFx)
            check(bothRouted.indices.all { abs((bothRouted[it]-combined[it])-(dryRouted[it]-dry[it]))<2e-6f }) {
                "Combining vocal effects changes what the backing contributes"
            }

            val written=FloatArray(frames)
            val nWritten=AtomicInteger()
            val error=AtomicReference<String?>(null)
            val audio=AudioPlayer(scope) { pcm,n ->
                val from=nWritten.get()
                check(n in 1..pcm.size && from+n<=written.size && (0 until n).all { pcm[it].isFinite() })
                pcm.copyInto(written,from,0,n)
                nWritten.addAndGet(n)
            }
            player=audio
            audio.settings=combinedFx
            audio.start(voice,null,error=error::set)
            val until=System.nanoTime()+50_000_000_000L
            while ((audio.playing || nWritten.get()==0) && error.get()==null && System.nanoTime()<until)
                Thread.sleep(20)
            check(error.get()==null && !audio.playing && audio.position==frames && nWritten.get()==frames) {
                "AudioTrack pos=${audio.position}, PCM=${nWritten.get()}, error=${error.get()}"
            }
            assertSame(combined,written,combined.indices,2e-6f,"same combined live and AudioTrack PCM")

            val spec=ExportSpec(ExportFormat.WAV24,vocalOnly=true)
            file.outputStream().use { encodeMix(it,voice,backing,combinedFx,spec) {} }
            val decoded=AudioImport.read(test.targetContext,Uri.fromFile(file)) {}
            check(decoded.frames==frames && decoded.channels==1 && decoded.sampleRate==rate) {
                "WAV24 reopened with ${decoded.frames} frames, ${decoded.channels} channels at ${decoded.sampleRate} Hz"
            }
            val exported=FloatArray(frames) { decoded.samples[0][it] }
            assertSame(combined,exported,combined.indices,2e-6f,"same combined live and exported PCM")
            val ratio=amplitude(exported,high,.9,1.1)/amplitude(dry,high,.9,1.1)
            val lowRatio=amplitude(exported,low,.9,1.1)/amplitude(dry,low,.9,1.1)
            receipt.putString("stream","PASS muffle177: whole-track and separate vocal ranges (muffle 0.6–1.4 s, double 1.50–1.88 s); dry outside, intact mix/backing preserved; ${nWritten.get()} real AudioTrack samples and WAV24 reopened (${decoded.frames} frames), interior high ratio=$ratio, low ratio=$lowRatio.\n")
            test.finish(Activity.RESULT_OK,receipt)
        } catch (failure: Throwable) {
            receipt.putString("stream",failure.stackTraceToString())
            test.finish(Activity.RESULT_CANCELED,receipt)
        } finally {
            player?.stop()
            scope.cancel()
            file.delete()
        }
    }

    private fun render(voice:AudioData,backing:AudioData?,fx:Fx):FloatArray {
        val dsp=LiveDsp(voice,backing)
        val pcm=FloatArray(dsp.frames)
        val block=FloatArray(512)
        for (offset in pcm.indices step block.size) {
            val count=minOf(block.size,pcm.size-offset)
            dsp.floatBlock(offset,count,fx,block)
            block.copyInto(pcm,offset,0,count)
        }
        return pcm
    }

    private fun assertSection(dry:FloatArray,actual:FloatArray,label:String) {
        assertSame(dry,actual,0 until (start*rate).toInt(),2e-6f,"$label before selected part")
        assertSame(dry,actual,(end*rate).toInt() until dry.size,2e-6f,"$label after selected part")
        val highRatio=amplitude(actual,high,.9,1.1)/amplitude(dry,high,.9,1.1)
        val lowRatio=amplitude(actual,low,.9,1.1)/amplitude(dry,low,.9,1.1)
        check(highRatio<.70 && lowRatio in .78..1.20) {
            "$label should darken highs without hollowing the note; high=$highRatio, low=$lowRatio"
        }
    }

    private fun assertDouble(dry:FloatArray,doubled:FloatArray,label:String) {
        assertSame(dry,doubled,0 until (doubleStart*rate).toInt(),2e-6f,"$label before double interval")
        assertSame(dry,doubled,(doubleEnd*rate).toInt() until dry.size,2e-6f,"$label after double interval")
        check(((1.62*rate).toInt() until (1.76*rate).toInt()).any { abs(doubled[it]-dry[it])>.004f }) {
            "$label did not change the voice inside the double interval"
        }
    }

    private fun assertIndependent(dry:FloatArray,muffled:FloatArray,doubled:FloatArray,combined:FloatArray) {
        val muffleFrames=(start*rate).toInt() until (end*rate).toInt()
        val doubleFrames=(doubleStart*rate).toInt() until (doubleEnd*rate).toInt()
        assertSame(muffled,combined,muffleFrames,2e-6f,"combined muffle-only interval")
        assertSame(doubled,combined,doubleFrames,2e-6f,"combined double-only interval")
        check(dry.indices.all { it in muffleFrames || it in doubleFrames || abs(dry[it]-combined[it])<=2e-6f }) {
            "Combining the effects changed frames outside the two selected intervals"
        }
    }

    private fun assertSame(a:FloatArray,b:FloatArray,range:IntRange,tolerance:Float,label:String) {
        check(range.all { abs(a[it]-b[it]) <= tolerance }) {
            "$label changed at source frame ${range.first { abs(a[it]-b[it]) > tolerance }}"
        }
    }

    private fun amplitude(samples:FloatArray,hz:Int,from:Double,to:Double):Double {
        val range=(from*rate).toInt() until (to*rate).toInt()
        var x=0.0
        var y=0.0
        for (i in range) {
            val phase=2*PI*hz*i/rate
            x+=samples[i]*cos(phase)
            y+=samples[i]*sin(phase)
        }
        return 2*sqrt(x*x+y*y)/range.count()
    }
}
