package com.shubab.app

import kotlin.math.*
import kotlinx.coroutines.*
import org.jtransforms.fft.DoubleFFT_1D

internal enum class MasterRequest { FULL, LEVEL, NONE }

internal fun masterRequest(raw:String):MasterRequest {
    val text=raw.lowercase().replace(Regex("\\s+"),"").trimEnd('!','.')
    if(text.matches(Regex("(음량|볼륨|레벨)만(맞춰|조절|최적화|정리)(해)?(줘|주세요)?")))return MasterRequest.LEVEL
    if(text.matches(Regex("(이곡|이노래|원곡|곡|완성곡|음원|전체|음질)?(을|를)?(전체|자동|알아서|한번에)?(최적화|마스터링)(해|시켜|해봐|부탁해)?(줘|주세요)?")))return MasterRequest.FULL
    return MasterRequest.NONE
}
internal data class MixStats(val bass:Double,val mud:Double,val presence:Double,val treble:Double,
    val hiss:Double,val side:Double,val crest:Double,val hits:Double,val stereo:Boolean)

private fun decibels(power:Double)=10*log10(max(1e-12,power))
private fun fixed(x:Number)="%.1f".format(java.util.Locale.ROOT,x.toDouble())

internal suspend fun mixStats(src:AudioData):MixStats {
    val ctx=currentCoroutineContext()
    val n=2048
    val fft=DoubleFFT_1D(n.toLong())
    val window=DoubleArray(n){.5-.5*cos(2*PI*it/n)}
    val buf=DoubleArray(2*n)
    val parts=DoubleArray(5)
    var total=0.0;var power=0.0;var side=0.0;var top=0.0
    val sections=(src.frames/n).coerceIn(1,192)
    val energy=mutableListOf<Double>()
    val bright=mutableListOf<Double>()
    val onsets=mutableListOf<Double>()
    for(k in 0 until sections){
        ctx.ensureActive()
        val start=if(sections==1)0 else ((src.frames-n).toLong()*k/(sections-1)).toInt()
        var winPower=0.0;var air=0.0;var winTotal=0.0
        var maxBlock=0.0
        for(ch in src.samples.indices){
            val a=src.samples[ch]
            var block=0.0
            for(i in 0 until n){
                val x=a.getOrElse(start+i){0f}.toDouble()
                require(x.isFinite())
                winPower+=x*x;block+=x*x;top=max(top,abs(x))
                if(i%128==127){maxBlock=max(maxBlock,block);block=0.0}
                if(src.channels==2 && ch==0){
                    val d=x-src.samples[1].getOrElse(start+i){0f}
                    side+=d*d*.5
                }
                buf[i]=x*window[i]
            }
            fft.realForwardFull(buf)
            for(i in 1 until n/2){
                val hz=i*src.sampleRate.toDouble()/n
                val w=buf[i*2]*buf[i*2]+buf[i*2+1]*buf[i*2+1]
                winTotal+=w
                if(hz<150)parts[0]+=w
                if(hz in 180.0..480.0)parts[1]+=w
                if(hz in 1800.0..4800.0)parts[2]+=w
                if(hz>5200)parts[3]+=w
                if(hz in 5500.0..9500.0)air+=w
            }
        }
        power+=winPower;total+=winTotal
        if(winPower/n/src.channels>1e-8 && winTotal>1e-9){
            energy+=winPower
            bright+=decibels(air/winTotal)
            onsets+=decibels(maxBlock*16*src.channels/winPower)
        }
    }
    require(energy.isNotEmpty() && total>0){"측정할 음악이 충분하지 않아. 다른 곡을 열어 줘."}
    fun percentile(values:List<Double>,fraction:Double)=values.sorted()[((values.size-1)*fraction).roundToInt()]
    fun band(i:Int)=decibels(parts[i]/total)
    return MixStats(band(0),band(1),band(2),band(3),percentile(bright,.92),decibels(side/power),
        decibels(top*top*n*src.channels/energy.average()),percentile(onsets,.85),src.channels==2)
}

