package com.shubab.app

import kotlin.math.*

/** Conservative fallback for a rejected but repeatedly supported half-tempo clock. */
internal object SlowPhaseRecovery {
    private fun sample(x:DoubleArray,i:Double):Double {
        val lo=floor(i).toInt()
        if(lo<0 || lo>=x.lastIndex) return 0.0
        return x[lo]+(x[lo+1]-x[lo])*(i-lo)
    }

    fun recover(attack:List<Double>, body:DoubleArray, fps:Double, legacyBpm:Int?, check:()->Unit):RhythmPulse? {
        // A broad search here can turn alternating ornaments into a false beat.
        val hint=legacyBpm?.takeIf { it in 112..164 } ?: return null
        return fit(attack,body,fps,hint/2.0,check)
    }

    internal fun fit(attack:List<Double>, body:DoubleArray, fps:Double, nominalBpm:Double, check:()->Unit):RhythmPulse? {
        val nominal=60*fps/nominalBpm
        if (!nominal.isFinite() || nominal<35 || attack.size!=body.size ||
            body.size<nominal*24 || body.size>1_000_000) return null
        val q=body.sorted().let{it[it.lastIndex*99/100]}
        val peak=attack.sorted().let{it[it.lastIndex*99/100]}
        if(q<.045 || peak<.05) return null
        val env=DoubleArray(body.size){ .37*sqrt(attack[it].coerceIn(0.0,peak))+.63*sqrt(body[it].coerceIn(0.0,q)) }
        val sigma=(nominal*.025).coerceIn(1.0,5.0)
        val wing=(sigma*3).roundToInt()
        val kernel=DoubleArray(wing*2+1){exp(-.5*((it-wing)/sigma).pow(2))}
        val mass=kernel.sum()
        val sm=DoubleArray(env.size){ i->
            if(i%4096==0) check()
            var z=0.0
            for(j in kernel.indices) z+=kernel[j]*env.getOrElse(i+j-wing){0.0}
            z/mass
        }
        // Search the period with measurements across the track, then locate
        // local timing separately. Offset changes are capped to block jumps to an offbeat.
        val candidates=ArrayList<Pair<Double,Double>>()
        for (i in -28..28) {
            check()
            val t=nominal*(1+i*.00095)
            val n=(sm.size/t).toInt()
            val cadence=((n-2)/220).coerceAtLeast(1)
            val phases=max(24,(t*.88).roundToInt())
            val values=DoubleArray(((n-3)/cadence+1).coerceAtLeast(1))
            var win=0.0
            for(s in 0 until phases) {
                var count=0
                for(k in 1 until n-1 step cadence) values[count++]=sample(sm,k*t+s*t/phases)
                if(count<12) continue
                val xs=values.copyOf(count).apply{sort()}
                val mean=xs.average()
                win=max(win,min(mean*1.30,xs[count/4]+mean*.35))
            }
            candidates+=t to win
        }
        val best=candidates.maxOf{it.second}
        val diverse=arrayListOf(nominal)
        candidates.sortedByDescending{it.second}.forEach{(period,score)->
            if(diverse.size<7 && score>=best*.945 && diverse.none{abs(it-period)<nominal*.0035}) diverse+=period
        }
        return diverse.mapNotNull{period->fitPhase(env,sm,period,fps,nominalBpm,check)}.maxByOrNull{it.second}?.first
    }

