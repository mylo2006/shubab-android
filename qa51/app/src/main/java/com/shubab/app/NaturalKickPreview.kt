package com.shubab.app

import java.io.InputStream
import kotlin.math.*

/** Opt-in audition only. Settings, export and all existing RhythmSynth paths are untouched. */
internal object NaturalKickPreview {
    const val SECONDS = 8
    private const val SUB = 4
    private const val RADIUS = 8
    private const val SAMPLE_SOURCE_RATE = 44100
    private const val TAIL_SECONDS = .30
    private val supportedRates = setOf(44100,48000)
    private val names = listOf("ks_3_1","ks_3_2","ks_5_1","ks_5_2")
    // Unfiltered integer phase is also measured. Other phases estimate intersample peaks;
    // this fixed grid and -0.1 dB margin are not a universal continuous true-peak bound.
    private val phases=Array(SUB) { p ->
        if(p==0) DoubleArray(2*RADIUS+1) { if(it==RADIUS) 1.0 else 0.0 }
        else DoubleArray(2*RADIUS+1) { i ->
            val t=i-RADIUS-p.toDouble()/SUB
            val window=(.5+.5*cos(PI*t/(RADIUS+1)))
            sin(PI*t)/(PI*t)*window
        }.also { a -> val sum=a.sum(); for(i in a.indices) a[i]/=sum }
    }

    data class Audition(val audio:AudioData,val hitCount:Int,val reducedHits:Int)
    private data class Hit(val frame:Int,val pcm:FloatArray)
    fun supports(source:AudioData?) = source!=null && source.sampleRate in supportedRates &&
        source.channels in 1..2 && source.frames>0

    fun comparisonStart(source:AudioData, guide:FollowMap):Int {
        val first=guide.tracks[1].firstOrNull { it.time.isFinite() && it.time>=0 &&
            it.time<source.frames.toDouble()/source.sampleRate && it.level.isFinite() && it.level>0f }
            ?: error("이 곡에서 킥 타격점을 찾지 못했어요.")
        return ((first.time-.75).coerceAtLeast(0.0)*source.sampleRate).roundToInt()
    }

    fun prepare(source:AudioData, guide:FollowMap, requestedStart:Int, includeKick:Boolean,
                open:(String)->InputStream, check:()->Unit={}):Audition {
        require(supports(source)) { "44.1 또는 48 kHz 완성곡을 열어 주세요." }
        val rate=source.sampleRate
        val count=min(source.frames,rate*SECONDS)
        val start=requestedStart.coerceIn(0,max(0,source.frames-count))
        val dry=Array(source.channels) { ch ->
            val input=source.samples[ch]
            FloatArray(count) { frame ->
                if(frame%8192==0) check()
                input[start+frame]
            }
        }
        if(!includeKick) return Audition(AudioData(dry,rate),0,0)
        val layers=names.map { name ->
            check()
            val sample=open("natural-kick/$name.wav").use { WavAudio.read(it) }
            require(sample.channels==1 && sample.sampleRate==SAMPLE_SOURCE_RATE && sample.frames in 256..SAMPLE_SOURCE_RATE*4)
            val raw=sample.samples[0]
            var peak=0f
            for(i in raw.indices) peak=max(peak,abs(raw[i]))
            require(peak.isFinite() && peak>.001f)
            val onset=raw.indices.first { abs(raw[it]) >= peak*.05f }
            val n=min((rate*TAIL_SECONDS).roundToInt(),((raw.size-onset-1)*rate.toDouble()/SAMPLE_SOURCE_RATE).toInt())
            require(n>128)
            // Remove known leading silence so the sample attack follows the detected hit.
            // Keep its real decay, with short smooth start/end tapers.
            FloatArray(n) { i ->
                val at=onset+i*SAMPLE_SOURCE_RATE.toDouble()/rate
                val a=at.toInt(); val fraction=(at-a).toFloat()
                val rawValue=raw[a]+(raw[a+1]-raw[a])*fraction
                val rampIn=min(1f, i/(rate*.0015f))
                val rampOut=min(1f,(n-1-i)/(rate*.014f))
                rawValue/peak*rampIn*rampOut
            }
        }
        val kicks=guide.tracks[1]
        val minTime=(start-(rate*TAIL_SECONDS).toInt()).coerceAtLeast(0).toDouble()/rate
        var lo=0
        var hi=kicks.size
        while(lo<hi) { val mid=(lo+hi) ushr 1; if(kicks[mid].time<minTime) lo=mid+1 else hi=mid }
        val hits=ArrayList<Hit>()
        for(i in lo until kicks.size) {
            val event=kicks[i]
            if(!event.time.isFinite() || event.time<0 || !event.level.isFinite()) continue
            val local=(event.time*rate).roundToLong()-start
            if(local>=count) break
            val velocity=event.level.coerceIn(0f,1f)
            if(velocity<=0f) continue
            val layer=layers[(if(velocity>=.83f) 2 else 0)+(i and 1)]
            val trim=(-local).coerceAtLeast(0).coerceAtMost(layer.size.toLong()).toInt()
            val frame=local.coerceAtLeast(0).toInt()
            val length=min(layer.size-trim,count-frame)
            if(length<=0) continue
            require(hits.size<48) { "타격점이 너무 많아 안전한 미리 듣기를 준비하지 못했어요." }
            val gain=.32f*velocity
            hits+=Hit(frame,FloatArray(length){j->layer[trim+j]*gain})
        }
        require(hits.isNotEmpty()) { "이 구간에 분석된 킥 타격점이 없어요. 재생 위치를 옮겨 보세요." }
        fun grid(x:FloatArray,time:Long):Double {
            val f=Math.floorDiv(time,SUB.toLong()).toInt()
            val phase=Math.floorMod(time,SUB.toLong()).toInt()
            if(phase==0) return x.getOrElse(f){0f}.toDouble()
            val taps=phases[phase]
            var out=0.0
            for(i in taps.indices) {
                val at=f+i-RADIUS
                if (at in x.indices) out+=taps[i]*x[at]
            }
            return out
        }
        // Shift coordinates by the finite halo, so edges before/after the clip are measured too.
        val halo=RADIUS.toLong()*SUB
        val bounds=hits.map {
            val a=it.frame.toLong()*SUB
            val stop=(it.frame+it.pcm.size).toLong()*SUB+2*halo
            KickPeakEvent(a,(stop-a).toInt())
        }
        val plan=requireNotNull(EventPeakPlanner.build(bounds,dry.size,.988,rate*2,8_000_000,
            base={time,ch->grid(dry[ch],time-halo)},
            delta={i,j,_->grid(hits[i].pcm,bounds[i].start+j-halo-hits[i].frame.toLong()*SUB)},check=check)) {
            "안전한 킥 미리 듣기를 준비하지 못했어요."
        }
        val addition=DoubleArray(count)
        var reduced=0
        for((i,hit) in hits.withIndex()) {
            check()
            if(plan[i]<.9999) reduced++
            for(j in hit.pcm.indices) addition[hit.frame+j]+=plan[i]*hit.pcm[j]
        }
        val mixed=Array(dry.size) { ch -> FloatArray(count) { i ->
            val amt=addition[i]
            if(amt==0.0) dry[ch][i] else (dry[ch][i]+amt).toFloat()
        } }
        return Audition(AudioData(mixed,rate),hits.size,reduced)
    }
}
