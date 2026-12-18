package com.shubab.app

import android.app.*
import android.content.Intent
import android.net.Uri
import android.os.IBinder
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

internal data class SplitProgress(val running:Boolean=false, val message:String="", val result:SavedStems?=null)

internal class StemService : Service() {
    companion object {
        val progress = MutableStateFlow(SplitProgress())
        const val CANCEL = "com.shubab.app.CANCEL_SPLIT"
        private const val CHANNEL = "stem-export"
        private const val ID = 37
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null
    private val notices get() = requireNotNull(getSystemService(NotificationManager::class.java))

    override fun onCreate() {
        super.onCreate()
        notices.createNotificationChannel(NotificationChannel(CHANNEL,"음원 분리",NotificationManager.IMPORTANCE_LOW))
    }

    private fun notification(message:String,running:Boolean): Notification {
        val open = PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val builder = Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("SHUBAB · 음원 분리").setContentText(message).setContentIntent(open)
            .setOnlyAlertOnce(true).setOngoing(running).setAutoCancel(!running)
        if(running) {
            val cancel=PendingIntent.getService(this,1,Intent(this,StemService::class.java).setAction(CANCEL),PendingIntent.FLAG_IMMUTABLE)
            builder.addAction(android.R.drawable.ic_menu_close_clear_cancel,"취소",cancel)
        }
        return builder.build()
    }

    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        if(intent?.action==CANCEL) {
            job?.cancel() ?: stopSelf()
            return START_NOT_STICKY
        }
        if(job!=null) return START_NOT_STICKY
        val uri=intent?.data ?: run { stopSelf(); return START_NOT_STICKY }
        val title=intent.getStringExtra("title") ?: "Audio"
        val folder=intent.getStringExtra("folder")?.let(Uri::parse)
        val forceLow=intent.getBooleanExtra("low",false)
        startForeground(ID,notification("준비 중",true))
        progress.value=SplitProgress(true,"분리 준비 중")
        job=scope.launch {
            try {
                val result=withContext(Dispatchers.Default) {
                    fun report(text:String) {
                        if(progress.value.message==text) return
                        progress.value=SplitProgress(true,text)
                        notices.notify(ID,notification(text,true))
                    }
                    val manager=requireNotNull(getSystemService(ActivityManager::class.java))
                    val memory=ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
                    val low=forceLow || manager.isLowRamDevice || memory.totalMem<=4L*1024*1024*1024 || memory.availMem<1200L*1024*1024
                    val source=AudioImport.read(this@StemService,uri) { ensureActive() }
                    val model=Separation.model(cacheDir,{ ensureActive() }) { report("모델 다운로드 · $it%") }
                    val pair=Separation.split(source,model,cacheDir,{ ensureActive() },low) { report("AI 분리 · $it%") }
                    report("두 트랙 저장 중")
                    StemStorage(this@StemService).save(folder,title,pair.first,pair.second) { ensureActive() }
                }
                progress.value=SplitProgress(message="분리 완료 · ${result.path}",result=result)
                notices.notify(ID+1,notification(progress.value.message,false))
            } catch(e:CancellationException) {
                progress.value=SplitProgress(message="분리를 취소했습니다.")
            } catch(e:OutOfMemoryError) {
                progress.value=SplitProgress(message="분리할 메모리가 부족합니다.")
            } catch(e:Exception) {
                progress.value=SplitProgress(message="분리 실패 · ${e.localizedMessage}")
            } finally {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId:Int,fgsType:Int) { job?.cancel(); stopSelf() }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }
    override fun onBind(intent:Intent?):IBinder?=null
}
