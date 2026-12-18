package com.shubab.app

import kotlin.math.*

/**
 * Opt-in, offline research pass. Never called by normal playback or cached
 * analysis. Existing events keep their original time and strength.
 */
internal object SoftSnareTrial {
    private const val WINDOW = 13
    private const val MAX_SECONDS = 600
    private const val COEFFICIENTS_PER_BAND = 10

    fun augment(audio: AudioData, baseline: FollowMap, check: () -> Unit = {}): FollowMap {
        val rate = audio.sampleRate
        val bank = coefficients(rate) ?: return baseline
        val existing = baseline.tracks[2]
        if (existing.size < 5 || audio.frames.toLong() > MAX_SECONDS.toLong()*rate) return baseline
        val hop = rate/200
        val n = audio.frames/hop
        if (n < 36) return baseline
        val dt = hop.toDouble()/rate
        val left = audio.samples.firstOrNull() ?: return baseline
        val right = audio.samples.getOrNull(1)
        val energy = Array(12) { DoubleArray(n) }
        val history = Array(9) { DoubleArray(n) }
        val median = DoubleArray(WINDOW)
        val low = DoubleArray(n)
        val high = DoubleArray(n)
        val lowPast = DoubleArray(n)
        val highPast = DoubleArray(n)
        for (band in energy.indices) {
            val off = band*COEFFICIENTS_PER_BAND
            val b0=bank[off]; val b1=bank[off+1]; val b2=bank[off+2]; val a1=bank[off+3]; val a2=bank[off+4]
            val c0=bank[off+5]; val c1=bank[off+6]; val c2=bank[off+7]; val d1=bank[off+8]; val d2=bank[off+9]
            var z1=0.0; var z2=0.0; var w1=0.0; var w2=0.0
            for (i in 0 until n) {
                if (i%512==0) check()
                var sum=0.0
                for (j in i*hop until (i+1)*hop) {
                    val x=if (right==null) left[j].toDouble() else (left[j].toDouble()+right[j])*.5
                    val y=b0*x+z1
                    z1=b1*x-a1*y+z2; z2=b2*x-a2*y
                    val v=c0*y+w1
                    w1=c1*y-d1*v+w2; w2=c2*y-d2*v
                    sum+=v*v
                }
                energy[band][i]=sum/hop
            }
            if (band !in 1..9) continue
            for (i in 0 until n) {
                if (i%512==0) check()
                // Use preceding energy as background. This is an offline analysis
                // window, not a look-ahead or delay in the playback thread.
                for (j in median.indices) median[j]=energy[band][(i+j-11).coerceIn(0,n-1)]
                median.sort()
                val h=median[WINDOW/2]
                history[band-1][i]=h
                if (band<=4) { low[i]+=energy[band][i]; lowPast[i]+=h }
                if (band>=6) { high[i]+=energy[band][i]; highPast[i]+=h }
            }
        }
        val sortedLow=low.sortedArray()
        val middle=(sortedLow[n/2]+sortedLow[(n-1)/2])*.5
        val floor=max(1e-16,max(middle*.1,sortedLow.last()*1e-5))
        val bodyRise=DoubleArray(n) { (low[it]-lowPast[it]).coerceAtLeast(0.0)/(lowPast[it]+floor) }
        val edgeRise=DoubleArray(n) { (high[it]-highPast[it]).coerceAtLeast(0.0)/(highPast[it]+floor) }
        val flux=DoubleArray(n) { ln1p(bodyRise[it])+.38*ln1p(edgeRise[it]) }

        fun feature(i:Int):DoubleArray {
            val f=DoubleArray(11)
            val here=DoubleArray(12) { band -> average(energy[band],i-2,i+5) }
            val maxHere=here.maxOrNull() ?: 0.0
            for (band in 1..9) {
                val past=average(history[band-1],i-2,i+5)
                f[band-1]=log10(max(here[band]-past,maxHere*.005+1e-13))
            }
            val mean=(0..8).sumOf{f[it]}/9
            for (band in 0..8) f[band]-=mean
            val body=average(low,i-2,i+5)
            val tail=average(low,i+8,i+15)
            val upper=average(high,i-2,i+5)
            f[9]=.3*log10((body+1e-13)/(tail+1e-13))
            f[10]=.25*log10((body+1e-13)/(upper+1e-13))
            return f
        }

        fun templates(hits:List<Strike>):List<DoubleArray> = hits.mapNotNull { hit ->
            val j=(hit.time/dt).roundToInt()
            if (j<12 || j>=n-18) null
            else feature((j-2 until j+6).maxBy{bodyRise[it]})
        }
        val snare=templates(existing)
        if (snare.size<5) return baseline
        val kick=templates(baseline.tracks[1])
        val hat=templates(baseline.tracks[3])
        val nearest=DoubleArray(5)
        fun distance(f:DoubleArray,t:List<DoubleArray>):Double {
            if(t.isEmpty()) return 10.0
            nearest.fill(Double.POSITIVE_INFINITY)
            for (other in t) {
                var dist=0.0
                for (j in f.indices) {
                    val d=f[j]-other[j]
                    dist+=d*d
                }
                dist/=f.size
                if (dist>=nearest.last()) continue
                var at=nearest.lastIndex
                while (at>0 && dist<nearest[at-1]) { nearest[at]=nearest[at-1]; at-- }
                nearest[at]=dist
            }
            val count=min(nearest.size,t.size)
            return (0 until count).sumOf{nearest[it]}/count
        }
        val additions=mutableListOf<Strike>()
        val bodyReference=max(floor,sortedLow[(n*.90).toInt().coerceAtMost(n-1)])
        for (i in peaks(flux,check)) {
            check()
            if (i<10 || i>=n-16 || bodyRise[i]<=1 || edgeRise[i]<=.30) continue
            val time=i*dt
            if (near(existing,time,.075) || near(baseline.tracks[1],time,.027) ||
                time-(additions.lastOrNull()?.time ?: -1.0)<=.075) continue
            val body=average(low,i-2,i+5)
            val tail=average(low,i+7,i+14)
            // Backing instruments can match one spectrum but often do not
            // recede like a new short snare body. Gate only the added strikes.
            if ((body+1e-10)/(tail+1e-10)<2) continue
            val f=feature(i)
            val ds=distance(f,snare)
            if (ds>.16 || ds>=min(distance(f,kick),distance(f,hat))*.72) continue
            val level=(.42*(body/bodyReference).pow(.25)).coerceIn(.22,.68).toFloat()
            additions+=Strike(time,level)
        }
        if(additions.isEmpty()) return baseline
        val tracks=baseline.tracks.copyOf()
        tracks[2]=(existing+additions).sortedBy{it.time}
        return FollowMap(tracks,baseline.beats,baseline.roots,baseline.kicks,
            baseline.downbeatIndex,baseline.beatsPerBar)
    }

