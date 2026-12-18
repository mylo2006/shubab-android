package com.shubab.app

import kotlinx.coroutines.*
import kotlin.math.*
import org.json.JSONArray
import org.json.JSONObject

internal data class AiTracks(val mix:AudioData?,val voice:AudioData?,val bed:AudioData?,val bass:AudioData?,val drums:AudioData?) {
    fun available()=listOf("완성곡" to mix,"보컬" to voice,"반주" to bed,"베이스" to bass,"드럼" to drums)
        .mapNotNull { (name,a)->a?.let { name to it } }
}
internal data class ToneRead(val rms:Double,val low:Double,val high:Double,val crest:Double)
internal suspend fun readTone(a:AudioData):ToneRead {
    val ctx=currentCoroutineContext()
    val n=minOf(a.frames,a.sampleRate/5)
    require(n>0 && a.sampleRate>=8000){"읽을 수 있는 음원이 필요해."}
    val blocks=(a.frames/n).coerceIn(1,60)
    val l=1-exp(-2*PI*160/a.sampleRate)
    val h=1-exp(-2*PI*3500/a.sampleRate)
    var sum=0.0; var lo=0.0;var hi=0.0;var peak=0.0
    for(i in 0 until blocks) {
        ctx.ensureActive()
        val start=if(blocks==1)0 else ((a.frames-n).toLong()*i/(blocks-1)).toInt()
        for(ch in a.samples){
            var low=0.0;var mid=0.0
            for(j in start until start+n){
                val x=ch[j].toDouble()
                low+=l*(x-low);mid+=h*(x-mid)
                sum+=x*x;lo+=low*low;hi+=(x-mid)*(x-mid);peak=max(peak,abs(x))
            }
        }
    }
    fun db(v:Double)=10*log10(v.coerceAtLeast(1e-12))
    val rms=db(sum/(blocks.toDouble()*n*a.channels))
    return ToneRead(rms,db(lo/max(sum,1e-12)),db(hi/max(sum,1e-12)),db(peak*peak)-rms)
}
internal fun toneSummary(t:Map<String,ToneRead>)=t.entries.joinToString("\n","구간 표본 · RMS dBFS / 저역·고역 상대 dB\n") { (k,v)->
    if(v.rms < -90) "$k · 무음" else "$k  ${v.rms.roundToInt()} / ${v.low.roundToInt()} · ${v.high.roundToInt()}"
}
internal fun undoCount(raw:String):Int? {
    val s=raw.trim().trimEnd('.','!').replace(" ","")
    if(AiConversation.isUndo(raw)||s in listOf("아까대로","한번취소","이전으로"))return 1
    val k=Regex("^(한|두|세|네|다섯|[1-9]|10)(?:단계|번)(?:전으로|취소|되돌려|이전으로)(?:돌려줘|되돌려줘|돌아가|해줘|해)?$").matchEntire(s)?.groupValues?.get(1) ?:return null
    return k.toIntOrNull()?:listOf("","한","두","세","네","다섯").indexOf(k)
}
internal data class AiStep(val before:AiEdit,val after:AiEdit,val request:String,val prior:String?)
internal class AiSteps {
    private val stack=mutableListOf<AiStep>()
    val last get()=stack.lastOrNull()
    val size get()=stack.size
    fun record(step:AiStep){
        if(last?.after?.let{it.fx!=step.before.fx||it.switches!=step.before.switches}==true)stack.clear()
        stack.add(step)
        if(size>10)stack.removeAt(0)
    }
    fun rollback(n:Int,fx:Fx,e:StudioEffects):AiStep {
        require(n in 1..size){"지금 되돌릴 수 있는 AI 조정은 ${size}단계야."}
        require(last!!.after.fx==fx && last!!.after.switches==e){"직접 바꾼 설정을 보호하려고 되돌리기를 멈췄어."}
        val target=stack[size-n]
        repeat(n){stack.removeAt(stack.lastIndex)}
        return target
    }
}
internal data class AiLog(val lines:List<Pair<Boolean,String>>,val previous:String?) {
    fun encode()=JSONObject().put("lines",JSONArray(lines.takeLast(60).map{JSONArray().put(it.first).put(it.second)}))
        .put("previous",previous.orEmpty()).toString()
    companion object {
        fun decode(raw:String?)=runCatching {
            val o=JSONObject(requireNotNull(raw))
            val rows=o.getJSONArray("lines")
            AiLog((0 until rows.length()).map { i->rows.getJSONArray(i).let{it.getBoolean(0) to it.getString(1)} }.takeLast(60),
                o.optString("previous").ifBlank{null})
        }.getOrElse{AiLog(emptyList(),null)}
    }
}
internal fun adaptiveEdit(raw:String,fx:Fx,e:StudioEffects,t:Map<String,ToneRead>):AiEdit? {
    val s=raw.replace(" ","")
    if(Regex("말고|지마|취소|하지|않|빼고|그대로|[?？]|안돼|건들|건드|삭제|초기화|\\d").containsMatchIn(s))return null
    val vocal=Regex("보컬|목소리|노래소리").containsMatchIn(s)
    val clear=vocal&&Regex("먹먹|답답|묻혀|묻히|앞으로|앞에|선명|또렷").containsMatchIn(s)
    val tight=Regex("(베이스|저음).*(따로|벙벙|붕붕|뭉쳐|과해)").containsMatchIn(s)
    val bright=Regex("쨍|날카|고음이아파|귀가아파").containsMatchIn(s)
    val body=Regex("풍성|공간을넓|넓게").containsMatchIn(s)
    val jumps=vocal&&Regex("튀어|튀네|들쭉날쭉|커졌다작아").containsMatchIn(s)
    if(!(clear||tight||bright||body||jumps))return null
    require(!Regex("안먹먹|안쨍|안튀|안따로|아니|말아|싫어").containsMatchIn(s)){"원하는 방향을 알려 줘."}
    val main=t["완성곡"]?:t["반주"]?:t["보컬"]?:error("먼저 곡을 열어 줘.")
    require(t.values.any{it.rms> -90}){"분석 구간이 너무 조용해."}
    val voice=t["보컬"]?:main
    val strength=if("살짝" in s || "약하게" in s).5f else 1f
    var f=fx;var flags=e.copy(enabled=true)
    val lines=mutableListOf<String>()
    fun band(filter:TrackSettings,index:Int,db:Float):TrackSettings {
        val eq=filter.eq.toMutableList()
        val before=eq[index]
        eq[index]=(before+db*strength).coerceIn(-12f,12f)
        lines+="${eqFrequencies[index]} Hz · %.1f → %.1f dB".format(before,eq[index])
        flags=flags.copy(eq=true)
        return filter.copy(eq=eq)
    }
    fun master(m:MasterSettings){f=f.copy(master=m);flags=flags.copy(quality=true)}
    if(clear){
        require("보컬" in t || "완성곡" in t){"보컬이나 완성곡을 열어 줘."}
        val gain=if(voice.high < -17)1.6f else .8f
        if("보컬" in t){
            lines+="보컬 EQ"
            f=f.copy(vocalFilter=band(band(f.vocalFilter,3,-.7f),7,gain))
        }else{
            lines+="완성곡 EQ · 악기도 함께 바뀌어."
            f=f.copy(master=f.master.copy(eq=band(f.master.eq,7,gain)))
        }
    }
    if(tight){
        require("완성곡" in t || "반주" in t){"베이스를 확인할 반주나 완성곡이 필요해."}
        val low=t["베이스"]?:t["반주"]?:main
        val amount=if(low.low> -6)1.4f else .6f
        val boost=f.originalBoost
        if(boost.bassOn && boost.bassDb>0){
            val db=max(0f,boost.bassDb-strength*amount)
            f=f.copy(originalBoost=boost.change(true,db>0,db))
            lines+="베이스 강화 %.1f → %.1f dB".format(boost.bassDb,db)
        }else if("반주" in t){
            lines+="반주 저역 정리"; f=f.copy(backingFilter=band(f.backingFilter,2,-amount))
        }else{
            lines+="완성곡 저역 정리";f=f.copy(master=f.master.copy(eq=band(f.master.eq,2,-amount)))
        }
        lines+="저역 균형만 조절해. 박자와 음정은 유지해."
    }
    if(bright){
        val v=min(1f,f.master.deHarsh+strength*(if(main.high> -17).18f else .09f))
        master(f.master.copy(deHarsh=v));lines+="전체 고역 자극 억제 ${(100*v).roundToInt()}%"
    }
    if(body){
        val m=f.master
        master(m.copy(width=(m.width+.04f*strength).coerceAtMost(1f),compression=min(1f,m.compression+.05f*strength)))
        lines+="전체 폭 ${(200*f.master.width).roundToInt()}% · 압축 ${(100*f.master.compression).roundToInt()}%"
    }
    if(jumps){
        require("보컬" in t || "완성곡" in t){"보컬이나 완성곡을 열어 줘."}
        require(!Regex("음정|음이탈|보코더|고음에서").containsMatchIn(s)){"음정 도약은 음량 압축으로 고칠 수 없어. 보코더 설정을 확인해 줘."}
        master(f.master.copy(compression=min(1f,f.master.compression+strength*if(voice.crest>14).12f else .06f)))
        lines+="전체 압축 ${(100*f.master.compression).roundToInt()}% · 음량 차이만 완화해."
    }
    require(f!=fx){"이미 조절 한계야."}
    if(flags!=e)lines+="해당 효과 그룹의 기존 값도 함께 켜져."
    return AiEdit(f,flags,lines.joinToString("\n"))
}

