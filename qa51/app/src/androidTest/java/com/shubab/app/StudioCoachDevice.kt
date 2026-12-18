package com.shubab.app

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import java.io.File
import kotlin.math.PI
import kotlin.math.sin

/** Starts the real Compose UI in a disposable emulator. Input audio is generated locally. */
internal object StudioCoachDevice {
    fun run(test:Instrumentation) {
        val out=Bundle()
        var result=Activity.RESULT_CANCELED
        val ctx=test.targetContext
        val prefs=ctx.getSharedPreferences("studio16-project",0)
        val previous=prefs.getString("session",null)
        val audio=File.createTempFile("studio-coach-", ".wav",ctx.cacheDir)
        var live:Activity?=null
        try {
            val ui=test.uiAutomation
            fun nodes():List<Node> {
                val r=mutableListOf<Node>()
                fun visit(n:Node) { r.add(n); for(i in 0 until n.childCount)n.getChild(i)?.let(::visit) }
                ui.rootInActiveWindow?.let(::visit)
                return r
            }
            fun waitFor(label:String,exact:Boolean=false,clickable:Boolean=false):Node {
                val end=SystemClock.elapsedRealtime()+40_000
                do {
                    nodes().firstOrNull { n->n.isVisibleToUser && (!clickable||n.isEnabled) &&
                        listOfNotNull(n.text?.toString(),n.contentDescription?.toString()).any {
                            if(exact)it.trim()==label else label in it
                        } }?.let{return it}
                    SystemClock.sleep(250)
                } while(SystemClock.elapsedRealtime()<end)
                error("Missing: "+label+" / "+nodes().mapNotNull{it.text?.toString()}.takeLast(16))
            }
            fun tap(node:Node) {
                var n=node
                while(!n.isClickable)n=n.parent?:error("No tap target")
                check(n.performAction(Node.ACTION_CLICK))
            }
            fun send(line:String) {
                val f=waitFor("음악 요청 입력",true)
                check(f.performAction(Node.ACTION_SET_TEXT,Bundle().apply{
                    putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,line)
                }))
                tap(waitFor("보내기",true,clickable=true))
            }
            fun start():Activity=test.startActivitySync(Intent(ctx,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            check(prefs.edit().remove("session").commit())
            live=start()
            tap(waitFor("SHUBAB AI 3.1"))
            waitFor("음악 요청 입력",true)
            send("가능한거 전부나열")
            waitFor("곡을 안 열어도 사용설명서를 볼 수 있어.")
            send("리버브 사용법")
            waitFor("후단 효과를 켜고")
            test.runOnMainSync{live!!.finish()}
            test.waitForIdleSync()

            val rate=24_000
            val voice=FloatArray(rate*4){i->(.24*sin(2*PI*85*i/rate)).toFloat()}
            val pcm=WavAudio.writePcm16(AudioData(arrayOf(voice),rate))
            audio.writeBytes(pcm)
            val fx=Fx(bypass=true)
            val project=StudioProject.encode(ProjectTrack(Uri.fromFile(audio),audio.name),null,false,fx,StudioEffects(),0.0)
            check(prefs.edit().putString("session",project).commit())
            live=start()
            waitFor(audio.name)
            tap(waitFor("SHUBAB AI 3.1"))
            waitFor("보컬",true)
            send("EQ를 어떻게 조정하는거 좋아")
            waitFor("125 Hz 부근을 1 dB")
            send("드럼세팅 어떻게 해")
            waitFor("‘드럼 2dB 올려’")
            send("보코더 합성 하지 마")
            waitFor("설정은 그대로야.")
            send("이곡을 보커더로 합성해줘")
            waitFor("부드러운 멜로디 보코더 25% 혼합")
            check(nodes().none { it.text?.contains("적용 완료") == true })
            tap(waitFor("보정 적용",true,clickable=true))
            waitFor("적용 완료")
            check(audio.readBytes().contentEquals(pcm))
            out.putString("stream","COACH_UI_PASS: empty chat, help command, manual, measured EQ, drum advice, safe proposal/apply, unchanged source\n")
            result=Activity.RESULT_OK
        }catch(t:Throwable){
            out.putString("stream",android.util.Log.getStackTraceString(t))
        }finally{
            try { if(live!=null)test.runOnMainSync{live?.finish()} } catch(_:Throwable) {}
            prefs.edit().putString("session",previous).commit()
            audio.delete()
            test.finish(result,out)
        }
    }
}