    private fun average(x:DoubleArray,start:Int,end:Int):Double {
        var sum=0.0
        for(i in start until end) sum+=x[i]
        return sum/(end-start)
    }

    private fun near(a:List<Strike>,time:Double,tolerance:Double):Boolean {
        val i=a.binarySearch{it.time.compareTo(time)}
        if(i>=0) return true
        val at=-i-1
        return (a.getOrNull(at)?.time ?: Double.POSITIVE_INFINITY)-time<tolerance ||
            time-(a.getOrNull(at-1)?.time ?: Double.NEGATIVE_INFINITY)<tolerance
    }

    private fun peaks(x:DoubleArray,check:()->Unit):List<Int> {
        val local=mutableListOf<Int>()
        var i=1
        while(i<x.lastIndex) {
            if(i%512==0) check()
            if (x[i]>=.45 && x[i]>x[i-1]) {
                var end=i
                while(end+1<x.size && x[end+1]==x[i]) end++
                if(end<x.lastIndex && x[end+1]<x[i]) local+=(i+end)/2
                i=end+1
            } else i++
        }
        val blocked=BooleanArray(x.size)
        val result=mutableListOf<Int>()
        for (p in local.sortedWith(compareByDescending<Int>{x[it]}.thenByDescending{it})) {
            if (blocked[p]) continue
            for(j in max(0,p-7)..min(x.lastIndex,p+7)) blocked[j]=true
            var lo=x[p]; var hi=x[p]
            var j=p-1
            while(j>=0 && x[j]<=x[p]) { lo=min(lo,x[j]); j-- }
            j=p+1
            while(j<x.size && x[j]<=x[p]) { hi=min(hi,x[j]); j++ }
            if(x[p]-max(lo,hi)>=.24) result+=p
        }
        return result.sorted()
    }

