package com.shubab.app

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import android.os.SystemClock
import java.io.File
import java.security.MessageDigest

/** Isolated device invocation of the same guard used by manual import and saved-session reopening. */
internal object StemBoostGuardDevice {
    private val digests=mapOf(
        "Grunge-mix.wav" to "04525544158c988648067badc830485b8cf159cf4f72e9cc0b48b1654176fc91",
        "Grunge-bass.wav" to "4a0f23520048eee472ebc15105a8f51cffab4f9aac0d38f32328c24f24f7ac1b",
        "Grunge-drums.wav" to "b2be3cb850ac52f405d705c54f567d85a2a0eb6c488437277615579ff36d4f48",
    )

    fun run(test:Instrumentation) {
        val receipt=Bundle()
        val directory=File(test.targetContext.cacheDir,"device-fixtures")
        fun line(s:String)=test.sendStatus(2,Bundle().apply{putString("stream",s+"\n")})
        fun source(name:String):AudioData {
            val file=File(directory,name)
            val sha=MessageDigest.getInstance("SHA-256")
            file.inputStream().buffered().use { input ->
                val buffer=ByteArray(65536)
                while(true) {
                    val n=input.read(buffer)
                    if(n<0) break
                    sha.update(buffer,0,n)
                }
            }
            val digest=sha.digest().joinToString(""){"%02x".format(it.toInt() and 255)}
            check(digest==digests.getValue(name)) { "Unexpected fixture: $name" }
            return file.inputStream().use { WavAudio.read(it) }
        }
        try {
            line("STEM_GUARD_BEGIN")
            val mix=source("Grunge-mix.wav")
            check(mix.frames==1_845_768 && mix.sampleRate==44_100)
            for (lane in listOf("bass","drums")) {
                val original=source("Grunge-$lane.wav")
                check(original.frames==mix.frames && original.sampleRate==mix.sampleRate)
                val before=SystemClock.elapsedRealtime()
                StemBoostImportGuard.check(mix,original)
                line("STEM_GUARD_ALIGNED lane=$lane ms=${SystemClock.elapsedRealtime()-before}")
                val lag=(mix.sampleRate*.055).toInt()
                val shifted=AudioData(Array(original.channels){ ch ->
                    val data=FloatArray(original.frames)
                    val input=original.samples[ch]
                    for(i in lag until data.size) data[i]=input[i-lag]
                    data
                }, original.sampleRate)
                val start=SystemClock.elapsedRealtime()
                val result=runCatching { StemBoostImportGuard.check(mix,shifted) }.exceptionOrNull()
                check(result is IllegalArgumentException && result.message.orEmpty().contains("타이밍"))
                line("STEM_GUARD_OFFSET_REJECTED lane=$lane shift_frames=$lag ms=${SystemClock.elapsedRealtime()-start}")
            }
            receipt.putString("stream","STEM_GUARD_DEVICE_PASS 2 untouched accepted, 2 same-length shifts rejected\n")
            test.finish(Activity.RESULT_OK,receipt)
        } catch(e:Throwable) {
            receipt.putString("stream",e.stackTraceToString())
            test.finish(Activity.RESULT_CANCELED,receipt)
        }
    }
}
