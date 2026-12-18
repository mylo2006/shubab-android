package com.shubab.app

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import java.io.File
import kotlin.math.*

/** Uses the actual Compose composer and AudioTrack on a disposable QA installation. */
internal object AiNaturalDevice {
    fun run(test:Instrumentation) {
        val out=Bundle()
        var result=Activity.RESULT_CANCELED
        val ctx=test.targetContext
        val prefs=ctx.getSharedPreferences("studio16-project",0)
        val previous=prefs.getString("session",null)
        val audio=File.createTempFile("ai-vocoder-", ".wav",ctx.cacheDir)
        var live:Activity?=null
        try {
            val rate=22050
            val voice=FloatArray(rate*9){i->
                val t=i.toDouble()/rate
                ((.25*sin(2*PI*147*t)+.10*sin(2*PI*441*t))*(.55+.45*sin(2*PI*4*t))).toFloat()
            }
            audio.writeBytes(WavAudio.writePcm16(AudioData(arrayOf(voice),rate)))
            val fx=Fx(bypass=true)
            val name=audio.name
            val project=StudioProject.encode(ProjectTrack(Uri.fromFile(audio),name),null,false,fx,StudioEffects(),0.0)
            check(prefs.edit().putString("session",project).commit())
            live=test.startActivitySync(Intent(ctx,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            val ui=test.uiAutomation
            fun nodes():List<Node>{
                val r=mutableListOf<Node>()
                fun visit(n:Node){r.add(n);for(i in 0 until n.childCount)n.getChild(i)?.let(::visit)}
                ui.rootInActiveWindow?.let(::visit)
                return r
            }
            fun waitFor(label:String,exact:Boolean=false,scroll:Boolean=false):Node {
                val end=SystemClock.elapsedRealtime()+45000
                var tries=0
                do{
                    val all=nodes()
                    all.firstOrNull{n-> n.isVisibleToUser &&
                        listOfNotNull(n.text?.toString(),n.contentDescription?.toString()).any{
                            if(exact)it.trim()==label else label in it
                        }}?.let{return it}
                    if(scroll && ++tries%4==0)all.firstOrNull{it.isScrollable}?.performAction(Node.ACTION_SCROLL_FORWARD)
                    SystemClock.sleep(250)
                }while(SystemClock.elapsedRealtime()<end)
                error("Missing: $label / "+nodes().mapNotNull{it.text?.toString()}.takeLast(25))
            }
            fun tap(node:Node){
                var n=node
                while(!n.isClickable)n=n.parent?:error("No tap target: ${node.text}")
                check(n.performAction(Node.ACTION_CLICK))
            }
            fun send(line:String){
                val field=waitFor("음악 요청 입력",true)
                check(field.performAction(Node.ACTION_SET_TEXT, Bundle().apply{
                    putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,line)
                }))
                val send=waitFor("보내기",true)
                check(send.isEnabled)
                tap(send)
            }
            tap(waitFor("SHUBAB AI 3.1",false,true))
            send("가능한거 전부나열")
            waitFor("지금 할 수 있는 것")
            send("Eq를 어떻게 조정하는거 좋아")
            waitFor("자동으로 적용하진 않았어")
            send("보코더 걸지 마")
            waitFor("설정은 바꾸지 않았어")
            send("이곡을 보커더로 합성해줘")
            waitFor("작업 설정과 원곡은 바꾸지 않았어")
            waitFor("보코더 미리듣기 정지",true).let(::tap)
            check(prefs.getString("session",null)==project)
            send("드럼 세팅")
            waitFor("새 킥, 스네어, 하이햇을 원곡 위에 얹어요.")
            waitFor("자세한 사용법",true)
            send("드럼 설정 열어줘")
            waitFor("홈으로 돌아가기",true,true)
            waitFor("비트·드럼",false,true)
            out.putString("stream","AI_NATURAL_57_PASS: help, EQ advice, negation, vocal-stem preview, stop, project unchanged\n")
            result=Activity.RESULT_OK
        }catch(t:Throwable){out.putString("stream",t.stackTraceToString())}
        finally {
            live?.let{a->runCatching{test.runOnMainSync{a.finish()}}}
            prefs.edit().putString("session",previous).commit()
            audio.delete()
            test.finish(result,out)
        }
    }
}
