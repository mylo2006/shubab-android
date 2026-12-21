package com.shubab.app

import org.junit.Assert.*
import org.junit.Test
import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

class HarshTrialTest {
    @Test fun directions(){
        for(s in listOf("소리가 너무 쨍해","쨍해","고음이 날카로워","쇳소리 좀 줄여줘","고역이 귀를 찔러","높은 음을 살짝 부드럽게 해줘","고음이 너무 쏘네","쇠 소리 좀 잡아 줘"))
            assertEquals(s,HarshIntent.START,HarshLanguage.read(s,false))
        for(s in listOf("쨍하게 해줘","줄이지 마","쇳소리 줄이지 말아줘","더 쨍하게","날카롭지 않아","고음을 올려","보컬만 쇳소리 빼줘","쨍해 베이스도 올려"))
            assertTrue(s,HarshLanguage.read(s,true) in listOf(HarshIntent.HOLD,HarshIntent.UNSUPPORTED))
        for(s in listOf("조금만 덜","조금만 덜 해줘","아까보다 약하게","살짝만 약하게","절반만"))
            assertEquals(s,HarshIntent.LESS,HarshLanguage.read(s,true))
        assertNull(HarshLanguage.read("이 곡을 그림으로 만들어 줘",false))
        assertEquals(HarshIntent.SAVE,HarshLanguage.read("파일 저장",true))
    }
    @Test fun snapshots(){
        val song=AudioData(arrayOf(FloatArray(120)),44100)
        val f=Fx(songSpeed=.9f,vocal=.86f,master=MasterSettings(deEss=.24f,clarity=.35f,deHarsh=.21f))
        val flags=StudioEffects(enabled=true,quality=true,eq=true,post=true)
        val orig=flags.applyTo(f)
        var t=HarshTrial.begin(song,50,orig)
        val edit=t.edit(f,flags)
        assertEquals(flags,edit.switches)
        assertEquals(f,edit.fx.copy(master=edit.fx.master.copy(deHarsh=.21f)))
        val steps=AiSteps()
        steps.record(AiStep(AiEdit(f,flags,""),edit,"쇳소리 줄이기",null))
        assertEquals(AiEdit(f,flags,""),steps.rollback(1,edit.fx,edit.switches).before)
        repeat(80){
            val old=t
            t=t.move(HarshIntent.LESS)
            assertTrue(t.amount in .21f..old.amount)
            assertEquals(orig,t.move(HarshIntent.REVERT).plan())
        }
        assertTrue(runCatching{t.edit(f,StudioEffects())}.isFailure)
        val fresh=HarshTrial.begin(AudioData(arrayOf(FloatArray(50)),44100),0,Fx())
        assertNotSame(t.source,fresh.source)
        assertEquals(.16f,fresh.amount,0f)
    }
    @Test fun conversation(){
        val a=AudioData(arrayOf(FloatArray(10)),44100)
        val b=AudioData(arrayOf(FloatArray(10)),44100)
        val chat=HarshConversation()
        val steps=AiSteps()
        val f=Fx()
        val flags=StudioEffects(enabled=true)
        fun send(s:String,m:AudioData?)=requireNotNull(chat.respond(s,m,f,flags,steps,false,{0.0},{flags.applyTo(f)}))
        assertNull(send("쨍해",null).listen)
        assertNull(send("조금만 덜",a).edit)
        assertNotNull(send("쨍해",a).edit)
        assertTrue(send("저장",a).keep)
        assertNull(send("조금만 덜",b).listen)
        assertNull(chat.trial)
        assertNull(send("쨍하게 해줘",b).edit)
        assertNotNull(send("고음이 날카로워",b).edit)
        assertNull(send("줄이지 마",b).listen)
        assertNull(chat.trial)
        assertEquals(0,steps.size)
        val proposal=requireNotNull(send("쇳소리 줄여",b).edit)
        steps.record(AiStep(AiEdit(f,flags,""),proposal,"쇳소리 줄이기",null))
        chat.trial=null
        val after=proposal.switches.applyTo(proposal.fx)
        val weak=chat.respond("조금만 덜",b,proposal.fx,proposal.switches,steps,false,{0.0},{after})!!
        assertEquals(.08f,weak.edit!!.fx.master.deHarsh,0f)
        assertEquals(after,chat.respond("되돌려",b,proposal.fx,proposal.switches,steps,true,{0.0},{after})!!.listen!!.plan())
    }
    @Test fun audio(){
        val dir=File("build/harsh")
        val input=File(dir,"song.raw")
        assumeTrue(input.exists())
        val b=ByteBuffer.wrap(input.readBytes()).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        val song=AudioData(Array(2){ch->FloatArray(b.limit()/2){i->b[2*i+ch]}},44100)
        val flags=StudioEffects()
        val f=Fx()
        val base=flags.applyTo(f).copy(wholeMixInput=true)
        fun render(name:String,t:HarshTrial):FloatArray {
            val dsp=LiveDsp(song,null,song)
            val out=FloatArray(512*2)
            val pcm=FloatArray(2*44100*5)
            val plan=t.plan()
            for(i in 0 until pcm.size/2 step 512){
                val n=min(512,pcm.size/2-i)
                dsp.floatBlock(t.anchor+i,n,plan,out)
                out.copyInto(pcm,2*i,0,n*2)
            }
            val bytes=ByteBuffer.allocate(pcm.size*4).order(ByteOrder.LITTLE_ENDIAN)
            bytes.asFloatBuffer().put(pcm)
            File(dir,"$name.raw").writeBytes(bytes.array())
            return pcm
        }
        val chat=HarshConversation()
        val steps=AiSteps()
        var cursor=1.0
        fun request(text:String)=requireNotNull(chat.respond(text,song,f,flags,steps,false,{cursor},{base}))
        val start=request("쨍해")
        var t=requireNotNull(start.listen)
        val edit=requireNotNull(start.edit)
        assertEquals(t.plan(),edit.switches.applyTo(edit.fx).copy(wholeMixInput=true))
        val first=render("first",t)
        cursor=3.0
        fun send(s:String):FloatArray{
            t=requireNotNull(request(s).listen)
            assertEquals(44100,t.anchor)
            return render(s,t)
        }
        val before=send("비교")
        fun rms(a:FloatArray)=sqrt(a.indices.sumOf{(a[it]-before[it]).toDouble().pow(2)}/a.size)
        var diff=rms(first)
        assertTrue(diff>0)
        val report=StringBuilder("0.16 $diff\n")
        repeat(4){
            val smaller=rms(send("조금만 덜"))
            assertTrue(smaller>0 && smaller<diff)
            diff=smaller
            report.append("${t.amount} $diff\n")
            if(it==0)File(dir,"조금만 덜.raw").copyTo(File(dir,"half.raw"),true)
        }
        val restored=send("되돌려")
        assertTrue(before.contentEquals(restored))
        File(dir,"result.txt").writeText(report.append("restored ${rms(restored)}\n").toString())
    }
}
