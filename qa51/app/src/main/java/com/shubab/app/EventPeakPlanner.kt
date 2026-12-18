package com.shubab.app

import kotlin.math.*

internal data class KickPeakEvent(val start:Long,val width:Int)
internal class KickPeakPlan internal constructor(private val gain:DoubleArray) {
    operator fun get(i:Int)=gain[i]
}
internal object EventPeakPlanner {
    // Coordinates are interleaved grid time, not PCM interleaving. Callbacks must
    // be pure and describe the exact fixed signal and the optional delta.
    // Overlap is summed, not retrigger truncation; express truncation in width.
    fun build(events:List<KickPeakEvent>, channels:Int, ceiling:Double,
        maxWidth:Int,maxWork:Long,base:(Long,Int)->Double,
        delta:(Int,Int,Int)->Double, check:()->Unit = {}):KickPeakPlan? {
        if(channels !in 1..8 || ceiling !in 0.01..1.0 ||
            maxWidth !in 1..1_000_000 || maxWork<0 || events.size>min(1_000_000L,maxWork)) return null
        var budget=maxWork
        var last=0L
        var w=1
        for(e in events) {
            if(e.start<last || e.width !in 1..maxWidth || e.start>Long.MAX_VALUE-e.width) return null
            last=e.start
            w=max(w,e.width)
            budget-=2L*e.width*channels
            if(budget<0) return null
        }
        val stamp=LongArray(w){-1}
        val correction=DoubleArray(w*channels)
        val gains=DoubleArray(events.size)
        for((i,e) in events.withIndex()){
            check()
            var g=1.0
            for(j in 0 until e.width){
                if(j%2048==0) check()
                val t=e.start+j
                val p=(t%w).toInt()
                for(c in 0 until channels){
                    val x=base(t,c)
                    val k=delta(i,j,c)
                    if(!x.isFinite() || !k.isFinite() || abs(x)>8 || abs(k)>8) return null
                    val y=x+if(stamp[p]==t) correction[p*channels+c] else 0.0
                    val limit=max(ceiling,abs(x))
                    if(k!=0.0){
                        val margin=if(k>0) limit-y else limit+y
                        g=min(g,(margin-1e-12)/abs(k))
                    }
                }
            }
            g=g.coerceIn(0.0,1.0)
            gains[i]=g
            if(g==0.0)continue
            for(j in 0 until e.width){
                if(j%2048==0) check()
                val t=e.start+j
                val p=(t%w).toInt()
                val prior=stamp[p]==t
                for(c in 0 until channels){
                    val k=p*channels+c
                    correction[k]=(if(prior) correction[k] else 0.0)+g*delta(i,j,c)
                }
                stamp[p]=t
            }
        }
        return KickPeakPlan(gains)
    }
}
