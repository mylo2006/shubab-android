package com.shubab.app

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin

/** Streaming, finite 4x interpolation for export checks only. Not a playback limiter. */
internal class ExportPeakAudit(private val channels:Int) {
    private val history=Array(channels){FloatArray(CAPACITY)}
    private val queuedFrame=LongArray(CAPACITY)
    private val queuedPeak=FloatArray(CAPACITY)
    private var front=0
    private var size=0
    private var frames=0L
    private var peak=0.0
    private var finished=false

    fun accept(data:FloatArray, count:Int) {
        check(!finished)
        require(count in 0..data.size/channels)
        for(i in 0 until count) insert(data,i*channels)
    }

    private fun insert(data:FloatArray?, offset:Int) {
        val now=frames++
        val ring=(now and MASK.toLong()).toInt()
        var magnitude=0f
        for(ch in 0 until channels) {
            val x=data?.get(offset+ch) ?: 0f
            history[ch][ring]=x
            magnitude=maxOf(abs(x),magnitude)
        }
        peak=maxOf(peak,magnitude.toDouble())

        val first=now-(TAPS-1)
        if(size>0 && queuedFrame[front]<first) {
            front=(front+1) and MASK
            size--
        }
        while(size>0 && queuedPeak[(front+size-1) and MASK]<=magnitude) size--
        val tail=(front+size) and MASK
        queuedFrame[tail]=now
        queuedPeak[tail]=magnitude
        size++
        // For these FIR phases, every missed evaluation is below unity by construction.
        if(queuedPeak[front].toDouble()<GATE) return
        val begin=(first and MASK.toLong()).toInt()
        for(ch in 0 until channels) for(weights in PHASES) {
            var sum=0.0
            for(j in weights.indices) sum+=history[ch][(begin+j) and MASK]*weights[j]
            peak=maxOf(peak,abs(sum))
        }
    }

    /** Estimates the peak at four phases per frame; when below unity it may under-report. */
    fun finish():Double {
        if(!finished) {
            if(frames>0) repeat(TAPS-1){insert(null,0)}
            finished=true
        }
        return peak
    }

    private companion object {
        const val RADIUS=8
        const val TAPS=RADIUS*2+1
        const val CAPACITY=32
        const val MASK=CAPACITY-1
        val PHASES=Array(3){phase->
            DoubleArray(TAPS){i->
                val time=i-RADIUS-(phase+1)*.25
                val window=.5+.5*cos(PI*time/(RADIUS+1))
                sin(PI*time)/(PI*time)*window
            }.also{ taps ->
                val sum=taps.sum()
                for(i in taps.indices) taps[i]/=sum
            }
        }
        val GATE=.999999/PHASES.maxOf{taps->taps.sumOf{abs(it)}}
    }
}

internal fun checkInterpolatedExportPeak(peak:Double) {
    require(peak<1.0) {
        "재생 피크 초과 · %+.2f dBTP(추정) · 원곡 드럼·베이스 강화량이나 출력 음량을 낮춰 주세요 / Playback peak too high · Lower original drum/bass boost or output level"
            .format(20*log10(peak))
    }
}
