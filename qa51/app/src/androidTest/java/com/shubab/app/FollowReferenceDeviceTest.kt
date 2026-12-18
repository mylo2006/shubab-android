package com.shubab.app

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import java.io.File
import java.lang.reflect.InvocationTargetException
import kotlin.coroutines.Continuation
import kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn
import kotlin.math.*
import kotlin.random.Random
import kotlinx.coroutines.runBlocking

/** Exercises the Activity loader shared by guide import and saved-project restoration. */
internal object FollowReferenceDeviceTest {
    fun run(test:Instrumentation) {
        val receipt=Bundle()
        val context=test.targetContext
        var activity:MainActivity?=null
        val dir=File(context.cacheDir,"follow-reference-device").apply{mkdirs()}
        fun status(value:String)=test.sendStatus(2,Bundle().apply{putString("stream",value+"\n")})
        var result=Activity.RESULT_CANCELED
        try {
            status("FOLLOW_REFERENCE_BEGIN")
            val rate=16000
            val random=Random(23)
            val stem=FloatArray(rate*16) { i ->
                val step=(i/rate.toDouble()*3.15)
                ((random.nextFloat()-.5)*exp(-(step-floor(step))*12)).toFloat()
            }
            val source=AudioData(arrayOf(FloatArray(stem.size){i->.47f*stem[i]+.08f*sin(i*.063).toFloat()}),rate)
            fun wav(name:String,samples:FloatArray)=Uri.fromFile(File(dir,name).apply{
                writeBytes(WavAudio.writePcm16(AudioData(arrayOf(samples),rate)))
            })
            val good=wav("aligned.wav",stem)
            val shifted=wav("shifted.wav",FloatArray(stem.size){i->stem.getOrElse(i-1280){0f}})
            val midi=Uri.fromFile(File(dir,"guide.mid").apply {
                val map=FollowMap(arrayOf(emptyList(),listOf(Strike(.785,1f)),emptyList(),emptyList()),
                    doubleArrayOf(),emptyList(),emptyList())
                outputStream().use { map.writePart(it,false,InstrumentFx(),110) }
            })
            val live=test.startActivitySync(Intent(context,MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
            activity=live
            val method=MainActivity::class.java.getDeclaredMethod("loadReference",Uri::class.java,
                Boolean::class.javaPrimitiveType,AudioData::class.java,Continuation::class.java).also{it.isAccessible=true}
            suspend fun read(uri:Uri):Array<List<Strike>> = suspendCoroutineUninterceptedOrReturn { cont ->
                try { method.invoke(live,uri,false,source,cont) }
                catch(e:InvocationTargetException){ throw e.targetException }
            }
            runBlocking {
                val aligned=read(good)
                check((1..3).any{aligned[it].isNotEmpty()}) { "Expected audio drum guide events" }
                status("FOLLOW_REFERENCE_AUDIO_ALIGNED")
                val error=runCatching { read(shifted) }.exceptionOrNull()
                check(error is IllegalArgumentException && error.message.orEmpty().contains("타이밍")) { error?.stackTraceToString() ?: "Shifted audio was accepted" }
                status("FOLLOW_REFERENCE_AUDIO_SHIFT_REJECTED")
                val notes=read(midi)
                check(abs(notes[1].single().time-.785)<.001)
                status("FOLLOW_REFERENCE_MIDI_UNCHANGED")
            }
            receipt.putString("stream","FOLLOW_REFERENCE_DEVICE_PASS\n")
            result=Activity.RESULT_OK
        } catch(e:Throwable) {
            receipt.putString("stream",e.stackTraceToString())
        } finally {
            val live=activity
            if(live!=null) runCatching { test.runOnMainSync { live.finish() } }
            dir.deleteRecursively()
            test.finish(result,receipt)
        }
    }
}
