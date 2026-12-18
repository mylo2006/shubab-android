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
            fun find(label:String):Node {
                val deadline=SystemClock.elapsedRealtime()+40000
                fun visit(n:Node?):Node? {
                    if(n==null)return null
                    if(n.text?.toString()==label || n.contentDescription?.toString()==label)return n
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
            repeat(3) { round ->
                click("SHUBAB AI 3.1")
                find("음악 요청 입력")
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
