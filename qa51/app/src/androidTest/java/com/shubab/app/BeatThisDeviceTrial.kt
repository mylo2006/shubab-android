package com.shubab.app

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import android.os.Debug
import android.os.SystemClock
import java.io.File
import java.security.MessageDigest
import kotlin.math.abs

internal object BeatThisDeviceTrial {
    private const val MODEL="4dc27440b2226f5dd0bee4838b5e2a591ccd1caa86b02cb952435a870b5d89db"

    private const val INT8="cfe205c335c805115015bf1a11d12c02fb97c47d43519fb334ea3c47eba1cfbb"

    private const val WINDOW="23c6d6486ca2738b79570b6b4ab8ee6015578863b92bb2a41fc11cf28108051e"

    fun run(runner:Instrumentation, format:String) {
        val receipt=Bundle()
        fun line(s:String) { runner.sendStatus(2,Bundle().apply{putString("stream",s+"\n")}) }
        try {
            val path=File(runner.targetContext.cacheDir,"device-fixtures")
            val silence=AudioData(arrayOf(FloatArray(44100*2)),44100)
            check(BeatThisTrial.detect(silence,byteArrayOf()).beats.isEmpty())
            val (modelName,expectedName,hash)=when(format) {
                "beatThis181" -> Triple("beat_this_small0.onnx","punk-model-times.txt",MODEL)
                "beatThisInt8181" -> Triple("beat_this_small0_matmul_int8.onnx","punk-int8-times.txt",INT8)
                "beatThisWindow181" -> Triple("beat_this_small0_matmul_int8_trial_variable.onnx","punk-window-times.txt",WINDOW)
                else -> error("Invalid beat trial format")
            }
            val chunk=if(format=="beatThisWindow181") 750 else 1500
            val model=File(path,modelName).readBytes()
            check(MessageDigest.getInstance("SHA-256").digest(model).joinToString(""){"%02x".format(it.toInt() and 255)}==hash)
            val expected=File(path,expectedName).readLines().filter{it.isNotBlank()}.map{it.toDouble()}
            val pcm=File(path,"PunkBeatTrial.wav").inputStream().use{WavAudio.read(it)}
            val before=Debug.getPss()
            line("BEAT_TRIAL_BEGIN format=$format chunk_frames=$chunk pcm_frames=${pcm.frames} sample_rate=${pcm.sampleRate} pss_kb=$before")
            val start=SystemClock.elapsedRealtime()
            val result=BeatThisTrial.detect(pcm,model,chunkFrames=chunk,stage={ name ->
                line("BEAT_TRIAL_STAGE elapsed_ms=${SystemClock.elapsedRealtime()-start} $name")
            })
            val after=Debug.getPss()
            val n=result.beats.size
            val maxError=if(n==expected.size) (0 until n).maxOfOrNull{abs(result.beats[it]-expected[it])}?:1.0 else 1.0
            line("BEAT_TRIAL_RESULT beats=$n mel_frames=${result.frames} frontend_ms=${result.analysisMs} model_ms=${result.modelMs} elapsed_ms=${SystemClock.elapsedRealtime()-start} pss_before_kb=$before pss_after_kb=$after max_reference_error_s=$maxError")
            check(n==72 && n==expected.size && maxError<=.041)
            receipt.putString("stream","BEAT_TRIAL_PASS Android CPU; host reference parity\n")
            runner.finish(Activity.RESULT_OK,receipt)
        }catch(t:Throwable) {
            receipt.putString("stream","BEAT_TRIAL_FAIL ${t.stackTraceToString()}\n")
            runner.finish(Activity.RESULT_CANCELED,receipt)
        }
    }
}