internal fun softer(step:AiStep,fx:Fx,e:StudioEffects):AiEdit {
    require(fx==step.after.fx && e==step.after.switches){"직접 바꾼 설정이 있어서 약하게 할 대상을 다시 알려 줘."}
    val a=step.before.fx
    val b=fx
    fun mid(x:Float,y:Float)=(x+y)/2f
    fun eq(x:TrackSettings,y:TrackSettings)=y.copy(eq=x.eq.zip(y.eq){u,v->mid(u,v)})
    val m=a.master;val n=b.master
    val master=n.copy(transientDb=mid(m.transientDb,n.transientDb),mud=mid(m.mud,n.mud),eq=eq(m.eq,n.eq),clarity=mid(m.clarity,n.clarity),output=mid(m.output,n.output),
        compression=mid(m.compression,n.compression),width=mid(m.width,n.width),
        deHarsh=mid(m.deHarsh,n.deHarsh),deEss=mid(m.deEss,n.deEss))
    var boost=b.originalBoost
    for(bass in listOf(false,true)){
        val old=a.originalBoost
        if(old.db(bass)!=boost.db(bass)||old.enabled(bass)!=boost.enabled(bass)){
            val value=mid(if(old.enabled(bass))old.db(bass) else 0f,if(boost.enabled(bass))boost.db(bass) else 0f)
            boost=boost.change(bass,value>0,value)
        }
    }
    var post=b.post
    if(a.post.reverbOn!=post.reverbOn||a.post.reverb!=post.reverb){
        val v=mid(if(a.post.reverbOn)a.post.reverb else 0f,if(post.reverbOn)post.reverb else 0f)
        post=post.copy(reverb=v,reverbOn=v>0)
    }
    if(a.post.delayOn!=post.delayOn||a.post.delay!=post.delay){
        val v=mid(if(a.post.delayOn)a.post.delay else 0f,if(post.delayOn)post.delay else 0f)
        post=post.copy(delay=v,delayOn=v>0)
    }
    val result=b.copy(master=master,originalBoost=boost,post=post,vocalFilter=eq(a.vocalFilter,b.vocalFilter),backingFilter=eq(a.backingFilter,b.backingFilter))
    require(result!=b){"더 줄일 수 있는 수치가 없어."}
    return AiEdit(result,e,"직전 조절 전후의 중간값으로 맞출게. 효과 스위치는 유지해.")
}
