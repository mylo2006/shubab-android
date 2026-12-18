package com.shubab.app

import kotlin.math.abs
import kotlin.math.roundToInt

/** Applies a metrical choice without moving audio, notes, or measured kit/bass attacks. */
internal object SourceBeatGrid {
    fun adjust(input: RhythmPulse, selection: Int): RhythmPulse? {
        if (selection == 0) return input
        if (selection !in -1..1 || input.beats.size < 4) return null
        val bpm = if (selection > 0) input.bpm * 2 else (input.bpm / 2.0).roundToInt()
        if (bpm !in 40..240) return null
        val anchor = input.downbeatIndex?.takeIf { it in input.beats.indices }
        if (selection > 0) {
            val next = buildList {
                for ((a,b) in input.beats.zipWithNext()) {
                    add(a); add(a + (b - a) * .5)
                }
                add(input.beats.last())
            }
            val meter = input.beatsPerBar?.times(2)?.takeIf { it in 2..12 }
            return input.copy(beats=next,bpm=bpm,beatsPerBar=meter,downbeatIndex=anchor?.times(2)?.takeIf{meter!=null})
        }
        val parity=(anchor ?: 0)%2
        val next=input.beats.filterIndexed{i,_->i%2==parity}
        if(next.size<4) return null
        val meter=input.beatsPerBar?.takeIf{it%2==0}?.div(2)?.takeIf{it>=2}
        return input.copy(beats=next,bpm=bpm,beatsPerBar=meter,
            downbeatIndex=anchor?.let{(it-parity)/2}?.takeIf{meter!=null})
    }

    fun nearestFrame(beats:DoubleArray?, frame:Int, rate:Int, length:Int):Int {
        if(beats==null || beats.isEmpty() || rate<=0 || length<=0) return frame
        val t=frame.toDouble()/rate
        // No invented anchors in the untracked lead-in/ending.
        if (t<beats.first()-.020 || t>beats.last()+.020) return frame
        val ix=beats.binarySearch(t)
        if (ix>=0) return frame
        val j=-ix-1
        val near=listOfNotNull(beats.getOrNull(j-1), beats.getOrNull(j)).minByOrNull { abs(it-t) } ?: return frame
        return (near*rate).roundToInt().coerceIn(0,length)
    }
}
