package com.shubab.app

import kotlin.math.*

/** The source-follow clock. Legacy whole-song BPM/pulse remain separate for other effects. */
data class RhythmPulse(
    val beats: List<Double>, val bpm: Int, val confidence: Double,
    val beatsPerBar: Int?, val downbeatIndex: Int?, val varying: Boolean,
)

internal object RhythmPulseTracker {
    private data class Peak(val time: Double, val strength: Double)
    private data class State(val index:Int, val previous:State?, val interval:Double, val score:Double, val count:Int)

    fun track(attack: List<Double>, fps: Double, bpmHint: Int?, check: () -> Unit = {}): RhythmPulse? {
        if (!fps.isFinite() || fps < 20 || attack.size < fps*3) return null
        val envelope=DoubleArray(attack.size){ attack[it].takeIf{v->v.isFinite() && v>0} ?: 0.0 }
        val upper=envelope.filter{it>1e-7}.sorted()
        if (upper.size<6) return null
        // A robust scale avoids letting one loud entrance suppress the rest of the take.
        val scale=upper[upper.lastIndex*7/10].coerceAtLeast(1e-7)
        val short=(fps*.05).roundToInt().coerceAtLeast(1)
        val peaks=ArrayList<Peak>()
        for(i in envelope.indices) {
            if(i%1024==0) check()
            val signal=envelope[i]
            if(signal<scale*.17) continue
            val lo=max(0,i-short); val hi=min(envelope.lastIndex,i+short)
            if((lo until i).any{envelope[it]>=signal} || (i+1..hi).any{envelope[it]>signal}) continue
            val a=envelope.getOrElse(i-1){0.0}
            val c=envelope.getOrElse(i+1){0.0}
            val curvature=a-2*signal+c
            val shift=if(curvature< -1e-9) (.5*(a-c)/curvature).coerceIn(-.45,.45) else 0.0
            peaks+=Peak((i+shift).coerceAtLeast(0.0)/fps,sqrt(signal/scale).coerceAtMost(2.2))
        }
        if(peaks.size<6) return null
        // Score periods using measured peak coincidences, not a uniform synthesized grid.
        fun score(period:Double):Double {
            var m=0; var sum=0.0; var base=0.0
            val tolerance=(period*.11).coerceIn(.025,.07)
            for((k,p) in peaks.withIndex()) {
                val t=p.time+period
                if(t>peaks.last().time+tolerance) break
                m=max(m,k+1)
                while(m<peaks.size && peaks[m].time < t-tolerance) m++
                var weight=0.0
                for(j in m until peaks.size) {
                    val q=peaks[j]
                    val gap=abs(t-q.time)
                    if(q.time>t+tolerance) break
                    weight=max(weight,min(p.strength,q.strength)*(1-gap/tolerance))
                }
                base+=p.strength
                sum+=weight
            }
            return sum/base.coerceAtLeast(1e-8)
        }
        val supplied=bpmHint?.takeIf{it in 50..225}?.let{60.0/it}
        val broad=(50..225).step(2).map{60.0/it}
        val seeds=(broad+listOfNotNull(supplied)).map{it to score(it)}
        val robust=seeds.maxBy{it.second + if(supplied!=null)
            (.085-.23*abs(ln(it.first/supplied))).coerceAtLeast(0.0) else -.09*abs(ln(it.first/.55))}
        val background=seeds.map{it.second}.sorted().let{it[it.size/2]}
        if(robust.second<.18 || robust.second-background<.15) return null
        // An exact periodic subdivision can make double the interval correlate better
        // (e.g. alternating swung offbeats). Keep a supported nominal tempo over its
        // octave alias, but permit a genuinely different local steady period.
        val octaveAlias=supplied!=null && abs(ln(robust.first/supplied)/ln(2.0)).let{abs(it-1.0)<.13}
        val nominalScore=supplied?.let(::score) ?: 0.0
        val nominalSupported=supplied!=null && nominalScore>=robust.second*(if(octaveAlias) .55 else .80)
        val reference=if(nominalSupported) requireNotNull(supplied) else robust.first
        val nominalStrong=nominalSupported && nominalScore>=robust.second*.88

        // State carries the previous observed interval. The path may change pace,
        // but it cannot add a playable anchor where there was no source peak.
        val minGap=max(.24,reference*.55)
        val maxGap=min(1.33,reference*1.66)
        val scores=Array(peaks.size){ mutableListOf<State>() }
        var winner:State?=null
        for(i in peaks.indices) {
            if(i%256==0) check()
            val reward=.48+.65*peaks[i].strength
            fun adjusted(s:State)=s.score * min(1.0,s.count/6.0)
            for(j in i-1 downTo 0) {
                val gap=peaks[i].time-peaks[j].time
                if(gap>maxGap) break
                if(gap<minGap) continue
                val prior=ln(gap/reference)
                // Reward elapsed bearing time, not just event count. On a four-subdivision
                // rhythm the old path gained points by calling every third subdivision a beat
                // (4:3 tempo alias), even when measured correlation strongly supported nominal.
                val support=reward*(gap/reference).coerceIn(.62,1.15)
                val transitionCost=(if(nominalStrong) 11.0 else 6.0)*prior*prior
                var best=State(i,State(j,null,gap,.48+.65*peaks[j].strength,1),gap,
                    support+.48+.65*peaks[j].strength-transitionCost,2)
                for(p in scores[j]) {
                    val change=ln(gap/p.interval)
                    if(abs(change)>.49) continue
                    val value=p.score+support-transitionCost-7.0*change*change
                    if(value>best.score) best=State(i,p,gap,value,p.count+1)
                }
                scores[i]+=best
                val old=winner
                if(old==null || adjusted(best)>adjusted(old)) winner=best
            }
            scores[i].sortByDescending{it.score}
            if(scores[i].size>10) scores[i].subList(10,scores[i].size).clear()
        }
        val path=ArrayList<Peak>()
        var current=winner
        while(current!=null) {
            path+=peaks[current.index]
            current=current.previous
        }
        path.reverse()
        if(path.size<6) return null
        val intervals=path.zipWithNext{a,b->b.time-a.time}
        val sorted=intervals.sorted()
        val q10=sorted[sorted.lastIndex/10]
        val q90=sorted[sorted.lastIndex*9/10]
        val period=(sorted[(sorted.size-1)/2]+sorted[sorted.size/2])*.5
        val supportedSpan=((path.last().time-path.first().time) /
            (peaks.last().time-peaks.first().time).coerceAtLeast(1e-8)).coerceIn(0.0,1.0)
        val consistency=intervals.zipWithNext { a,b -> abs(ln(b/a)) }.count{it<.20}.toDouble() /
            (intervals.size-1).coerceAtLeast(1)
        val confidence=(.40*robust.second+.27*supportedSpan+.33*consistency).coerceIn(0.0,1.0)
        if (confidence<.51 || supportedSpan<.44) return null

        val bar = meter(path.map { it.strength })
        return RhythmPulse(path.map{it.time},(60.0/period).roundToInt(),confidence,
            bar?.second,bar?.third,q90>q10*1.12)
    }

