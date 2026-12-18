package com.shubab.app

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import java.io.File

/** Install on a fresh Korean/default bilingual profile and run with -e format vocoder180. */
internal object VocoderUiCheck {
    fun run(test: Instrumentation) {
        val result=Bundle()
        try {
            val ui=test.uiAutomation
            fun nodes():List<Node> {
                val all=mutableListOf<Node>()
                fun visit(n:Node) {
                    all.add(n)
                    for (i in 0 until n.childCount) n.getChild(i)?.let(::visit)
                }
                ui.rootInActiveWindow?.let(::visit)
                return all
            }
            fun find(label:String, index:Int=0, scroll:Boolean=false):Node {
                val end=SystemClock.elapsedRealtime()+90000
                var scans=0
                do {
                    val tree=nodes()
                    val found=tree.filter { it.isVisibleToUser && it.text?.toString()?.trim()==label }
                        .sortedBy { val r=Rect(); it.getBoundsInScreen(r); r.left }
                    found.getOrNull(index)?.let { return it }
                    if(scroll && ++scans%3==0) tree.firstOrNull { it.isScrollable }?.performAction(Node.ACTION_SCROLL_FORWARD)
                    SystemClock.sleep(600)
                } while(SystemClock.elapsedRealtime()<end)
                error("Missing $label $index: "+nodes().mapNotNull { it.text }.take(30))
            }
            fun press(label:String,index:Int=0,scroll:Boolean=false) {
                var node=find(label,index,scroll)
                while(!node.isClickable) node=node.parent ?: error("No click for $label")
                check(node.performAction(Node.ACTION_CLICK)) { label }
                SystemClock.sleep(850)
            }
            fun capture(name:String) {
                SystemClock.sleep(800)
                val bitmap=checkNotNull(ui.takeScreenshot())
                File(test.targetContext.cacheDir,"$name.png").outputStream().use {
                    check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))
                }
                bitmap.recycle()
            }
            val launch=Intent(test.targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            test.startActivitySync(launch)
            press("보컬",scroll=true)
            press("멀티 보코더",scroll=true)
            find("소리 바꾸기 ▾",2)
            capture("easy")
            press("소리 바꾸기 ▾",0)
            find("클래식 보코더")
            capture("picker")
            press("클래식 보코더")
            find("보코더 1 세부 설정")
            press("소리 바꾸기 ▾",1)
            press("멜로디 베일 신스")
            find("보코더 2 세부 설정")
            find("클래식 보코더")
            press("전문가")
            find("멜로디 베일 신스")
            capture("pro")
            press("편집",0)
            find("보코더 1 세부 설정")
            press("일반")
            find("멜로디 베일 신스")
            find("클래식 보코더")
            result.putString("stream","OK: easy / presets / pro / back to lane one")
            test.finish(Activity.RESULT_OK,result)
        } catch(t:Throwable) {
            result.putString("stream",t.stackTraceToString().take(1600))
            test.finish(Activity.RESULT_CANCELED,result)
        }
    }
}
