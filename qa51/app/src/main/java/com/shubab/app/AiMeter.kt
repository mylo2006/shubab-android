package com.shubab.app
import kotlin.math.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal data class AiLevel(val lufs:Double?,val peak:Double)
private class KFilter(rate:Int,shelf:Boolean) {
    private val w=2*PI*(if(shelf)1500.0 else 38.0)/rate
    private val c=cos(w)
    private val alpha=sin(w)/(if(shelf) sqrt(2.0) else 1.0)
    private val a=10.0.pow(4.0/40)
    private val t=2*sqrt(a)*alpha
    private val den=if(shelf) a+1-(a-1)*c+t else 1+alpha
    private val b0=(if(shelf) a*(a+1+(a-1)*c+t) else (1+c)/2)/den
    private val b1=(if(shelf) -2*a*(a-1+(a+1)*c) else -1-c)/den
    private val b2=(if(shelf) a*(a+1+(a-1)*c-t) else (1+c)/2)/den
    private val a1=(if(shelf) 2*(a-1-(a+1)*c) else -2*c)/den
    private val a2=(if(shelf) a+1-(a-1)*c-t else 1-alpha)/den
    private var u=0.0
    private var v=0.0
    fun next(x:Double):Double {
        val y=b0*x+u
        u=b1*x-a1*y+v
        v=b2*x-a2*y
        return y
    }
}
internal suspend fun measureAi(src:AudioData):AiLevel =
    meterBlocks(src.sampleRate,src.channels,src.frames){start,count,out->
        for(c in src.samples.indices) {
            val channel=src.samples[c]
            for(i in 0 until count) out[i*src.channels+c]=channel[start+i]
        }
    }

// Keep only one PCM block and the 100 ms powers, including for long songs.
internal suspend fun meterBlocks(rate:Int,channels:Int,frames:Int,render:(Int,Int,FloatArray)->Unit):AiLevel {
    require(channels in 1..2 && rate>=8000 && frames>0)
    val hop=(rate/10.0).roundToInt()
    val blocks=DoubleArray(frames/hop)
    val kernels=Array(3){p->DoubleArray(16){k->
        val d=k-7-(p+1)*.25
        sin(PI*d)/(PI*d)*(.5+.5*cos(PI*d/8))
    }.also { row->val sum=row.sum();for(i in row.indices) row[i]/=sum }}
    var peak=0.0
    val high=Array(channels){KFilter(rate,true)}
    val low=Array(channels){KFilter(rate,false)}
    val rings=Array(channels){DoubleArray(32)}
    val pcm=FloatArray(4096*channels)
    val ctx=currentCoroutineContext()
    for(start in 0 until frames+8 step 4096) {
        ctx.ensureActive()
        val count=min(4096,frames-start)
        if(count>0)render(start,count,pcm)
        for(c in 0 until channels) {
            val ring=rings[c]
            for(i in start until min(start+4096,frames+8)){
                val x=if(i<frames)pcm[(i-start)*channels+c].toDouble() else 0.0
                require(x.isFinite())
                val y=low[c].next(high[c].next(x))
                if(i<hop*blocks.size)blocks[i/hop]+=y*y/hop
                peak=max(peak,abs(x))
                val slot=i and 15
                ring[slot]=x;ring[slot+16]=x
                for(row in kernels){
                    var s=0.0
                    for(j in 0..15)s+=row[j]*ring[slot+1+j]
                    peak=max(peak,abs(s))
                }
            }
        }
    }
    val windows=(3 until blocks.size).map{(blocks[it]+blocks[it-1]+blocks[it-2]+blocks[it-3])/4}
        .filter{it>10.0.pow((-70+.691)/10)}
    val gate=windows.average()*.1
    val power=windows.filter{it>=gate}.average()
    return AiLevel(if(power>0) -.691+10*log10(power) else null,20*log10(max(peak,1e-12)))
}