    // A slower pulse is ambiguous: closed hats and swing subdivisions alone
    // do not justify doubling it. Require recurring low/mid attack evidence.
    internal fun resolveHalfTime(pulse: RhythmPulse, body: DoubleArray, fps: Double): RhythmPulse {
        if (pulse.varying || pulse.bpm !in 55..95 || pulse.beats.size < 24) return pulse
        fun peak(t:Double): Pair<Double,Double> {
            val radius = (fps*.046).roundToInt()
            val center=(t*fps).roundToInt()
            val lo=max(0,center-radius); val hi=min(body.lastIndex,center+radius)
            if (hi<lo) return t to 0.0
            val best=(lo..hi).maxBy { body[it] }
            return best/fps to body[best]
        }
        data class Sample(val a:Double, val b:Double,
                          val on:Double, val mid:Double, val early:Double, val late:Double)
        val pairs=pulse.beats.zipWithNext().mapNotNull { (a,b) ->
            val gap=b-a
            if (a<2.0 || abs(gap*pulse.bpm/60.0-1.0)>.15) null else {
                val (m,v)=peak((a+b)/2)
                Sample(a,m,peak(a).second,v,peak(a+gap*.25).second,peak(a+gap*.75).second)
            }
        }
        if (pairs.size < 20) return pulse
        fun median(xs:List<Double>)=xs.sorted().let{(it[(it.size-1)/2]+it[it.size/2])*.5}
        fun phaseStrength(xs:List<Sample>):Triple<Double,Double,Double> = Triple(
            median(xs.map{it.on}),median(xs.map{it.mid}),
            max(median(xs.map{it.early}),median(xs.map{it.late})))
        fun credible(xs:List<Sample>):Boolean {
            val (on,mid,other)=phaseStrength(xs)
            val even = mid >= on*.50 && mid>=other &&
                xs.count{it.mid>=on*.37}*5>=xs.size*3
            // A quieter alternating snare can still define every other beat
            // when it clearly dominates both nearby subdivision positions.
            val alternating = mid >= on*.36 && mid >= 3*max(other,.015) &&
                xs.count{it.mid>=on*.30 && it.mid>=1.6*max(it.early,it.late)}*5>=xs.size*3
            return on>.035 && mid<=on*2.0 && (even || alternating)
        }
        val thirds=(0..2).map{pairs.subList(it*pairs.size/3,(it+1)*pairs.size/3)}
        // If the slow path accidentally follows only hats, the halfway phase
        // can carry much stronger drum-body hits. Shift the phase, do not
        // invent twice as many beats. Require independent agreement in thirds.
        fun displaced(xs:List<Sample>):Boolean {
            val (on,mid,other)=phaseStrength(xs)
            return mid>.09 && mid>=on*2.4 && mid>=other*1.5 &&
                xs.count{it.mid>=max(it.on*1.65,mid*.28)}*5>=xs.size*4
        }
        if(displaced(pairs) && thirds.all(::displaced)) {
            val gap=median(pulse.beats.zipWithNext{a,b->b-a})
            val normal=pulse.beats.zipWithNext().mapNotNull { (a,b)->
                if(abs((b-a)/gap-1.0)>.15) null else peak((a+b)/2).first
            }
            val threshold=phaseStrength(pairs).second*.25
            val prev=peak(pulse.beats.first()-gap/2)
            val next=peak(pulse.beats.last()+gap/2)
            val phase=buildList {
                if(prev.first>=0.0 && prev.second>=threshold) add(prev.first)
                addAll(normal)
                if(next.second>=threshold) add(next.first)
            }
            if(phase.size>=pulse.beats.size-2 && phase.zipWithNext().all{(a,b)-> b-a>gap*.65}) {
                val bar=meter(phase.map { sqrt(peak(it).second.coerceAtLeast(0.0)) })
                return pulse.copy(beats=phase,beatsPerBar=bar?.second,downbeatIndex=bar?.third)
            }
            return pulse
        }
        if(!credible(pairs) || thirds.count(::credible)<2) return pulse
        val midByStart=pairs.associateBy{it.a}
        val beats=buildList {
            for ((a,b) in pulse.beats.zipWithNext()) {
                add(a)
                val match=midByStart[a]; val linear=(a+b)/2
                add(if(match!=null && match.mid>=match.on*.28) match.b else linear)
            }
            add(pulse.beats.last())
        }
        val tempo=(60.0/median(pulse.beats.zipWithNext{a,b->(b-a)/2})).roundToInt()
        // Do not reuse a bar phase from the rejected octave. Accept a new one
        // only when the faster grid itself holds a repeated accent.
        val bar=meter(beats.map { sqrt(peak(it).second.coerceAtLeast(0.0)) })
        return RhythmPulse(beats,tempo,pulse.confidence,bar?.second,bar?.third,false)
    }

    private fun meter(strengths:List<Double>):Triple<Double,Int,Int>? {
        // Only label bar-one when stronger onsets recur at that phase across bars.
        val meter=(listOf(3,4).flatMap{m->
            (0 until m).mapNotNull{ offset->
                val accents=strengths.filterIndexed{i,_->i%m==offset}
                val weak=strengths.filterIndexed{i,_->i%m!=offset}
                if(accents.size<4) null else {
                    val mean=weak.average().coerceAtLeast(1e-6)
                    if(accents.count{it>=mean*1.13}*4<accents.size*3) null
                    else Triple(accents.average()/mean,m,offset)
                }
            }
        }).sortedByDescending{it.first}
        return meter.firstOrNull()?.takeIf { top ->
            top.first >= 1.32 && (meter.getOrNull(1)?.let{top.first > it.first*1.10} ?: true)
        }
    }
}
