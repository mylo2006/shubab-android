package com.shubab.app
import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node

internal object EmptyChatSmoke {
    fun run(i:Instrumentation) {
        val b=Bundle()
        var result=Activity.RESULT_CANCELED
        try {
            i.startActivitySync(Intent(i.targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            val ui=i.uiAutomation
            ui.serviceInfo=ui.serviceInfo.apply{
                flags=flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            }
            fun find(label:String):Node {
                val deadline=SystemClock.elapsedRealtime()+40000
                fun visit(n:Node?):Node? {
                    if(n==null)return null
                    if(n.isVisibleToUser && (n.text?.toString()==label || n.contentDescription?.toString()==label))return n
                    for(j in 0 until n.childCount)visit(n.getChild(j))?.let{return it}
                    return null
                }
                do { visit(ui.rootInActiveWindow)?.let{return it};SystemClock.sleep(250) } while(SystemClock.elapsedRealtime()<deadline)
                error("No UI node: $label")
            }
            fun click(label:String) {
                var node=find(label)
                while(!node.isClickable)node=node.parent?:error("No clickable node: $label")
                check(node.performAction(Node.ACTION_CLICK))
            }
            fun send(line:String) {
                click("음악 요청 입력")
                val field=find("음악 요청 입력")
                check(field.performAction(Node.ACTION_SET_TEXT,Bundle().apply{
                    putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,line)
                }))
                click("보내기")
                find(line)
            }
            repeat(3) { round ->
                click("SHUBAB AI 3.1")
                find("음악 요청 입력")
                if(round==0){
                    send("소리가 너무 쨍해")
                    val reply="아래 + 버튼으로 완성곡을 먼저 열어 줘."
                    find(reply)
                    click("음악 요청 입력")
                    ui.waitForIdle(400,5000)
                    val window=ui.windows.firstOrNull{it.type==android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD}
                    if(window!=null){
                        val bounds=android.graphics.Rect().also{window.getBoundsInScreen(it)}
                        for(label in listOf("소리가 너무 쨍해",reply,"음악 요청 입력","보내기")){
                            val r=android.graphics.Rect().also{find(label).getBoundsInScreen(it)}
                            check(!r.isEmpty && r.bottom<=bounds.top){"IME overlap $label"}
                        }
                    }else b.putString("ime","keyboard unavailable: unverified")
                    i.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
                }
                if(round<2){
                    click("닫기")
                    ui.waitForIdle(250,10_000)
                }
            }
            b.putString("stream","EMPTY_CHAT_ENTRY_PASS\n")
            result=Activity.RESULT_OK
        }catch(t:Throwable){b.putString("stream",t.stackTraceToString())}
        i.finish(result,b)
    }
}
