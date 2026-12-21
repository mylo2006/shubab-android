package com.shubab.app

import android.app.Activity
import android.app.Instrumentation
import android.net.Uri
import android.media.MediaExtractor
import android.os.Bundle
import android.os.Debug
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.io.File
import kotlin.math.abs

/** Device test using real media files placed in cache/device-fixtures by the test host. */
class StudioDeviceSmoke : Instrumentation() {
    private var only: String? = null

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        only = arguments?.getString("format")
        start()
    }

    override fun onStart() {
        if (only == "aiEmptyChat") { EmptyChatSmoke.run(this); return }
        if (only == "aiHarshChat") { HarshDevice.run(this); return }
        if (only == "recheckMidiHandler") { RecheckMidiDevice.run(this); return }
        if (only == "followReferenceMidiTempo") { FollowReferenceDeviceTest.run(this); return }
        val beatFormat=only
        if (beatFormat=="beatThis181" || beatFormat=="beatThisInt8181" || beatFormat=="beatThisWindow181") {
            BeatThisDeviceTrial.run(this, beatFormat)
            return
        }
        if (only == "softsnare181" || only == "softsnareQuick181") {
            SoftSnareDeviceTest.run(this,quick=only=="softsnareQuick181")
            return
        }
        if (only == "vocoder180") { VocoderUiCheck.run(this); return }
        if (only == "aiNatural56") { AiNaturalDevice.run(this); return }
        if (only == "sourcechange175" || only == "backingRemoval181") {
            SourceChangeDeviceTest.run(this, removeBacking=only=="backingRemoval181")
            return
        }
        if (only == "seekLoopClock181") {
            SeekLoopClockDevice.run(this)
            return
        }
        if (only == "stemguard181") {
            StemBoostGuardDevice.run(this)
            return
        }
        if (only == "originalboost") {
            checkOriginalBoostPlayback()
            return
        }
        if (only == "follow170") {
            checkFollowPlaybackAndExport()
            return
        }
        if (only == "multivoice" || only == "veilmulti") {
            checkMultiVocoderPlayback(only=="veilmulti")
            return
        }
        if (only == "muffle177") {
            VocalMuffleDeviceTest.run(this)
            return
        }
        if (only == "vocalfx173") {
            checkDedicatedVocalEffects()
            return
        }
        if (only == "live15") {
            checkLiveEditing()
            return
        }
        if (only == "controls") {
            checkPlaybackControls()
            return
        }
        if (only == "classic") {
            captureClassic()
            return
        }
        val output = Bundle()
        val evidence = mutableListOf<String>()
        try {
            val cache = File(targetContext.cacheDir,"device-fixtures")
            val session = CoroutineScope(SupervisorJob()+Dispatchers.Main)
            try {
                val player = AudioPlayer(session)
                val settings = Fx(conversion = VoiceSettings(engine = VoiceEngine.EXTERNAL),
                    master = MasterSettings(limiter = true))
                val failures = mutableListOf<String>()
                val media = listOf("mp3","wav","flac","m4a","aac","ogg","mp4")
                for ((ext, export) in media.zip(ExportFormat.entries)) {
                    if (only == "bench" || (only != null && only != "media" && only != ext)) continue
                    sendStatus(1,Bundle().apply { putString("stream","Testing $ext\n") })
                    try {
                        val source = AudioImport.read(targetContext,Uri.fromFile(File(cache,"fixture.$ext"))) {}
                        check(source.channels == 2 && source.sampleRate == 44100 &&
                            source.frames in 30000..96000 && source.samples[0].any { abs(it) > .01f }) { "decode $ext" }
                        val format = ExportSpec(export,48000)
                        val peak = checkExport(source,null,settings,format){}
                        val destination = File(cache,"roundtrip-$ext.${export.ext}")
                        destination.outputStream().use { encodeMix(it,source,null,settings,format){} }
                        check(destination.isFile && destination.length() > 10000L)
                        if (export.ext == "flac") {
                            val verifier = MediaExtractor()
                            try {
                                verifier.setDataSource(destination.absolutePath)
                                check(verifier.trackCount == 1) { "Android did not recognize the FLAC output" }
                            } finally { verifier.release() }
                        }
                        val roundtrip = AudioImport.read(targetContext,Uri.fromFile(destination)) {}
                        check(roundtrip.sampleRate == 48000 && roundtrip.samples[0].any { abs(it) > .001f }) {
                            "roundtrip $ext to $export"
                        }
                        player.position = 0
                        player.settings = settings
                        var failure: String? = null
                        player.start(source,null) { failure = it }
                        Thread.sleep(160)
                        player.settings = settings.copy(conversion = settings.conversion.copy(pulseMix = .25f),
                            post = PostSettings(chorusOn = true))
                        player.compareOriginal = true
                        Thread.sleep(140)
                        player.compareOriginal = false
                        val stop = System.nanoTime()+35_000_000_000L
                        while (player.playing && System.nanoTime()<stop) Thread.sleep(45)
                        check(!player.playing && player.position >= source.frames && failure == null) {
                            "playback $ext pos=${player.position}/${source.frames} error=$failure"
                        }
                        val passed = "$ext decoded, converted, played, $export saved and decoded; peak=$peak"
                        evidence.add(passed)
                        sendStatus(2,Bundle().apply { putString("stream","$passed\n") })
                    } catch (failure: Throwable) {
                        player.stop()
                        failures.add("$ext: ${failure.stackTraceToString()}")
                    }
                }
                if (only == null || only == "bench") {
                    val stereo = AudioImport.read(targetContext,Uri.fromFile(File(cache,"fixture.wav"))) {}
                    val heavy = settings.copy(conversion = settings.conversion.copy(bands = 64),
                        post = PostSettings(smearOn = true,chorusOn = true,reverbOn = true))
                    val effects = LiveDsp(stereo)
                    val stereoBlock = FloatArray(512)
                    val marks = mutableListOf<Long>()
                    for (i in 0 until stereo.frames step 256) {
                        val count = minOf(256,stereo.frames-i)
                        val begin = System.nanoTime()
                        effects.floatBlock(i,count,heavy,stereoBlock)
                        if (i > stereo.sampleRate/4) marks.add((System.nanoTime()-begin)/1000)
                        check(stereoBlock.all { it.isFinite() && abs(it) < 1f })
                    }
                    marks.sort()
                    evidence.add("64 bands + all post FX stereo DSP p95=${marks[marks.size*95/100]} us " +
                        "budget=${256_000_000/stereo.sampleRate} us")
                    val extra = File(cache,"long.wav")
                    if (extra.isFile) {
                        val input = AudioImport.read(targetContext,Uri.fromFile(extra)){}
                        check(input.frames >= 360L*input.sampleRate)
                        val render = LiveDsp(input)
                        val block = FloatArray(512*input.channels)
                        var peak = 0f
                        var maxPss = 0
                        val begin = System.nanoTime()
                        for (i in 0 until input.frames step 512) {
                            val count = minOf(512,input.frames-i)
                            render.floatBlock(i,count,settings,block)
                            for (j in 0 until count*input.channels) peak = maxOf(peak,abs(block[j]))
                            if (i % 65536 == 0) maxPss = maxOf(maxPss,Debug.getPss().toInt())
                        }
                        check(peak in .001f..1f)
                        evidence.add("long render frames=${input.frames} rate=${input.sampleRate} ms=${(System.nanoTime()-begin)/1_000_000}, sampledMaxPssKiB=$maxPss")
                    }
                }
                check(failures.isEmpty()) { failures.joinToString("\n") }
            } finally { session.cancel() }
            output.putString("stream",evidence.joinToString("\n")+"\n")
            finish(Activity.RESULT_OK,output)
        } catch (e: Throwable) {
            output.putString("stream",evidence.joinToString("\n")+"\n"+e.stackTraceToString())
            finish(Activity.RESULT_CANCELED,output)
        }
    }
    /** Samples written into the retaining AudioTrack stream, not a separate offline DSP render. */
    /** Exercise the same AudioTrack and WAV path used by the project, with known source-clock hits. */
    private fun checkFollowPlaybackAndExport() {
        val scope = CoroutineScope(SupervisorJob()+Dispatchers.Main)
        val receipt = Bundle()
        val output = File(targetContext.cacheDir, "follow170-smoke.wav")
        try {
            RecordedKit.prepare { targetContext.assets.open(it) }
            val rate = 44_100
            val frames = rate*2
            val source = AudioData(Array(2) { ch -> FloatArray(frames) { i ->
                (.075 * kotlin.math.sin(i * 2 * Math.PI * (if (ch == 0) 311 else 353) / rate)).toFloat()
            } }, rate)
            val guide = FollowMap(arrayOf(
                listOf(Strike(.36,.8f,33,.23), Strike(.94,.9f,45,.18)),
                listOf(Strike(.36,.9f), Strike(1.12,.82f)),listOf(Strike(.68,.76f)),listOf(Strike(.88,.66f))),
                doubleArrayOf(),emptyList(),emptyList())
            val bass = BassSettings(kind=BassKind.ELECTRIC, strength=.54f, mode=FollowMode.SOURCE,
                bus=InstrumentFx(offsetMs=-27, boostOn=true, boostDb=9, echo=.25f, room=.16f))
            val drums = BeatSettings(strength=.55f, mode=FollowMode.SOURCE,
                bus=InstrumentFx(offsetMs=12, boostOn=true, boostDb=9, echo=.23f, room=.16f))
            val settings = StudioEffects(enabled=true,bass=true,beat=true,post=true).applyTo(
                Fx(bypass=true, wholeMixInput=true, rhythm=RhythmSettings(120,bass,drums,guide=guide),
                    post=PostSettings(reverbOn=true,reverb=.16f,target=FxTarget.MIX)))
            // Export via the same renderer/encoder, with the whole-song speed path enabled.
            val slowed = settings.copy(songSpeed=.85f)
            val spec = ExportSpec(ExportFormat.WAV16,rate)
            val peak = checkExport(source,null,slowed,spec) {}
            check(peak in .1f.. .9999f) { "Unexpected processed export peak $peak" }
            output.outputStream().use { encodeMix(it,source,null,slowed,spec) {} }
            val decoded = AudioImport.read(targetContext,Uri.fromFile(output)) {}
            check(decoded.channels==2 && decoded.sampleRate==rate &&
                decoded.frames in (frames+rate/5)..(frames+rate/2)) {
                "Slow stereo WAV decoded to ${decoded.channels} channels and ${decoded.frames} frames"
            }
            val count = java.util.concurrent.atomic.AtomicInteger()
            val changed = java.util.concurrent.atomic.AtomicInteger()
            val failure = java.util.concurrent.atomic.AtomicReference<String>()
            val player = AudioPlayer(scope) { data, n ->
                for (i in 0 until n) {
                    check(data[i].isFinite() && abs(data[i]) < 1f)
                    if (abs(data[i]) > .09f) changed.incrementAndGet()
                }
                count.addAndGet(n)
            }
            player.settings = settings
            player.start(source,null,error=failure::set)
            val until = System.nanoTime()+90_000_000_000L
            while ((player.playing || count.get() == 0) && failure.get()==null && System.nanoTime()<until)
                Thread.sleep(20)
            check(failure.get()==null && !player.playing && player.position==frames &&
                count.get()==frames*2 && changed.get()>512) {
                "AudioTrack pos=${player.position}, PCM=${count.get()}, changed=${changed.get()}, error=${failure.get()}"
            }
            receipt.putString("stream","SOURCE drum/bass with independent timing, boosted buses, echo and room " +
                "wrote ${count.get()} AudioTrack samples. Slow stereo WAV saved/reopened: ${decoded.frames} frames; peak=$peak.\n")
            finish(Activity.RESULT_OK,receipt)
        } catch (e:Throwable) {
            receipt.putString("stream",e.stackTraceToString())
            finish(Activity.RESULT_CANCELED,receipt)
        } finally {
            scope.cancel()
            output.delete()
        }
    }

    /** Read the same live AudioTrack writes while independently switching source boosts and manual EQ. */
    private fun checkOriginalBoostPlayback() {
        val scope = CoroutineScope(SupervisorJob()+Dispatchers.Main)
        val receipt = Bundle()
        val file = File(targetContext.cacheDir,"originalboost-smoke.wav")
        try {
            val rate=24_000
            // Exact FFT bins in a 512-frame block, yielding phase-independent tone measurements.
            val frequencies=intArrayOf(2,10,60)
            fun tone(i:Int, band:Int)=kotlin.math.sin(2*Math.PI*frequencies[band]*i/512)
            val frames=rate*20
            val bass=FloatArray(frames) { (.075*tone(it,0)).toFloat() }
            val drums=FloatArray(frames) { (.065*tone(it,2)).toFloat() }
            val song=AudioData(arrayOf(FloatArray(frames) { bass[it]+drums[it]+(.12*tone(it,1)).toFloat() }),rate)
            val inputs=OriginalRhythmInputs(bass=AudioData(arrayOf(bass),rate),
                drums=AudioData(arrayOf(drums),rate))
            val selected=OriginalBoostSettings(bassOn=true,bassDb=8f,drumsOn=true,drumsDb=7f)
            val eq=MasterSettings().setQualityPresetPercent(0,100)
            val format=ExportSpec(ExportFormat.WAV24,rate)
            val requested=Fx(bypass=true,wholeMixInput=true,originalRhythm=inputs,
                originalBoost=selected,master=eq.copy(limiter=true))
            val studio=StudioEffects(enabled=true,quality=true)
            val prime=studio.applyTo(requested)
            val unboosted=studio.copy(quality=false).applyTo(requested.copy(
                originalBoost=selected.copy(bassOn=false,drumsOn=false)))
            val both=studio.copy(quality=false).applyTo(requested)
            val noBass=studio.copy(quality=false).applyTo(requested.copy(originalBoost=selected.copy(bassOn=false)))
            val noDrums=studio.copy(quality=false).applyTo(requested.copy(originalBoost=selected.copy(drumsOn=false)))
            check(both.originalBoost==selected && both.master==MasterSettings()) { "Manual EQ bypass changed source boosts" }

            val lock=Any()
            var blocks=0
            val sums=DoubleArray(frequencies.size)
            val sin=Array(frequencies.size) { k->DoubleArray(512){tone(it,k)} }
            val cos=Array(frequencies.size) { k->DoubleArray(512) { i->kotlin.math.cos(2*Math.PI*frequencies[k]*i/512) } }
            val failure=java.util.concurrent.atomic.AtomicReference<String>()
            val player=AudioPlayer(scope) { data,n ->
                synchronized(lock) {
                    if(n==512) {
                        blocks++
                        if(blocks in 13..28) {
                            for (k in sums.indices) {
                                var a=0.0;var b=0.0
                                for(i in 0 until n) {
                                    check(data[i].isFinite() && abs(data[i])<1f)
                                    a+=data[i]*sin[k][i]
                                    b+=data[i]*cos[k][i]
                                }
                                sums[k]+=kotlin.math.hypot(a,b)/256
                            }
                        }
                    }
                }
            }
            fun measure(settings:Fx,start:Boolean=false):List<Double> {
                val previous=player.position
                synchronized(lock) { player.settings=settings; blocks=0;sums.fill(0.0) }
                if (start) player.start(song,null,error=failure::set)
                val until=System.nanoTime()+60_000_000_000L
                while (synchronized(lock){blocks<28} && failure.get()==null && System.nanoTime()<until) Thread.sleep(15)
                check(failure.get()==null && player.playing && player.position>previous) {
                    "AudioTrack did not advance: ${failure.get()} ${player.position}/$previous" }
                return synchronized(lock) {
                    check(blocks>=28) { "Only $blocks PCM writes arrived" }
                    sums.map{it/16}
                }
            }
            val dry=measure(unboosted,true)
            val plus=measure(both)
            val cutBass=measure(noBass)
            val cutDrums=measure(noDrums)
            val withEq=measure(prime)
            player.stop()
            fun db(values:List<Double>,reference:List<Double>,index:Int) =
                20*kotlin.math.log10((values[index]/values[1])/(reference[index]/reference[1]))
            val bassDb=db(plus,dry,0)
            val drumsDb=db(plus,dry,2)
            check(bassDb>4.0 && drumsDb>4.0) { "Boosts cancelled: bass=$bassDb dB, drum=$drumsDb dB" }
            check(abs(db(cutBass,dry,0))<1.0 && db(cutBass,dry,2)>4.0) { "Bass OFF changed drums: $cutBass" }
            check(abs(db(cutDrums,dry,2))<1.0 && db(cutDrums,dry,0)>4.0) { "Drum OFF changed bass: $cutDrums" }
            check(abs(db(withEq,plus,0))>1.0 && db(withEq,dry,2)>3.5) { "Manual EQ did not remain independent: $withEq" }
            val peak=checkExport(song,null,prime,format) {}
            file.outputStream().use { encodeMix(it,song,null,prime,format) {} }
            val decoded=AudioImport.read(targetContext,Uri.fromFile(file)) {}
            check(decoded.frames==frames && decoded.channels==1 && decoded.samples[0].any{abs(it)>.12f})
            receipt.putString("stream","Original stem boosts and manual EQ switched independently on one AudioTrack. "+
                "Relative projection: bass +$bassDb dB, drums +$drumsDb dB. WAV24 reopened: ${decoded.frames} frames; peak=$peak.\n")
            finish(Activity.RESULT_OK,receipt)
        } catch(e:Throwable) {
            receipt.putString("stream",e.stackTraceToString())
            finish(Activity.RESULT_CANCELED,receipt)
        } finally {
            scope.cancel()
            file.delete()
        }
    }

    private fun checkMultiVocoderPlayback(veilC:Boolean=false) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val result = Bundle()
        try {
            val rate = 24_000
            val signal = AudioData(arrayOf(FloatArray(rate * 60) { frame ->
                val phase = 2.0 * Math.PI * frame / 512
                (.3 * kotlin.math.sin(5 * phase) + .16 * kotlin.math.sin(10 * phase) +
                    .08 * kotlin.math.sin(15 * phase)).toFloat()
            }), rate)
            val failure = java.util.concurrent.atomic.AtomicReference<String>()
            val lock = Any()
            var blocks = 0
            val sums = DoubleArray(3)
            val player = AudioPlayer(scope) { samples, count ->
                synchronized(lock) {
                    blocks++
                    // Discard old buffered PCM and allow both filter and mix ramp to settle.
                    if (blocks in 26..49) for (i in 1 until count) {
                        val v = samples[i].toDouble()
                        val d = v - samples[i - 1]
                        sums[0] += v * v
                        sums[1] += d * d
                        sums[2] += abs(v)
                    }
                }
            }
            val original = VoiceScene.CLASSIC.apply(Fx())
                .withVoicePrimary(amount = .70f)
                .withVoiceSlot(0, VoiceScene.ROBOT.toVoiceSlot(.65f))
                .withVoiceSlot(1, (if(veilC) VoiceScene.MELODY_VEIL else VoiceScene.FILTER).toVoiceSlot(.95f))
            fun measure(label: String, settings: Fx, start: Boolean = false): List<Double> {
                val priorPosition = player.position
                synchronized(lock) {
                    player.settings = settings
                    blocks = 0
                    sums.fill(0.0)
                }
                if (start) player.start(signal, null, error = failure::set)
                val deadline = System.nanoTime() + 60_000_000_000L
                while (synchronized(lock) { blocks < 49 } && System.nanoTime() < deadline) {
                    check(failure.get() == null) { failure.get().orEmpty() }
                    Thread.sleep(10)
                }
                check(player.playing && player.position > priorPosition) {
                    "$label did not advance the existing AudioTrack: ${player.position}/$priorPosition"
                }
                return synchronized(lock) {
                    check(blocks >= 49) { "$label did not write enough PCM ($blocks blocks)" }
                    check(sums[0].isFinite() && sums[0] > 0.0001) { "$label wrote silent or non-finite PCM" }
                    sums.toList()
                }
            }
            fun different(from: List<Double>, to: List<Double>, label: String) {
                val change = from.zip(to).maxOf { (a, b) -> abs(a - b) / maxOf(a, b, 1e-9) }
                check(change > .01) { "$label did not change PCM by 1% (observed $change; $from -> $to)" }
            }
            val all = measure("A+B+C", original, start = true)
            val slotC = checkNotNull(original.extraVoiceSlots()[1])
            val withoutC = original.withVoiceSlot(1, slotC.copy(enabled = false))
            val cOff = measure("A+B", withoutC)
            different(all, cOff, "C off")
            val primaryEdit = original.copy(character = VoiceCharacter(synth = 1f, formant = .8f),
                conversion = original.conversion.copy(strength = .15f, brightness = -.75f))
            val edited = measure("A edited while B and C stay enabled", primaryEdit)
            different(all, edited, "A strength and tone")
            val slotB = checkNotNull(primaryEdit.extraVoiceSlots()[0])
            val bReduced = measure("B mix reduction while A and C stay enabled",
                primaryEdit.withVoiceSlot(0, slotB.copy(amount = .10f)))
            different(edited, bReduced, "B mix reduction")
            player.stop()
            result.putString("stream", "Three active vocoders (veilC=$veilC); C bypass, A tone/strength, and B weight " +
                "each changed non-silent PCM in one continuously advancing AudioTrack stream.\n")
            finish(Activity.RESULT_OK, result)
        } catch (error: Throwable) {
            result.putString("stream", error.stackTraceToString())
            finish(Activity.RESULT_CANCELED, result)
        } finally {
            scope.cancel()
        }
    }

    private fun checkDedicatedVocalEffects() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val receipt = Bundle()
        val file = File(targetContext.cacheDir,"vocalfx173.wav")
        try {
            val rate=24000
            val frames=rate*8
            val voice=AudioData(arrayOf(FloatArray(frames) { (.31*kotlin.math.sin(2*Math.PI*219*it/rate)).toFloat() }),rate)
            val backing=AudioData(arrayOf(FloatArray(frames) { (.14*kotlin.math.sin(2*Math.PI*487*it/rate)).toFloat() }),rate)
            val fx=Fx(bypass=true,backing=1f,sourceBeatBpm=114,sourceBeatStartSeconds=.23,
                post=PostSettings(target=FxTarget.BACKING,chopOn=true,chop=1f,crushOn=true,crush=1f,crushBits=6,crushHold=4))
            val probe=FloatArray(512)
            val processed=FloatArray(512)
            LiveDsp(voice,backing).floatBlock(rate/4,512,fx,processed)
            LiveDsp(voice,backing).floatBlock(rate/4,512,fx.copy(wholeMixInput=true),probe)
            check(probe.indices.any { abs(probe[it]-processed[it])>.06f })
            check(probe.indices.all { abs(probe[it]-voice.samples[0][rate/4+it]-backing.samples[0][rate/4+it])<1e-5f })
            val count=java.util.concurrent.atomic.AtomicInteger()
            val error=java.util.concurrent.atomic.AtomicReference<String>()
            val player=AudioPlayer(scope) { samples,n ->
                if(samples.take(n).all(Float::isFinite)) count.addAndGet(n)
            }
            player.settings=fx
            player.start(voice,backing,error=error::set)
            val limit=System.nanoTime()+45_000_000_000L
            while(count.get()<8192 && error.get()==null && System.nanoTime()<limit) Thread.sleep(20)
            check(count.get()>=8192 && player.position>0 && error.get()==null) { "AudioTrack: ${error.get()} ${count.get()}" }
            player.stop()
            val spec=ExportSpec(ExportFormat.WAV24,vocalOnly=true)
            file.outputStream().use { encodeMix(it,voice,backing,fx,spec) {} }
            val decoded=AudioImport.read(targetContext,Uri.fromFile(file)) {}
            check(decoded.frames==frames && decoded.channels==1)
            check((rate/4 until rate/4+512).any { abs(decoded.samples[0][it]-voice.samples[0][it])>.06f })
            receipt.putString("stream","PASS: Chop and Crush reached ${count.get()} AudioTrack samples on a vocal stem; intact mix dry. Vocal-only WAV24 reopened (${decoded.frames} frames).\n")
            finish(Activity.RESULT_OK,receipt)
        } catch(error:Throwable) {
            receipt.putString("stream",error.stackTraceToString())
            finish(Activity.RESULT_CANCELED,receipt)
        } finally {
            scope.cancel()
            file.delete()
        }
    }

    private fun checkLiveEditing() {
        val scope = CoroutineScope(SupervisorJob()+Dispatchers.Main)
        val result = Bundle()
        try {
            val rate = 24000
            val vocal = AudioData(arrayOf(FloatArray(rate*4) { if (it < rate) .11f else -.11f }),rate)
            val backing = AudioData(arrayOf(FloatArray(rate*2) { if (it < rate/2) .05f else -.05f }),rate/2)
            val first = java.util.concurrent.atomic.AtomicInteger()
            val sought = java.util.concurrent.atomic.AtomicInteger()
            val updated = java.util.concurrent.atomic.AtomicInteger()
            val failure = java.util.concurrent.atomic.AtomicReference<String>()
            val player = AudioPlayer(scope) { pcm, count ->
                for (i in 0 until count) {
                    val x=pcm[i]
                    if (x in .157f.. .163f) first.incrementAndGet()
                    if (x in -.163f.. -.157f) sought.incrementAndGet()
                    if (x in -.070f.. -.042f) updated.incrementAndGet()
                }
            }
            val neutral = Fx(bypass=true,backing=1f)
            player.settings = neutral
            fun await(label:String, ready: ()->Boolean) {
                val timeout=System.nanoTime()+50_000_000_000L
                while(!ready() && System.nanoTime()<timeout) {
                    check(failure.get()==null) { failure.get().orEmpty() }
                    Thread.sleep(12)
                }
                check(player.playing && ready()) { "$label at ${player.position}" }
            }
            player.start(vocal,backing,error=failure::set)
            await("initial synchronized PCM") { first.get()>1500 && player.position in 512 until rate }
            player.loop = PlaybackLoop(rate+rate/4,2*rate)
            player.seek(rate+rate/2)
            await("in-stream seek synchronized PCM") { sought.get()>1400 && player.position >= rate+rate/2 }
            val prior=player.position
            player.settings=neutral.copy(master=MasterSettings(output=.25f))
            await("settings changed on the same timeline") { updated.get()>1200 }
            check(player.position >= rate+rate/4 && prior >= rate+rate/2)
            val history=updated.get()
            await("A-B wraps and keeps rendering") { updated.get()-history > rate }
            check(player.position in (rate+rate/4)..(2*rate))
            player.compareOriginal=true
            val reference=sought.get()
            await("original comparison keeps playing") { sought.get()-reference>1200 }
            player.stop()
            result.putString("stream","Same stream: seek, synchronized stems, internal A-B wraps, live output change, original compare passed.\n")
            finish(Activity.RESULT_OK,result)
        } catch(t:Throwable) {
            result.putString("stream",t.stackTraceToString())
            finish(Activity.RESULT_CANCELED,result)
        } finally { scope.cancel() }
    }

    private fun checkPlaybackControls() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val output = Bundle()
        try {
            val rate = 24000
            val frames = 2 * rate
            val midi = File(targetContext.cacheDir,"audit14.mid").inputStream().use { MidiAudio.read(it) }
            val synth = MidiAudio.synthesize(midi)
            val signal = AudioData(arrayOf(FloatArray(frames) { i ->
                if (i < frames / 2) .1f else -.1f
            }), rate)
            val firstSample = java.util.concurrent.atomic.AtomicReference<Float>()
            val samplesWritten = java.util.concurrent.atomic.AtomicInteger()
            val failure = java.util.concurrent.atomic.AtomicReference<String>()
            val player = AudioPlayer(scope) { samples, count ->
                firstSample.compareAndSet(null, samples[0])
                samplesWritten.addAndGet(count)
            }
            player.settings = Fx(bypass = true)
            fun await(label: String, condition: () -> Boolean) {
                val deadline = System.nanoTime() + 70_000_000_000L
                while (!condition() && System.nanoTime() < deadline) {
                    check(failure.get() == null) { failure.get() ?: "" }
                    Thread.sleep(10)
                }
                check(condition()) { "$label timed out at ${player.position}" }
            }
            player.start(signal, null, error = failure::set)
            await("pause point") { player.playing && player.position in 960..(rate/2) }
            player.stop()
            val pause = player.position
            Thread.sleep(80)
            check(!player.playing && player.position == pause)
            player.start(signal, null, error = failure::set)
            await("resume") { player.position > pause }
            player.stop()
            Thread.sleep(100)
            firstSample.set(null)
            player.position = 3*rate/2
            player.start(signal, null, error = failure::set)
            await("seek") { firstSample.get() != null }
            check(firstSample.get() < -.01f)
            player.stop()
            Thread.sleep(100)
            player.position = 0
            player.repeat = true
            samplesWritten.set(0)
            player.start(signal, null, error = failure::set)
            await("repeat") { samplesWritten.get() > frames + 2048 }
            player.stop()
            player.repeat = false
            player.position = 0
            firstSample.set(null)
            player.start(synth, null, error = failure::set)
            await("MIDI playback") { !player.playing && player.position == synth.frames }
            output.putString("stream","Pause, resume, seek sample, repeat and MIDI AudioTrack playback passed.\n")
            finish(Activity.RESULT_OK,output)
        } catch (t: Throwable) {
            output.putString("stream",t.stackTraceToString())
            finish(Activity.RESULT_CANCELED,output)
        } finally {
            scope.cancel()
        }
    }

    private fun captureClassic() {
        val result = Bundle()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        try {
            val directory = File(targetContext.cacheDir, "classic-check")
            val input = File(directory, "input.wav").inputStream().use { WavAudio.read(it, directory) }
            val receipts = mutableListOf<String>()
            for (wave in listOf(ExternalCarrier.SAW,ExternalCarrier.PULSE,ExternalCarrier.ADDITIVE)) {
                val file = File(directory, "${wave.name.lowercase()}.f32")
                java.io.DataOutputStream(file.outputStream().buffered()).use { out ->
                    val player = AudioPlayer(scope) { buffer, count ->
                        for (i in 0 until count) out.writeInt(Integer.reverseBytes(buffer[i].toRawBits()))
                    }
                    val preset = Presets.classic(Fx())
                    player.settings = preset.copy(conversion = preset.conversion.copy(wave = wave))
                    val failure = java.util.concurrent.atomic.AtomicReference<String>()
                    player.start(input, null, error = failure::set)
                    val limit = System.nanoTime() + 120_000_000_000L
                    while (player.playing && System.nanoTime() < limit) Thread.sleep(25)
                    if (player.playing) {
                        player.stop()
                        error("Playback timed out for $wave")
                    }
                    check(failure.get() == null) { failure.get() ?: "" }
                    check(player.position == input.frames)
                }
                check(file.length() == input.frames.toLong() * input.channels * 4)
                val receipt = "$wave ${input.frames} frames ${file.length()} bytes written to AudioTrack"
                receipts += receipt
                sendStatus(2, Bundle().apply { putString("stream", "$receipt\n") })
            }
            result.putString("stream", receipts.joinToString("\n") + "\n")
            finish(Activity.RESULT_OK, result)
        } catch (e: Throwable) {
            result.putString("stream", e.stackTraceToString())
            finish(Activity.RESULT_CANCELED, result)
        } finally {
            scope.cancel()
        }
    }

}
