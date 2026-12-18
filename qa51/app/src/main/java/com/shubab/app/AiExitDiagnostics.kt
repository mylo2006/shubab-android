package com.shubab.app

import android.app.ActivityManager
import android.os.Build
import android.content.Context
import android.util.Log

/** Records only this app's exception types and code locations, never chats, media, or exception messages. */
internal object AiExitDiagnostics {
    private const val PREFS = "shubab_ai_local_diagnostics"
    private const val REPORT = "last_ai_exception"
    @Volatile private var armed = false
    private var installed = false

    @Synchronized fun install(context: Context) {
        if(installed)return
        val prior=Thread.getDefaultUncaughtExceptionHandler()?:return
        val prefs=context.applicationContext.getSharedPreferences(PREFS,Context.MODE_PRIVATE)
        Thread.setDefaultUncaughtExceptionHandler { thread,error ->
            if(armed)runCatching {
                prefs.edit().putString(REPORT,renderException(error)).commit()
            }
            prior.uncaughtException(thread,error)
        }
        installed=true
    }

    internal fun renderException(error:Throwable):String {
        val cause=generateSequence(error){it.cause?.takeUnless{c->c===it}}.take(4).last()
        val frames=cause.stackTrace.asSequence().filter{
            it.className.startsWith("com.shubab.app.") ||
                it.className.startsWith("androidx.compose.") ||
                it.className.startsWith("android.view.")
        }.take(6).map{"${it.className}.${it.methodName}:${it.lineNumber}"}.toList()
        return (listOf(cause.javaClass.name)+frames).joinToString("\n")
    }

    fun enter(){armed=true}
    fun leave(){armed=false}

    fun recoverableUiError(site:String,error:RuntimeException){
        Log.w("ShubabAiLayout","$site: ${error.javaClass.simpleName}")
    }

    fun read(context:Context):String?{
        val exception=context.getSharedPreferences(PREFS,Context.MODE_PRIVATE).getString(REPORT,null)
        val exit=if(Build.VERSION.SDK_INT>=30) runCatching {
            val am=context.getSystemService(ActivityManager::class.java)?:return@runCatching null
            val result=am.getHistoricalProcessExitReasons(context.packageName,0,12).firstOrNull{
                it.processName==context.packageName && (it.reason in setOf(3,4,5,6,17) ||
                    it.description.orEmpty().contains("MemoryLimiter:AnonSwap"))
            }?:return@runCatching null
            when {
                result.reason==17||result.description.orEmpty().contains("MemoryLimiter:AnonSwap")->"Android 메모리 제한"
                result.reason==3->"메모리 부족"
                result.reason==4->"앱 실행 오류"
                result.reason==5->"네이티브 실행 오류"
                result.reason==6->"앱 응답 중지"
                else->null
            }
        }.getOrNull() else null
        if(exception==null&&exit==null)return null
        return listOfNotNull("SHUBAB QA58 · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",exit,exception)
            .joinToString("\n")
    }
}