    // Two Butterworth SOS sections per band (generated for these analysis
    // sample rates, equivalent to the host validation filter bank).
    private fun coefficients(rate:Int):DoubleArray? = when(rate) {
        44100 -> doubleArrayOf(
            1.8159553249168232e-05, 3.6319106498336465e-05, 1.8159553249168232e-05, -1.9922974693670759, 0.9925627268304196, 1.0, -2.0, 1.0, -1.9952843338851751, 0.9953862663197963,
            1.526672771092229e-05, 3.053345542184458e-05, 1.526672771092229e-05, -1.9931695324880274, 0.9937604265616936, 1.0, -2.0, 1.0, -1.9948376481723096, 0.9951887115056153,
            3.221897216955467e-05, 6.443794433910934e-05, 3.221897216955467e-05, -1.9896984445420431, 0.990928464264555, 1.0, -2.0, 1.0, -1.9922903620081005, 0.9930181168827629,
            9.808034303211283e-05, 0.00019616068606422566, 9.808034303211283e-05, -1.981011798480753, 0.9838644097988679, 1.0, -2.0, 1.0, -1.986589356393468, 0.9881294237611772,
            0.0002623570270863662, 0.0005247140541727324, 0.0002623570270863662, -1.9664469059395284, 0.9734412572900809, 1.0, -2.0, 1.0, -1.977109144401705, 0.9807622558740018,
            0.000669635365853576, 0.001339270731707152, 0.000669635365853576, -1.9401033724480554, 0.957535048108382, 1.0, -2.0, 1.0, -1.9602977381594464, 0.9693216248607242,
            0.0017218748752441083, 0.0034437497504882166, 0.0017218748752441083, -1.8880849443600254, 0.9319468391159146, 1.0, -2.0, 1.0, -1.928290052636681, 0.950834644791351,
            0.0037645884307995134, 0.007529176861599027, 0.0037645884307995134, -1.7951185221107882, 0.9005707697326556, 1.0, -2.0, 1.0, -1.8697589293169012, 0.9262469435476613,
            0.009891557580910284, 0.019783115161820568, 0.009891557580910284, -1.5832053206959789, 0.8396008156723818, 1.0, -2.0, 1.0, -1.7458068778641687, 0.8803882451059019,
            0.02517611455440142, 0.05035222910880284, 0.02517611455440142, -1.130258788822243, 0.7498538562105205, 1.0, -2.0, 1.0, -1.4794087765773052, 0.8060234597861995,
            0.05720037252485558, 0.11440074504971116, 0.05720037252485558, -0.25904362613149406, 0.646940812520701, 1.0, -2.0, 1.0, -0.921751383097888, 0.6919965750818738,
            0.11205520560606869, -0.22411041121213737, 0.11205520560606869, 0.05876417738786304, 0.5078021239007334, 1.0, 2.0, 1.0, 1.0251049589966565, 0.5990725733087671,
        )
        48000 -> doubleArrayOf(
            1.5336008368362247e-05, 3.0672016736724495e-05, 1.5336008368362247e-05, -1.9929409533022862, 0.9931649258352736, 1.0, -2.0, 1.0, -1.9956742881941962, 0.9957603457465986,
            1.2892451121279373e-05, 2.5784902242558747e-05, 1.2892451121279373e-05, -1.9937670160426966, 0.9942659207067761, 1.0, -2.0, 1.0, -1.9952823857031177, 0.9955787780149736,
            2.7213807988318876e-05, 5.442761597663775e-05, 2.7213807988318876e-05, -1.9906237400306261, 0.9916623999294988, 1.0, -2.0, 1.0, -1.992969137170373, 0.9935836159546468,
            8.288384398727246e-05, 0.00016576768797454491, 8.288384398727246e-05, -1.982755896840664, 0.9851654516948238, 1.0, -2.0, 1.0, -1.9877882024895952, 0.9890888270134757,
            0.00022186711189941085, 0.0004437342237988217, 0.00022186711189941085, -1.9696609377881467, 0.9755717456724604, 1.0, -2.0, 1.0, -1.9792261004790848, 0.9823122444986554,
            0.0005669138669584783, 0.0011338277339169565, 0.0005669138669584783, -1.94617106643317, 0.9609136370035124, 1.0, -2.0, 1.0, -1.9641546693159282, 0.9717820831214392,
            0.0014603163055277339, 0.0029206326110554678, 0.0014603163055277339, -1.9001393600192396, 0.9372852605261639, 1.0, -2.0, 1.0, -1.9356780314513573, 0.9547513252414535,
            0.0031998289668439673, 0.006399657933687935, 0.0031998289668439673, -1.8187298451834002, 0.908218424362383, 1.0, -2.0, 1.0, -1.884220417058403, 0.932079720124962,
            0.008442692929079948, 0.016885385858159897, 0.008442692929079948, -1.6328682606287102, 0.8514091855041606, 1.0, -2.0, 1.0, -1.775396473512488, 0.8897566027905239,
            0.021620718376497018, 0.043241436752994036, 0.021620718376497018, -1.2339857414329085, 0.7667014747307401, 1.0, -2.0, 1.0, -1.5419613337775344, 0.8211853315718306,
            0.04948995626867707, 0.09897991253735414, 0.04948995626867707, -0.452257502142396, 0.6660854654633959, 1.0, -2.0, 1.0, -1.049456490975281, 0.7170134687449701,
            0.09763107293781743, -0.19526214587563487, 0.09763107293781743, -0.14503442210236406, 0.5567243968473305, 1.0, 2.0, 1.0, 0.7664504653755215, 0.5987403017021773,
        )
        else -> null
    }
}