internal fun balanceMaster(stats:MixStats,base:MasterSettings):MasterSettings {
    val bands=base.eq.eq.toMutableList()
    // Conservative absolute targets make repeated requests stable.
    fun band(i:Int,value:Float){if(value!=0f && (bands[i]==0f || bands[i]*value>0 && abs(bands[i])<abs(value)))bands[i]=value}
    band(1,when{ stats.bass> -3.0 -> -1.4f;stats.bass in -30.0..-12.0 -> .9f;else->0f })
    band(2,when{ stats.bass> -3.0 -> -.6f;stats.bass in -30.0..-14.0 -> .5f;else->0f })
    band(8,when{stats.treble> -10 -> -.9f;stats.treble in -36.0..-24.0 && stats.hiss< -17 -> .6f;else->0f})
    val width=when{
        !stats.stereo || stats.side< -40 -> base.width
        stats.side> -4 -> min(base.width,.46f)
        stats.side< -17 -> max(base.width,.535f)
        else -> base.width
    }
    val attack=when {
        stats.hits>8.0 -> -.95f
        stats.hits in 2.0..5.0 && stats.crest<14 -> .85f
        else -> base.transientDb
    }
    return base.copy(eq=base.eq.copy(eq=bands),width=width,transientDb=attack,
        mud=max(base.mud,when{stats.mud> -4 ->.17f;stats.mud> -7 ->.09f;else->0f}),
        clarity=max(base.clarity,if(stats.presence in -37.0..-14.0 && stats.hiss< -10) .15f else 0f),
        deEss=max(base.deEss,when{stats.hiss> -9 -> .24f;stats.hiss> -15 -> .13f;else->0f}),
        deHarsh=max(base.deHarsh,if(stats.presence> -7).14f else 0f),
        compression=max(base.compression,when{stats.crest>17 ->.1f;stats.crest>13 ->.055f;else->0f}),
        limiter=true,aiCeiling=true)
}
internal suspend fun fullMaster(src:AudioData,initial:Fx,start:StudioEffects,level:AiLevel,
    renderFx:Fx=initial,progress:(String)->Unit={}):AiEdit {
    val loud=requireNotNull(level.lufs){"측정할 곡이 너무 짧거나 조용해."}
    progress("저역 · 보컬 대역 · 타격음 · 좌우 폭 분석 중")
    val stats=mixStats(src)
    val old=initial.master
    val balanced=balanceMaster(stats,old)
    val flags=start.copy(enabled=true,quality=true,eq=true)
    val signal=flags.applyTo(renderFx.copy(master=balanced)).copy(wholeMixInput=true)
    suspend fun measure(m:MasterSettings):AiLevel {
        val dsp=LiveDsp(src)
        val fx=signal.copy(master=m)
        return meterBlocks(dsp.rate,dsp.channels,dsp.frames){at,size,buffer->dsp.floatBlock(at,size,fx,buffer)}
    }
    progress("보정 후 음량과 피크 계산 중")
    val pass=measure(balanced.copy(output=.5f,limiter=false,aiCeiling=false))
    val adjusted=requireNotNull(pass.lufs){"출력이 무음이야. 음소거와 트랙 음량을 확인해 줘."}
    var gain=min(-14.0-adjusted,-1.65-pass.peak).coerceIn(-18.0,6.0)
    fun settings()=balanced.copy(output=(.5+gain/36.0).toFloat())
    progress("최종 출력 검증 중")
    var result=measure(settings())
    if(result.peak> -1.5){
        gain=max(-18.0,gain-1.7-result.peak)
        result=measure(settings())
    }
    require(result.peak<= -1.5){"피크 여유를 확보하지 못했어. 기존 효과를 줄인 뒤 다시 시도해 줘."}
    val m=settings()
    fun pct(x:Float)="${(x*100).roundToInt()}%"
    val eq=eqFrequencies.indices.filter{old.eq.eq[it]!=m.eq.eq[it]}.joinToString(" · "){"${eqFrequencies[it]} Hz ${fixed(m.eq.eq[it])} dB"}
    val report=listOf(
        "전체 최적화 · 보정안",
        "음량 ${fixed(loud)} → ${fixed(requireNotNull(result.lufs))} LUFS",
        "추정 피크 ${fixed(level.peak)} → ${fixed(result.peak)} dBTP",
        "출력 ${fixed(gain)} dB · 리미터 켜기",
        "EQ · ${eq.ifEmpty{"현재 값 유지"}}",
        "저음 뭉침 ${pct(m.mud)} · 보컬 대역 선명도 ${pct(m.clarity)}",
        "베이스 63 Hz ${fixed(m.eq.eq[1])} dB · 타격감 ${fixed(m.transientDb)} dB",
        "좌우 폭 ${if(stats.stereo) pct(m.width*2) else "모노 유지"}",
        "치찰음 억제 ${pct(m.deEss)} · 고역 자극 억제 ${pct(m.deHarsh)}",
        "컴프레서 ${pct(m.compression)}",
        "완성곡 전체에 적용돼. 같은 대역의 악기와 타격음도 바뀔 수 있어.",
        "목표 −14 LUFS보다 피크 여유를 우선해.").joinToString("\n")
    return AiEdit(initial.copy(master=m),flags,report)
}
