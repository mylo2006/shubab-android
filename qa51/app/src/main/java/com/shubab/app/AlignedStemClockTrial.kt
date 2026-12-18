package com.shubab.app

import kotlin.math.abs
import kotlin.math.min

/** Research-only: arbitrate a suspected half-beat slip using an independently
 * tracked, externally verified time-aligned drum stem. Does not infer that
 * two files are aligned, edit their audio, or run in normal import/playback.
 */
internal object AlignedStemClockTrial {
    fun resolveChecked(
        mix:RhythmPulse?, stem:RhythmPulse?, source:AudioData, reference:AudioData, check:()->Unit={}
    ):RhythmPulse? {
        val candidate=resolve(mix,stem)
        return if(candidate!==mix && StemAlignmentTrial.assess(source,reference,check)==StemAlignmentTrial.Verdict.ALIGNED)
            candidate else mix
    }

    fun resolve(mix: RhythmPulse?, alignedStem: RhythmPulse?): RhythmPulse? {
        if (mix == null || alignedStem == null) return mix
        if (mix.bpm !in 50..225 || alignedStem.bpm !in 50..225 ||
            abs(mix.bpm.toDouble()/alignedStem.bpm-1) > .025 ||
            !mix.confidence.isFinite() || !alignedStem.confidence.isFinite() ||
            mix.confidence < .70 || alignedStem.confidence < .70) return mix
        val a=mix.beats
        val b=alignedStem.beats
        val period=60.0 / alignedStem.bpm
        if (a.size<28 || b.size<28 || !ordered(a) || !ordered(b)) return mix
        if (abs(a.size-b.size)>2 || abs(a.first()-b.first()) > period*.22 ||
            abs(a.last()-b.last()) > period*.63) return mix
        // The reference has to sustain this pace, not just report the same BPM.
        // A gap or a local half/double-tempo ambiguity is not safe to arbitrate.
        if ((1 until b.size).count { b[it]-b[it-1] !in period*.79..period*1.21 }*20 > b.size-1) return mix
        val sections=(1 until b.size).map{b[it]-b[it-1]}.chunked(maxOf(6,(b.size-1)/4))
            .filter{it.size>=6}.map{it.sorted()[it.size/2]}
        // A real sustained tempo change is not a phase-only correction.
        if(sections.size<3 || sections.max()/sections.min()>1.065) return mix
        fun distance(t:Double):Double {
            val i=b.binarySearch(t)
            if(i>=0) return 0.0
            val j=-i-1
            return min(t-(b.getOrNull(j-1) ?: Double.NEGATIVE_INFINITY),
                (b.getOrNull(j) ?: Double.POSITIVE_INFINITY)-t)
        }
        val start=a.take(10).count { distance(it)<min(.065,period*.16) }
        // Ignore the last source event, which can be just past the end of the stem's grid.
        val trailing=a.dropLast(1).takeLast(13)
        val half=trailing.count { distance(it) in period*.32..period*.55 }
        if (start<8 || half<11) return mix
        // Keep the actual observed stem timestamps; do not synthesize a grid.
        // Clear meter inference: a drum stem alone cannot certify bar one.
        return mix.copy(beats=b, confidence=min(mix.confidence,alignedStem.confidence),
            downbeatIndex=null, beatsPerBar=null, varying=alignedStem.varying)
    }

    private fun ordered(a:List<Double>) = a.firstOrNull()?.let { it.isFinite() && it>=0 } == true &&
        (1 until a.size).all { a[it].isFinite() && a[it] > a[it-1] }
}
