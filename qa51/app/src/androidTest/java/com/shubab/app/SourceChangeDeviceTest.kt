package com.shubab.app

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import java.io.File
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/** Uses the exact Activity import callback, without depending on any specific system file picker. */
internal object SourceChangeDeviceTest {
    fun run(test: Instrumentation, removeBacking: Boolean = false) {
        val receipt = Bundle()
        var activity: MainActivity? = null
        var outcome = Activity.RESULT_CANCELED
        val context = test.targetContext
        val folder = File(context.cacheDir, "source-change-175")
        try {
            folder.mkdirs()
            val original = Uri.fromFile(File(folder, "first-complete-song.wav").also {
                it.writeBytes(WavAudio.writePcm16(makeOriginal(test)))
            })
            val solo = Uri.fromFile(File(folder, "new-vocal-only.wav").also {
                it.writeBytes(WavAudio.writePcm16(makeSolo()))
            })
            val custom = Uri.fromFile(File(folder, "old-rhythm-reference.wav").also {
                it.writeBytes(WavAudio.writePcm16(makeOriginal(test)))
            })
            // Prevent a previous test's persisted URI from making this case ambiguous.
            context.getSharedPreferences("studio16-project", 0).edit().remove("session").commit()
            val live = test.startActivitySync(Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
            activity = live

            fun invoke(name: String, signature: Array<Class<*>>, vararg args: Any?): Any? =
                MainActivity::class.java.getDeclaredMethod(name, *signature).also {
                    it.isAccessible = true
                }.invoke(live, *args)
            fun get(name: String) = invoke("get$name", emptyArray())
            fun setUri(name: String, uri: Uri) = invoke("set$name", arrayOf(Uri::class.java), uri)
            fun main(block: () -> Unit) {
                var failed: Throwable? = null
                test.runOnMainSync { try { block() } catch (error: Throwable) { failed = error } }
                failed?.let { throw it }
            }
            fun openAudio(uri: Uri, target: Int) {
                main { invoke("load", arrayOf(Uri::class.java, Int::class.javaPrimitiveType!!),uri,target) }
            }
            fun current(label: String, ready: () -> Boolean) {
                val until = SystemClock.uptimeMillis() + 55_000
                while (SystemClock.uptimeMillis() < until) {
                    var finished = false
                    main { finished = ready() }
                    if (finished) return
                    SystemClock.sleep(75)
                }
                error("Timed out: $label")
            }

            openAudio(original, 2)
            current("first complete song loaded and analyzed") {
                get("VocalName") == "first-complete-song.wav" && get("BoostSource") != null &&
                    get("SongGuide") != null
            }
            main {
                val old = get("SongGuide") as FollowMap
                check(old.tracks[0].isNotEmpty()) { "Complete-song fixture produced no bass evidence" }
                check((1..3).any { old.tracks[it].isNotEmpty() }) { "Complete-song fixture produced no drum evidence" }
                // Seed recognizable values and imported references that must not leak to song two.
                // Also seed manual edits; a different song must reset these, not just automatic gains.
                val before = get("Fx") as Fx
                val manual = SourceMatchSelection.record(before,before.copy(
                    rhythm = before.rhythm.copy(bpm = 134, startSeconds = .125),
                    originalBoost = before.originalBoost.change(true,amount=4.25f),
                ))
                val withPreviousAuto = manual.copy(
                    originalBoost = manual.originalBoost.change(true,enabled=true).change(false,enabled=true,amount=10.5f),
                    post = manual.post.copy(chopOn=true,crushOn=true,reverbOn=true,chop=.99f),
                    master = manual.master.copy(deEss=.72f, width=.76f),
                    bypass=false, voiceSlots=listOf(VoiceScene.CLASSIC.toVoiceSlot().copy(enabled=true)),
                    songSpeed = 1.15f,
                    rhythm = manual.rhythm.copy(bass = manual.rhythm.bass.copy(mode=FollowMode.SOURCE),
                        beat = manual.rhythm.beat.copy(mode=FollowMode.SOURCE,clarity=.91f)),
                )
                invoke("setFx",arrayOf(Fx::class.java),withPreviousAuto)
                invoke("setEffects",arrayOf(StudioEffects::class.java),
                    StudioEffects(enabled=true,voice=true,post=true,eq=true,quality=true,bass=true,beat=true))
                setUri("BassRef",custom)
                setUri("BeatRef",custom)
                setUri("OriginalBassUri",custom)
                setUri("OriginalDrumsUri",custom)
            }

            if (removeBacking) {
                // Start with a vocal and a separate backing; full mix has different semantics.
                openAudio(solo, 3)
                current("vocal only before adding backing") {
                    get("VocalName") == "new-vocal-only.wav" && get("SongGuide") != null
                }
                openAudio(original, 1)
                current("backing present before removal") {
                    get("BackingName") == "first-complete-song.wav" && get("SongGuide") != null &&
                        get("BoostSource") != null
                }
                main {
                    val before=get("Fx") as Fx
                    val edited=SourceMatchSelection.record(before,before.copy(
                        master=before.master.copy(deEss=.63f),songSpeed=1.15f,
                        post=before.post.copy(reverbOn=true,reverb=.37f)))
                    invoke("setFx",arrayOf(Fx::class.java),edited)
                    setUri("BassRef",custom)
                    setUri("BeatRef",custom)
                    setUri("OriginalBassUri",custom)
                    setUri("OriginalDrumsUri",custom)
                    invoke("removeBackingTrack",emptyArray())
                    check(get("Backing")==null && get("BassRef")==null && get("BeatRef")==null)
                    check(get("OriginalBassUri")==null && get("OriginalDrumsUri")==null)
                    check(get("SongGuide")==null && get("SourceMatch")==null) { "Old analysis was still published" }
                    val kept=get("Fx") as Fx
                    check(kept.master.deEss==.63f && kept.post.reverbOn && kept.post.reverb==.37f && kept.songSpeed==1.15f) {
                        "Remove backing should preserve unrelated edits to the remaining vocal"
                    }
                }
                current("vocal remains and analysis settles") {
                    get("Backing")==null && get("BoostSource")==null && get("SongGuide")!=null
                }
                main {
                    val fresh=get("SongGuide") as FollowMap
                    check(fresh.tracks.all{it.isEmpty()}) { "Old instrument events reappeared" }
                    check(get("BassRef")==null && get("BeatRef")==null)
                    val output=invoke("renderSettings",emptyArray()) as Fx
                    check(!output.originalBoost.bassOn && !output.originalBoost.drumsOn)
                }
                receipt.putString("stream","BACKING_REMOVAL_PASS references cleared; guide settles vocal-only; unrelated edits retained\n")
                outcome=Activity.RESULT_OK
                return
            }

            openAudio(solo, 3)
            current("second track identified as unaccompanied vocal") {
                get("VocalName") == "new-vocal-only.wav" && get("BoostSource") == null &&
                    get("SongGuide") != null
            }
            main {
                check(get("Backing") == null) { "Previous backing remained attached" }
                check(get("BassRef") == null && get("BeatRef") == null) { "Old custom references remained" }
                check(get("OriginalBassUri") == null && get("OriginalDrumsUri") == null) {
                    "Old original stem references remained"
                }
                val guide = get("SongGuide") as? FollowMap
                check(guide == null || guide.tracks.all { it.isEmpty() }) {
                    "Instrument event guide present on unaccompanied vocal"
                }
                val match = get("SourceMatch") as? SourceMatch
                check(match?.bass == null && match?.drums == null) { "Instrument fit survived source swap" }
                val after = get("Fx") as Fx
                val render = invoke("renderSettings", emptyArray()) as Fx
                check(!render.originalBoost.bassOn && !render.originalBoost.drumsOn) {
                    "Vocal-only playback/export inherited the previous original stem switches"
                }
                check(after.originalBoost == OriginalBoostSettings()) { "Old original boost settings carried over" }
                check(after.post == PostSettings() && after.master == MasterSettings() && after.bypass &&
                    after.voiceSlots.isEmpty() && after.songSpeed == 1f && after.clips.isEmpty()) {
                    "Previous EQ/quality, chorus/Chop/Crush/reverb, vocoder, speed or clips were not reset"
                }
                check(get("Effects") == StudioEffects()) { "Previously armed effect switches remained on" }
                check(after.sourceManual.orEmpty().isEmpty()) { "Old manual locks carried over" }
                check(after.rhythm.bass.mode != FollowMode.SOURCE && after.rhythm.beat.mode != FollowMode.SOURCE) {
                    "Old automatically selected source modes carried over"
                }
                check(after.rhythm.bpm == RhythmSettings().bpm && after.rhythm.startSeconds == 0.0) {
                    "Previous manual tempo/beat offset carried over"
                }
                val currentAudio=get("Vocal") as AudioData
                val rendered=FloatArray(currentAudio.frames)
                val renderer=LiveDsp(currentAudio)
                val block=FloatArray(512)
                for(begin in 0 until currentAudio.frames step 512) {
                    val n=min(512,currentAudio.frames-begin)
                    renderer.floatBlock(begin,n,render,block)
                    block.copyInto(rendered,begin,0,n)
                }
                check(rendered.indices.all { kotlin.math.abs(rendered[it]-currentAudio.samples[0][it]) < 1e-6f }) {
                    "Fresh vocal playback does not match the untreated input"
                }
            }
            receipt.putString("stream", "\nPASS sourcechange175: complete mix -> new vocal-only; new title, refs cleared, all prior switches/automatic and manual edits reset, new vocal PCM dry.\n")
            outcome = Activity.RESULT_OK
        } catch (failure: Throwable) {
            receipt.putString("stream","\n${failure.stackTraceToString()}\n")
        } finally {
            activity?.let { opened -> test.runOnMainSync { opened.finish() } }
            test.finish(outcome, receipt)
        }
    }

    private const val rate = 44100
    private fun makeOriginal(test: Instrumentation): AudioData {
        val assets = test.targetContext.assets
        fun kit(name: String) = assets.open("kit/$name.wav").use { WavAudio.read(it) }
        val kick = kit("Kick-Hard")
        val snare = kit("Snare-Hard")
        val pcm = FloatArray(5 * rate)
        fun add(src: AudioData, time: Double, level: Float) {
            val start = (time*rate).toInt()
            for (i in 0 until min(pcm.size-start, (src.frames.toLong()*rate/src.sampleRate).toInt())) {
                val j = (i.toLong()*src.sampleRate/rate).toInt()
                pcm[start+i] += src.samples[0][j] * level
            }
        }
        for (n in 0 until 8) {
            val time = .15+n*.55
            val start = (time*rate).toInt()
            val hz = listOf(48.0,55.0,60.0)[n%3]
            for (i in 0 until (rate*.32).toInt()) {
                val t=i.toDouble()/rate
                val envelope = min(1.0,t/.01)*min(1.0,(.32-t)/.025)
                pcm[start+i] += (.27*envelope*sin(2*PI*hz*t)).toFloat()
            }
            add(if(n%2==0) kick else snare,time,.58f)
        }
        return AudioData(arrayOf(pcm),rate)
    }

    private fun makeSolo(): AudioData = AudioData(arrayOf(FloatArray(rate*2) {
        val t=it.toDouble()/rate
        (.16*min(1.0,t/.025)*min(1.0,(2-t)/.07)*
            (sin(2*PI*245*t)+.25*sin(2*PI*490*t))).toFloat()
    }),rate)
}
