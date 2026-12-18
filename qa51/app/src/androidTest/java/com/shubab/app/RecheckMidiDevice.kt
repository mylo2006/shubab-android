package com.shubab.app

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import java.io.DataInputStream
import java.io.File
import kotlinx.coroutines.Job
import kotlin.math.*

internal object RecheckMidiDevice {
    fun run(test:Instrumentation) {
        val receipt=Bundle()
        val context=test.targetContext
        var outcome=Activity.RESULT_CANCELED
        var activity:MainActivity?=null
        val dir=File(context.cacheDir,"recheck-midi").apply { mkdirs() }
        val outputDir=File(context.cacheDir,"shared_audio/recheck-midi").apply { mkdirs() }
        fun report(line:String)=test.sendStatus(2,Bundle().apply { putString("stream",line+"\n") })
        try {
            report("RECHECK_BEGIN")
            val rate=16000
            val input=FloatArray(rate*14)
            for (n in 0 until 25) {
                val at=.18+n*.54
                val start=(at*rate).roundToInt()
                val pitch=if(n%2==0) 220.0 else 261.625565
                for (j in 0 until (rate*.38).toInt()) {
                    val t=j.toDouble()/rate
                    val hit=(.7*sin(2*PI*105*t)+.3*sin(2*PI*1900*t))*exp(-95*t)
                    val tone=sin(2*PI*pitch*t)*min(1.0,t/.035)*min(1.0,(.38-t)/.035)*.14
                    input[start+j]=(hit+tone).toFloat()*.75f
                }
            }
            val wav=File(dir,"source.wav").apply { writeBytes(WavAudio.writePcm16(AudioData(arrayOf(input),rate))) }
            context.getSharedPreferences("studio16-project",0).edit().remove("session").commit()
            val live=test.startActivitySync(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
            activity=live
            fun field(name:String)=MainActivity::class.java.getDeclaredField(name).also { it.isAccessible=true }
            fun method(name:String,vararg args:Class<*>)=MainActivity::class.java.getDeclaredMethod(name,*args).also { it.isAccessible=true }
            fun get(name:String):Any?=method("get"+name).invoke(live)
            fun onUi(block:()->Unit){
                var error:Throwable?=null
                test.runOnMainSync { try { block() } catch(t:Throwable) { error=t } }
                error?.let { throw it }
            }
            fun await(tag:String,ms:Long,condition:()->Boolean) {
                val end=SystemClock.uptimeMillis()+ms
                while(SystemClock.uptimeMillis()<end) {
                    var done=false; onUi{done=condition()}; if(done)return
                    SystemClock.sleep(140)
                }
                error("timeout at "+tag)
            }
            onUi { method("load",Uri::class.java,Int::class.javaPrimitiveType!!).invoke(live,Uri.fromFile(wav),2) }
            await("whole mix restore and analysis",110_000) {
                get("SongGuide") != null && (field("operation").get(live) as? Job)?.isCompleted != false
            }
            var first:MusicResult?=null
            var operation:Job?=null
            onUi {
                val initial=get("Result") as MusicResult
                check(initial.rhythmClockAnalyzed && initial.notes.isNotEmpty())
                first=initial
                method("setResult",MusicResult::class.java).invoke(live,initial.copy(bpm=199,rhythmClockAnalyzed=false,rhythmPulse=null))
                method("analyze").invoke(live)
                operation=field("operation").get(live) as Job
            }
            await("explicit again handler finishes",110_000) { operation?.isCompleted==true }
            var after:MusicResult?=null
            onUi { after=get("Result") as MusicResult }
            val analyzed=requireNotNull(after)
            check(analyzed.rhythmClockAnalyzed && analyzed.notes==first!!.notes &&
                analyzed.rhythmPulse==first!!.rhythmPulse && analyzed.bpm!=199)
            val timing=MidiExportTiming.forSource(analyzed)
            val file=File(dir,"roundtrip.mid")
            file.outputStream().use { MusicAnalysis.writeMidi(analyzed,it,timing) }
            DataInputStream(file.inputStream()).use { stream ->
                check(stream.readInt()==0x4d546864 && stream.readInt()==6)
                stream.skipBytes(6)
                check(stream.readInt()==0x4d54726b && stream.readInt()>7)
                check(stream.readInt()==0x00ff5103)
                val us=(stream.readUnsignedByte() shl 16) or (stream.readUnsignedByte() shl 8) or stream.readUnsignedByte()
                check(us==timing.microsPerBeat)
            }
            val notes=file.inputStream().use { MidiAudio.read(it) }
            check(notes.map { it.midi }==analyzed.notes.map { it.midi })
            val frames=notes.zip(analyzed.notes).maxOf { (a,b)->max(abs(a.start-b.start),abs(a.end-b.end)) }
            check(frames<.007)
            // Inject the synthetic OS result into the real registry. The guide export
            // is intentionally disarmed; only the melody CreateDocument target can write.
            // No user file picker or user-owned media is involved.
            val callbackFiles=List(2) { File(outputDir,"callback-$it.mid").also { f->f.delete() } }
            onUi {
                method("setGuideSource",AudioData::class.java).invoke(live,null)
                val registry=live.activityResultRegistry
                fun value(name:String)=ActivityResultRegistry::class.java.getDeclaredField(name)
                    .also { it.isAccessible=true }.get(registry)
                val contracts=value("keyToCallback") as Map<*,*>
                val codes=value("keyToRc") as Map<*,*>
                @Suppress("UNCHECKED_CAST")
                val launched=value("launchedKeys") as MutableList<String>
                val midiKeys=contracts.entries.filter { (_,entry)->
                    val envelope=requireNotNull(entry)
                    val contract=envelope.javaClass.getDeclaredMethod("getContract").also { it.isAccessible=true }
                        .invoke(envelope)
                    contract is ActivityResultContracts.CreateDocument &&
                        contract.createIntent(live,"test.mid").type=="audio/midi"
                }.map { it.key as String }
                check(midiKeys.size==2) { "Expected guide and melody registrations, saw ${midiKeys.size}" }
                for((index,key) in midiKeys.withIndex()) {
                    val uri=FileProvider.getUriForFile(live,"${live.packageName}.fileprovider",callbackFiles[index])
                    launched.add(key)
                    val reply=Intent().setData(uri).addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                    check(registry.dispatchResult(codes[key] as Int,Activity.RESULT_OK,reply))
                }
            }
            await("production CreateDocument callback writes to returned content URI",90_000) {
                (field("operation").get(live) as? Job)?.isCompleted==true &&
                    callbackFiles.count { it.isFile && it.length()>0 }==1
            }
            val fromCallback=callbackFiles.single { it.length()>0 }
            check(file.readBytes().contentEquals(fromCallback.readBytes()))
            report("RECHECK_CREATE_DOCUMENT registry=true contentUri=true fileBytes=${fromCallback.length()} exactWriterBytes=true visualChooser=false")
            report("RECHECK_HANDLER actual=private_analyze_via_reflection sourceClock=${analyzed.rhythmClockAnalyzed} bpm=${timing.bpm} accepted=${timing.fromSource}")
            report("RECHECK_MIDI writer=production_direct picker=false notes=${notes.size} max_delta_s=$frames")
            receipt.putString("stream","RECHECK_MIDI_DEVICE_PASS\n")
            outcome=Activity.RESULT_OK
        } catch(t:Throwable) {
            receipt.putString("stream",t.stackTraceToString())
        } finally {
            val a=activity
            if (a!=null) runCatching { test.runOnMainSync { a.finish() } }
            dir.deleteRecursively()
            outputDir.deleteRecursively()
            test.finish(outcome,receipt)
        }
    }
}