    private fun fitPhase(env:DoubleArray,sm:DoubleArray,period:Double,fps:Double,nominalBpm:Double,check:()->Unit):
            Pair<RhythmPulse,Double>? {
        val count=(sm.size/period).toInt()-1
        val n=(period*.5).roundToInt().coerceIn(26,80)
        val offsets=DoubleArray(n){it*period/n}
        fun wrap(x:Double):Double=x-period*floor(x/period+.5)
        val step=6
        val centers=(0 until count step step).toList()
        val obs=centers.map{ c->
            check()
            val lo=max(0,c-7);val hi=min(count-1,c+7)
            DoubleArray(n){s-> (lo..hi).sumOf{sample(sm,it*period+offsets[s])}/(hi-lo+1)}
        }
        if(obs.size<4) return null
        val costs=Array(n){ i-> DoubleArray(n){j->
            val diff=abs(wrap(offsets[j]-offsets[i]))
            if(diff>.185*period) 10.0 else .035*(diff/(period*.10)).pow(2)
        }}
        var cumulative=obs.first()
        val from=Array(obs.size){IntArray(n)}
        for (k in 1 until obs.size) {
            val next=DoubleArray(n)
            for (j in 0 until n) {
                val i=(0 until n).maxBy{cumulative[it]-costs[it][j]}
                from[k][j]=i
                next[j]=obs[k][j]+cumulative[i]-costs[i][j]
            }
            cumulative=next
        }
        val path=IntArray(obs.size)
        path[path.lastIndex]=cumulative.indices.maxBy{cumulative[it]}
        for(k in path.lastIndex downTo 1) path[k-1]=from[k][path[k]]
        val contrasts=DoubleArray(path.size){k->
            val site=path[k]
            val alt=obs[k].indices.filter{abs(wrap(offsets[it]-offsets[site]))>.24*period}.maxOf{obs[k][it]}
            obs[k][site]/alt.coerceAtLeast(1e-7)
        }
        val sorted=contrasts.sorted()
        if(sorted[sorted.size/2]<1.025 || contrasts.count{it>=1.055}<contrasts.size*.36) return null
        // Reject a single good section carrying an otherwise unsupported rhythm.
        val thirds=(0..2).map{contrasts.slice(it*contrasts.size/3 until (it+1)*contrasts.size/3)}
        if(thirds.any{part->part.count{it>=.985}<part.size*.60}) return null
        val shifts=DoubleArray(path.size)
        shifts[0]=wrap(offsets[path[0]])
        for(k in 1 until shifts.size) shifts[k]=shifts[k-1]+wrap(offsets[path[k]]-offsets[path[k-1]])
        val radius=(period*.073).roundToInt().coerceAtLeast(2)
        val strength=env.filter{it>1e-4}.sorted()
        if(strength.size<24) return null
        val minAttack=strength[strength.lastIndex/4]*.55
        val beats=ArrayList<Double>(count)
        var supported=0
        for(k in 0 until count) {
            val j=(k/step).coerceAtMost(shifts.lastIndex)
            val frac=(k%step)/step.toDouble()
            val phase=if(j==shifts.lastIndex) shifts[j] else shifts[j]+frac*(shifts[j+1]-shifts[j])
            val predicted=k*period+phase
            val center=predicted.roundToInt()
            val lo=max(0,center-radius); val hi=min(env.lastIndex,center+radius)
            if(lo>hi) continue
            val hit=(lo..hi).maxBy{env[it]-.10*((it-predicted)/radius).pow(2)}
            if(env[hit]>=minAttack) supported++
            // Retain local beat geometry. Do not manufacture a drum or bass strike.
            beats+=hit/fps
        }
        if(beats.size<24 || supported<beats.size*.84) return null
        val gaps=beats.zipWithNext{a,b->b-a}.sorted()
        if(gaps.first()<.69*period/fps || gaps.last()>1.31*period/fps) return null
        val tempo=(60*(beats.size-1)/(beats.last()-beats.first())).roundToInt()
        if(abs(tempo-nominalBpm)>4) return null
        val confidence=(.53+.6*(sorted[sorted.size/2]-1.0)).coerceAtMost(.82)
        val score = sorted[sorted.size/2] + .25*contrasts.count{it>=1.055}/contrasts.size +
            .03*obs.indices.map{obs[it][path[it]]}.average()
        return RhythmPulse(beats,tempo,confidence,null,null,true) to score
    }
}
