package com.shubab.app

import kotlin.math.*
import org.jtransforms.fft.DoubleFFT_1D

/** Offline evidence of a shared source clock, not a stretcher or aligner. */
internal object StemAlignmentTrial {
    enum class Verdict { ALIGNED, OFFSET_OR_DRIFT, DIFFERENT_DURATION, INCONCLUSIVE }
    private const val HZ=2000
    private val centers=doubleArrayOf(.12,.31,.50,.69,.88)

    fun assess(source:AudioData, stem:AudioData, check:()->Unit={}):Verdict {
        if(source.sampleRate !in 16000..192000 || stem.sampleRate !in 16000..192000 ||
            source.channels !in 1..2 || stem.channels !in 1..2) return Verdict.INCONCLUSIVE
        val duration=source.frames.toDouble()/source.sampleRate
        val other=stem.frames.toDouble()/stem.sampleRate
        if(abs(duration-other)>.025) return Verdict.DIFFERENT_DURATION
        if(min(duration,other)<15) return Verdict.INCONCLUSIVE
        val span=(min(duration,other)*HZ).toInt()
        val width=5600
        val search=1200
        val locks=mutableListOf<Pair<Double,Double>>()
        val fftSize=16384
        val fft=DoubleFFT_1D(fftSize.toLong())
        for(f in centers) {
            check()
            val begin=(span*f-width*.5).roundToInt().coerceIn(search,span-width-search)
            val mix=edge(source,begin-search,width+2*search,check)
            val drums=edge(stem,begin,width,check)
            val energy=drums.sumOf{it*it}
            if(energy<1e-6) continue
            val prefix=DoubleArray(mix.size+1)
            for(i in mix.indices) prefix[i+1]=prefix[i]+mix[i]*mix[i]
            val x=DoubleArray(2*fftSize); val y=DoubleArray(2*fftSize)
            for(i in mix.indices) x[i*2]=mix[i]
            for(i in drums.indices) y[i*2]=drums[i]
            fft.complexForward(x); fft.complexForward(y)
            for(i in 0 until fftSize) {
                val re=i*2; val im=re+1
                val a=x[re]; val b=x[im]; val c=y[re]; val d=y[im]
                x[re]=a*c+b*d; x[im]=b*c-a*d
            }
            fft.complexInverse(x,true)
            val score=DoubleArray(2*search+1) { i ->
                val power=prefix[i+width]-prefix[i]
                if(power<1e-6) 0.0 else abs(x[2*i])/sqrt(energy*power)
            }
            val k=score.indices.maxBy{score[it]}
            if(k==0 || k==score.lastIndex) continue
            val alternate=score.indices.filter { abs(it-k)>30 }.maxOfOrNull{score[it]} ?: 1.0
            if(score[k]<.080 || score[k]<1.50*alternate || score[k]-alternate<.022) continue
            locks+=f to (k-search).toDouble()/HZ
        }
        if(locks.size>=3 && locks.first().first<=.31 && locks.last().first>=.69) {
            val lags=locks.map{it.second}
            val lo=lags.min(); val hi=lags.max()
            if(lags.all{abs(it)<=.012} && hi-lo<=.008) return Verdict.ALIGNED
            if(lags.all{abs(it)>=.045 && it*lags.first()>0} && hi-lo<=.018) return Verdict.OFFSET_OR_DRIFT
            val gain=(lags.last()-lags.first())/(locks.last().first-locks.first().first)
            if(abs(lags.last()-lags.first())>=.045 && locks.all { (at,lag)->
                abs(lag-(lags.first()+(at-locks.first().first)*gain))<=.010
            }) return Verdict.OFFSET_OR_DRIFT
        }
        return Verdict.INCONCLUSIVE
    }

    private fun edge(audio:AudioData,start:Int,length:Int,check:()->Unit):DoubleArray {
        val rate=audio.sampleRate
        val lowStep=1-exp(-2*PI*140/rate)
        val from=max(0,(start-30).toLong().times(rate).div(HZ).toInt())
        val before=(start.toLong()*rate/HZ).toInt()
        val left=audio.samples[0]; val right=audio.samples.getOrNull(1)
        fun mid(i:Int)=(if(right==null) left[i].toDouble() else (left[i].toDouble()+right[i])*.5)
            .let{if(it.isFinite()) it else 0.0}
        var lp=0.0; var last=0.0
        for(i in from until before) lp+=lowStep*(mid(i)-lp)
        return DoubleArray(length) { k ->
            if(k%400==0) check()
            val a=((start+k).toLong()*rate/HZ).toInt()
            val b=min(audio.frames,((start+k+1).toLong()*rate/HZ).toInt())
            var sum=0.0
            for(i in a until b) {
                val v=mid(i)
                lp+=lowStep*(v-lp); sum+=v-lp
            }
            val avg=sum/(b-a).coerceAtLeast(1)
            (if(k==0) 0.0 else avg-last).also { last=avg }
        }
    }
}
