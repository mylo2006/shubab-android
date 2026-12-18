package com.shubab.app
import java.io.File
import kotlin.math.*
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.Assume.assumeTrue

class AiStudioTest {
    private val base=AiEdit(Fx(),StudioEffects(),"")
    private val sample=ToneRead(-19.0,-5.0,-20.0,18.0)
    private val readings=mapOf("완성곡" to sample)
    @Test fun conversationLog(){
        val log=AiLog((1..70).map{ (it%2==0) to "보컬 $it" },"베이스 올려")
        val a=AiLog.decode(log.encode())
        check(a.lines.size==60 && a.lines.last()==(true to "보컬 70") && a.previous==log.previous)
        check(AiLog.decode("bad").lines.isEmpty())
    }
    @Test fun stepsAndManualProtection(){
        val stack=AiSteps()
        var item=base
        for(i in 1..3){
            val next=adaptiveEdit("보컬이 먹먹해",item.fx,item.switches,readings)!!
            stack.record(AiStep(item,next,"보컬이 먹먹해",null));item=next
        }
        check(undoCount("세 단계 전으로")==3 && undoCount("2단계 전으로 돌려줘")==2)
        check(undoCount("취소하지마")==null)
        check(runCatching{stack.rollback(1,item.fx.copy(wet=.3f),item.switches)}.isFailure)
        check(stack.size==3)
        check(stack.rollback(3,item.fx,item.switches).before==base)
        check(stack.size==0)
    }
    @Test fun matchAndSoften(){
        for(s in listOf("보컬이 먹먹해","베이스가 따로 놀아","소리가 너무 쨍해","전체적으로 풍성하게","보컬을 앞으로 빼줘","목소리가 자꾸 튀어")){
            val changed=adaptiveEdit(s,base.fx,base.switches,readings)!!
            check(changed.switches.enabled && changed.fx!=base.fx)
            val half=softer(AiStep(base,changed,s,null),changed.fx,changed.switches)
            check(half.fx!=changed.fx && half.fx!=base.fx)
        }
        check(adaptiveEdit("보컬을 선명하게 하지마",base.fx,base.switches,readings)==null)
        check(runCatching{adaptiveEdit("보코더 고음에서 목소리가 튀어",base.fx,base.switches,readings)}.isFailure)
    }
    @Test fun measureFiveInputs()=runBlocking {
        fun tone(hz:Int)=AudioData(arrayOf(FloatArray(16000){(.2*sin(2*PI*hz*it/16000)).toFloat()}),16000)
        val tracks=AiTracks(tone(500),tone(900),tone(440),tone(80),tone(5000))
        val t=tracks.available().associate{it.first to readTone(it.second)}
        check(t.size==5 && t.getValue("베이스").low>t.getValue("드럼").low)
        check(t.getValue("드럼").high>t.getValue("베이스").high)
    }
    @Test fun songProbe()=runBlocking {
        val root=System.getenv("SHUBAB_AI3_DIR")
        assumeTrue(root!=null)
        fun wav(name:String)=File(root!!,"$name.wav").inputStream().use{WavAudio.read(it)}
        val vocal=wav("known-vocal");val bed=wav("known-backing")
        val t=AiTracks(null,vocal,bed,null,null).available().associate{it.first to readTone(it.second)}
        val request="보컬이 너무 먹먹하고 베이스가 따로 노는데 자연스럽게 맞춰줘"
        val edit=adaptiveEdit(request,base.fx,base.switches,t)!!
        check(edit.fx.vocalFilter.eq[7]>0f && edit.fx.backingFilter.eq[2]<0f)
        val dir=File(requireNotNull(root)).parentFile
        for((name,state) in listOf("before" to base,"after" to edit)){
            val out=File(dir,"ai3-$name.wav")
            out.outputStream().use{ encodeMix(it,vocal,bed,state.switches.applyTo(state.fx),ExportSpec(ExportFormat.WAV32_FLOAT)){} }
            check(out.length()>100000)
        }
        println(toneSummary(t)+"\n"+edit.note)
    }
}
