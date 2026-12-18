package com.shubab.app

import kotlin.math.*
import org.jtransforms.fft.DoubleFFT_1D

enum class FollowMode(val title:String) {
    FREE("자유 연주"), SOURCE("원곡 추종"), GRID("박자 추종"), CHORD("코드 추종"), KICK("킥 추종")
}

// This is a restrained production match, not a source separation or an RT60 estimator.
internal data class FollowSoundProfile(val room:Float, val tone:Float, val dynamics:Float, val width:Float)
internal data class StrikeColor(val room:Float?, val tone:Float, val width:Float)

// Times refer to source seconds, including on seek and when changing export rate.
internal class Strike(val time:Double, val level:Float, val note:Int=0,
    val duration:Double=0.0, internal val contour:DoubleArray?=null, internal val color:StrikeColor?=null,
    internal val contourStep:Double=.02) {
    internal fun withColor(value:StrikeColor?, hold:Double=duration)=Strike(time,level,note,hold,contour,value,contourStep)
    private val hz=noteFrequency(note)
    fun cycles(seconds:Double):Double {
        val curve=contour ?: return seconds*hz
        val index=seconds/contourStep
        val i=index.toInt().coerceAtMost(curve.lastIndex-1)
        return curve[i]+(curve[i+1]-curve[i])*(index-i)
    }
}
class FollowMap internal constructor(internal val tracks:Array<List<Strike>>,internal val beats:DoubleArray,
    internal val roots:List<Strike>,internal val kicks:List<Strike>,
    internal val downbeatIndex:Int?=null,internal val beatsPerBar:Int?=null) {
    private val bassProfile=match(tracks[0])
    private val drumProfile=match(tracks[1]+tracks[2]+tracks[3])
    internal fun profile(bass:Boolean):FollowSoundProfile?=if(bass) bassProfile else drumProfile

    private fun match(events:List<Strike>):FollowSoundProfile? {
        val evidence=events.mapNotNull { it.color }
        if(evidence.isEmpty()) return null
        fun median(samples:List<Float>):Float = samples.sorted().let { it.getOrElse(it.size/2){0f} }
        val levels=events.map{it.level}.sorted()
        val dynamics=(levels[levels.lastIndex*9/10]-levels[levels.lastIndex/10]).coerceIn(0f,1f)
        return FollowSoundProfile(median(evidence.mapNotNull{it.room}),
            median(evidence.map{it.tone}),dynamics,median(evidence.map{it.width}))
    }

    internal fun available(mode:FollowMode,bass:Boolean)=when(mode) {
        FollowMode.FREE -> true
        FollowMode.SOURCE -> if(bass) tracks[0].isNotEmpty() else (1..3).any{tracks[it].isNotEmpty()}
        FollowMode.GRID -> beats.size>=2
        FollowMode.CHORD -> roots.isNotEmpty() && beats.size>=2
        FollowMode.KICK -> kicks.isNotEmpty()
    }
}

internal class FollowCursor {
    private var index = -1
    private var last:List<Strike>?=null
    fun at(events:List<Strike>,time:Double):Strike? {
        if(last!==events || index>=0 && events[index].time>time ||
            index+2<events.size && events[index+2].time<=time) {
            last=events
            val k=events.binarySearch { it.time.compareTo(time) }
            index=if(k>=0) k else -k-2
        } else if(index+1<events.size && events[index+1].time<=time) index++
        return if(index<0) null else events[index]
    }
}

internal object FollowAnalysis {
    // A solo vocal can provide timing but is not evidence for bass notes or drum attacks.
    fun timingOnly(music: MusicResult): FollowMap = FollowMap(
        Array(4) { emptyList<Strike>() },
        music.pulse?.beats.orEmpty().toDoubleArray(),
        emptyList(), emptyList(),
    )

    fun read(audio:AudioData, music:MusicResult,check:()->Unit={}):FollowMap =
        analyze(audio,music,bassReference=false,check)

    // The user explicitly supplied an aligned bass stem, not a full mix.
    fun readBassReference(audio:AudioData,check:()->Unit={}):FollowMap =
        analyze(audio,MusicResult(emptyList(),emptyList(),null,null),bassReference=true,check)

    private fun analyze(audio:AudioData,music:MusicResult,bassReference:Boolean,check:()->Unit):FollowMap {
        val rate=audio.sampleRate
        val hop=max(1,rate/100)
        val n=(audio.frames.toLong()+hop-1).div(hop).toInt()
        val dt=hop.toDouble()/rate
        val bands=Array(3){DoubleArray(n)}
        val stereoSide=DoubleArray(n)
        val stereoMid=DoubleArray(n)
        val stride=max(1,rate/2000)
        val low=FloatArray(audio.frames/stride+1)
        val a=1-exp(-2*PI*145/rate)
        val b=1-exp(-2*PI*1900/rate)
        val dc=1-exp(-2*PI*25/rate)
        var x=0.0;var y=0.0;var z=0.0;var mid=0.0;var bias=0.0
        val left=audio.samples[0];val right=audio.samples.getOrNull(1)
        for(i in 0 until n) {
            if(i%50==0) check()
            var l=0.0;var m=0.0;var h=0.0;var side=0.0;var center=0.0
            val start=i*hop
            for(j in start until start+min(hop,audio.frames-start)) {
                val v=if(right==null) left[j].toDouble() else (left[j]+right[j])*.5
                if(right!=null) {
                    val d=(left[j]-right[j])*.5
                    side+=d*d
                    center+=v*v
                }
                bias+=dc*(v-bias)
                x+=a*(v-bias-x);y+=a*(x-y);z+=a*(y-z)
                mid+=b*(v-mid)
                if(j%stride==0) low[j/stride]=z.toFloat()
                l+=y*y;m+=(mid-x)*(mid-x);h+=(v-mid)*(v-mid)
            }
            stereoSide[i]=side/hop;stereoMid[i]=center/hop
            bands[0][i]=sqrt(l/hop);bands[1][i]=sqrt(m/hop);bands[2][i]=sqrt(h/hop)
        }
        // Split the slowly evolving part of each band from percussive attacks.
        val transient=Array(3){k->
            val window=DoubleArray(13)
            DoubleArray(n){i->
                for(j in window.indices) window[j]=bands[k][(i+j-6).coerceIn(0,n-1)]
                window.sort()
                max(0.0,bands[k][i]-window[6])
            }
        }
        fun fineAttack(block:Int,lane:Int):Double {
            val begin=max(0,(block-1)*hop)
            val end=min(audio.frames.toLong(),(block.toLong()+2)*hop).toInt()
            val width=max(1,rate/1000)
            var best=0.0;var edge=block*hop;var prior=0.0;var prev=0.0
            for(j in begin until end step width) {
                var energy=0.0
                for(f in j until min(end,j+width)) {
                    val v=if(right==null) left[f].toDouble() else (left[f]+right[f])*.5
                    val x=v-prev
                    energy+=x*x;prev=v
                }
                val rms=sqrt(energy/width)
                val rise=rms-prior
                if(j>begin && rise>best*1.35){best=rise;edge=j}
                prior=rms
            }
            return max(0,edge-width*(if(lane==2) 3 else 1)).toDouble()/rate
        }
        val sr=rate.toDouble()/stride
        val firstLag=max(2,(sr/158).toInt())
        val maxLag=max(firstLag+2,ceil(sr/24).toInt())
        val kickLagCap=min(maxLag,ceil(sr/31).toInt())
        fun isPitchedAttack(edge:Double, hit:Int):Boolean {
            // A bass transient may decay like a kick. Reject only when one period
            // explains the low waveform both at the edge and after it. Decaying
            // envelopes are permitted; slides, clicks and overlapping attacks are not.
            val begin=(edge*sr).roundToInt()
            val width=max(1,(sr*.024).roundToInt())
            val near=(sr*.010).roundToInt()
            val middle=(sr*.032).roundToInt()
            val late=(sr*.062).roundToInt()
            if(begin<0 || begin+late+width+kickLagCap>=low.size || hit+6>=n) return false
            fun similarity(offset:Int,lag:Int):Double {
                var dot=0.0;var a=0.0;var b=0.0
                for(j in begin+offset until begin+offset+width) {
                    val u=low[j].toDouble();val v=low[j+lag].toDouble()
                    dot+=u*v;a+=u*u;b+=v*v
                }
                return if(a>1e-8 && b>1e-8) dot/sqrt(a*b) else 0.0
            }
            val lag=(firstLag..kickLagCap).maxBy { similarity(late,it) }
            if(similarity(late,lag)<.982 || similarity(middle,lag)<.980 ||
                similarity(near,lag)<.975 || similarity(0,lag)<.930) return false
            // An extra high-band click over a periodic bass tail is drum evidence.
            val earlyHigh=max(bands[2][hit],bands[2][hit+1])
            val settledHigh=(hit+3..hit+6).map{bands[2][it]}.average()
            val earlyLow=max(bands[0][hit],bands[0][hit+1])
            return earlyHigh<=max(earlyLow*.075,settledHigh*2.4)
        }
        val tracks=Array(4){mutableListOf<Strike>()}
        val sounds = BassKickEvidence(audio)
        val tailSnareCandidates=mutableListOf<Strike>()
        val drumBodyPole=1-exp(-2*PI*430/rate)
        fun hasIndependentSnareBody(time:Double):Boolean {
            // When the upper band keeps ringing, check for a separate low-mid
            // impact which rises promptly and decays under the upper tail.
            val at=(time*rate).roundToInt()
            val before=at-(.040*rate).roundToInt()
            val early=at-(.004*rate).roundToInt()
            val earlyEnd=at+(.025*rate).roundToInt()
            val beforeEnd=at-(.009*rate).roundToInt()
            val tail=at+(.090*rate).roundToInt()
            val end=at+(.150*rate).roundToInt()
            if(before<0 || end>audio.frames) return false
            var lo=0.0;var body=0.0;var high=0.0
            var beforeBody=0.0;var beforeUpper=0.0
            var attackBody=0.0;var attackUpper=0.0;var tailBody=0.0
            for(j in max(0,before-(.020*rate).roundToInt()) until end) {
                val v=if(right==null) left[j].toDouble() else (left[j]+right[j])*.5
                lo+=a*(v-lo);body+=drumBodyPole*(v-body);high+=b*(v-high)
                val lowMid=body-lo;val upperMid=high-body
                if(j in before until beforeEnd) {
                    beforeBody+=lowMid*lowMid;beforeUpper+=upperMid*upperMid
                } else if(j in early until earlyEnd) {
                    attackBody+=lowMid*lowMid;attackUpper+=upperMid*upperMid
                } else if(j>=tail) tailBody+=lowMid*lowMid
            }
            val bodyAttack=attackBody/(earlyEnd-early)
            val upperAttack=attackUpper/(earlyEnd-early)
            return bodyAttack>=max(1e-10,beforeBody/(beforeEnd-before)*10) &&
                upperAttack>=max(1e-10,beforeUpper/(beforeEnd-before)*4) &&
                bodyAttack>=tailBody/(end-tail)*2 &&
                bodyAttack>=upperAttack*.5
        }
        val peaks=bands.map{it.maxOrNull()?:0.0}
        for(k in 0 until (if(bassReference) 0 else 3)) {
            val env=bands[k]
            var previous=-1.0
            var mean=0.0
            for(i in 0 until n-2) {
                if(i%500==0) check()
                val now=max(env[i],env[i+1])
                val before=if(i==0) 0.0 else env[i-1]
                val gate=max(max(.0008,peaks[k]*.045),max(mean*1.55,before*1.65))
                mean+=.1*(env[i]-mean)
                if(now<gate || i*dt-previous < if(k==2) .052 else .085) continue
                val hit=if(env[i]<now*.28) i+1 else i
                fun band(lane:Int):Double {
                    var energy=0.0
                    for(j in hit until min(n,hit+4)) energy+=bands[lane][j]*bands[lane][j]
                    return sqrt(energy/4)
                }
                val lo=band(0);val body=band(1);val hi=band(2)
                if(k==0 && (lo<body*.86 || lo<hi*.35)) continue
                if(k==1 && (body<lo*.62 || body<hi*.65 || hi<body*.105)) continue
                if(k==2 && (hi<body*.54 || hi<lo*.2)) continue
                val carryingTail=k==1 && hit+15<n &&
                    (hit+9..hit+15).count{bands[1][it]>body*.44 && bands[2][it]>hi*.45}>=4
                if(carryingTail && !hasIndependentSnareBody(hit*dt)) continue
                val peak=(hit..min(n-1,hit+3)).maxOf{env[it]}
                if(k==0 && hit+12<n && (hit+8..hit+12).count{env[it]>peak*.68}>=3) continue
                val edge=fineAttack(hit,k)
                val time=if(abs(edge-hit*dt)<(if(k==1) .014 else .006)) edge else hit*dt
                if(k==0 && (isPitchedAttack(time,hit) || sounds.hasThinTonalBody(time))) continue
                val strike=Strike(time,sqrt(peak/peaks[k]).toFloat().coerceIn(.22f,1f))
                if(carryingTail) {
                    tailSnareCandidates+=strike
                } else {
                    previous=time
                    tracks[k+1]+=strike
                }
            }
        }
        // Normalized autocorrelation on decimated bass. Integrate phase so bends don't reset the waveform.
        val width=(sr*.050).toInt()
        val corr=DoubleArray(maxLag+2)
        val pitches=ArrayList<Double>()
        var startTime=0.0;var peak=0.0
        var pendingOctaveHz=0.0
        var pendingOctaveTime=0.0
        var pendingOctaveLevel=0.0
        fun usePendingAsContinuation() {
            if(pendingOctaveHz>0 && pitches.isNotEmpty()) {
                pitches+=pitches.last()
                peak=max(peak,pendingOctaveLevel)
            }
            pendingOctaveHz=0.0
        }
        fun finish() {
            usePendingAsContinuation()
            val onset=(startTime/dt).roundToInt()
            val coincident=(1..2).any { lane ->
                val ix=tracks[lane].binarySearch{it.time.compareTo(startTime-.065)}
                val hit=tracks[lane].getOrNull(if(ix<0) -ix-1 else ix)
                hit!=null && hit.time<startTime+.035
            }
            val decayLikeDrum=coincident && (pitches.size<7 || (onset+13<n && bands[0][onset+13]<peak*.49 && pitches.size<18))
            val stableHz=if(pitches.size>=4) {
                val mid=pitches.sorted()[pitches.size/2]
                mid.takeIf { pitches.count { f -> abs(f/mid-1)<.055 } >= pitches.size*.72 }
            } else null
            val percussive=decayLikeDrum && (stableHz==null ||
                !sounds.hasStableLowLine(startTime,stableHz,pitches.size*2*dt))
            val requiredPitchFrames=if(bassReference) 4 else 5
            if(pitches.size>=requiredPitchFrames && !percussive) {
                // Pitch needs several cycles to stabilize. Recover a nearby rising edge on the original clock.
                val prev=tracks[0].lastOrNull()
                val earliest=max(0,onset-12)
                var edge=onset
                var best=0.0
                for(j in earliest..min(n-3,onset+1)) {
                    if(prev!=null && j*dt<prev.time+prev.duration-.005) continue
                    val old=(bands[0][max(0,j-1)]+bands[0][max(0,j-2)])*.5
                    val body=(bands[0][j]+bands[0][j+1]+bands[0][j+2])/3
                    val strength=(body-old)+.45*transient[1][j]+.3*transient[2][j]
                    if(body>peak*.30 && strength>max(best*1.32,peak*.10)) {
                        best=strength;edge=j
                    }
                }
                while(edge>earliest && edge>1 && (transient[2][edge-1]>peak*.055 || bands[0][edge-1]>bands[0][edge-2]*1.28)) edge--
                // A strong drum can precede a pluck. Move only the leading edge,
                // and only when a separate broadband rise survives two frames.
                if(!bassReference && onset-edge>=7) {
                    val second=sounds.secondAttack(edge*dt,startTime)
                    if(second!=null) edge=(second/dt).roundToInt()
                }
                val start=max(prev?.time?.plus(.001) ?: 0.0,if(edge==0) 0.0 else edge*dt-.005)
                val contourStep=2*dt
                val lead=max(0,((startTime-start)/contourStep).roundToInt())
                val path=DoubleArray(pitches.size+lead+1)
                val head=pitches.take(5).sorted()
                val reported=stableHz ?: head[head.size/2]
                val checkCenter=startTime+min(.09,pitches.size*dt)
                val octaveScale=if(sounds.lowerOctaveEvidence(checkCenter,reported,pitches.size*contourStep)) .5 else 1.0
                for(i in 0 until path.lastIndex) path[i+1]=path[i]+octaveScale*pitches[max(0,i-lead)]*contourStep
                val stableNote=reported*octaveScale
                val note=(69+12*log2(stableNote/440)).roundToInt().coerceIn(19,52)
                val kickEdge=if(!bassReference && reported in 29.0..50.0 && pitches.size*contourStep>=.235) {
                    val search=tracks[1].binarySearch{it.time.compareTo(start+.018)}
                    tracks[1].getOrNull(if(search>=0) search else -search-2)?.time?.takeIf{it>=start-.070}
                } else null
                val kickRing=kickEdge!=null && sounds.looksLikeSweepingDrum(kickEdge,reported)
                if(!kickRing && (octaveScale<1.0 || sounds.supportsBass(checkCenter,stableNote,pitches.size*contourStep))) tracks[0]+=Strike(start,sqrt(peak/max(1e-8,peaks[0])).toFloat().coerceIn(.22f,1f),
                    note,max(.02,startTime+pitches.size*2*dt-start),path,contourStep=contourStep)
            }
            pitches.clear();peak=0.0
        }
        for(i in 0 until n step 2) {
            if(i%50==0) check()
            val level=bands[0][i]
            val offset=(i*hop/stride-(width+kickLagCap)/2).coerceAtLeast(0)
            val availableLag=min(maxLag,low.size-width-offset-2)
            if(level<max(.001,peaks[0]*.053) || availableLag<kickLagCap) {finish();continue}
            for(lag in firstLag-1..availableLag+1) {
                var xy=0.0; var power=0.0
                for(j in offset until offset+width) {
                    val u=low[j].toDouble();val v=low[j+lag].toDouble()
                    xy+=u*v;power+=u*u+v*v
                }
                corr[lag]=2*xy/(power+1e-14)
            }
            // Keep the established tracking window for ordinary bass. Only extend
            // downward when the sub-bass period is exceptionally clear and stronger
            // than the shorter candidates, as on an A0 808 with a strong second partial.
            val best=(firstLag..kickLagCap).maxOf{corr[it]}
            val legacy=(firstLag..kickLagCap).firstOrNull{corr[it]>=max(.70,best-.08) && corr[it]>corr[it-1] && corr[it]>=corr[it+1]}
            val sub=(kickLagCap+1..availableLag).filter{corr[it]>=max(.93,best+.11) &&
                corr[it]>corr[it-1] && corr[it]>=corr[it+1]}.maxByOrNull{corr[it]}
            val shortest=sub ?: legacy
            if(shortest==null){finish();continue}
            // Preserve a supported lower period on a held note when its overtone grows.
            // Do not invent a sub-octave from a cold start. A genuine higher note
            // matches well at both periods; the longer period must be materially better.
            val previousHz=pitches.lastOrNull()
            val doubleStart=ceil(shortest*1.90).toInt()
            val doubleEnd=min(if(shortest<=kickLagCap) kickLagCap else availableLag,(shortest*2.10).toInt())
            var lag:Int=shortest
            if(previousHz!=null && abs(log2(sr/(shortest*2*previousHz)))<.07) {
                for(candidate in doubleStart..doubleEnd) {
                    if(corr[candidate]>max(.78,corr[lag]+if(lag==shortest) .018 else 0.0) &&
                        corr[candidate]>corr[candidate-1] && corr[candidate]>=corr[candidate+1]) lag=candidate
                }
            }
            val delta=.5*(corr[lag-1]-corr[lag+1])/(corr[lag-1]-2*corr[lag]+corr[lag+1])
            val hz=sr/(lag+delta)
            val reattack=i>=4 && pitches.size>4 && level>bands[0][i-2]*2.5 &&
                (i-4 until i).all{bands[0][it]<min(level*.64,peak*.45)}
            if(pendingOctaveHz>0) {
                if(abs(log2(hz/pendingOctaveHz))<=.075) {
                    // Confirm the octave without moving its initial time forward.
                    val picked=pendingOctaveHz
                    pendingOctaveHz=0.0
                    finish()
                    startTime=pendingOctaveTime
                    pitches+=picked;peak=pendingOctaveLevel
                    pitches+=hz;peak=max(peak,level)
                    continue
                }
                usePendingAsContinuation()
            }
            val jump=pitches.lastOrNull()?.let{abs(log2(hz/it))} ?: 0.0
            if(!reattack && abs(jump-1.0)<.10) {
                // Envelope/partial transitions can cause an isolated octave estimate.
                // A physically distinct onset is handled normally; a legato octave
                // only needs one more frame before it is accepted at the first time.
                pendingOctaveHz=hz;pendingOctaveTime=i*dt;pendingOctaveLevel=level
                continue
            }
            if(jump>.075 || reattack) finish()
            if(pitches.isEmpty()) startTime=i*dt
            pitches+=hz;peak=max(peak,level)
        }
        finish()
        // A decaying kick can dominate the fundamental band for an entire short bass
        // note. Try an independent harmonic check only beside a detected kick that
        // still has no bass note. A kick's sweeping partials alone are not sufficient.
        if (tracks[1].isNotEmpty()) {
            val bassNotes=tracks[0]
            val recoveries = mutableListOf<Strike>()
            val ringing = HashSet<Strike>()
            for ((index,kick) in tracks[1].withIndex()) {
                check()
                val existing=bassNotes.binarySearch { it.time.compareTo(kick.time) }
                val next=if(existing<0) -existing-1 else existing
                val earlier=bassNotes.getOrNull(next-1)
                // A contaminated low estimate can start a few milliseconds before
                // the kick's refined transient clock. Consider it only if brief.
                val earlyLow=earlier?.takeIf{kick.time-it.time in 0.0.. .026 &&
                    it.note<=30 && it.duration<=.36 && it !in ringing}
                if ((earlier!=null && earlier.time+earlier.duration>kick.time-.014 &&
                        earlier !in ringing && earlyLow==null) ||
                    (recoveries.lastOrNull()?.let { it.time+it.duration+.016 } ?: 0.0) > kick.time) continue
                val candidate=bassNotes.getOrNull(next)
                val ringingCandidate=candidate?.takeIf { it.time-kick.time in .018.. .10 &&
                    it.note<=33 && it.duration<=.28 }
                if (ringingCandidate==null && (candidate?.time ?: Double.POSITIVE_INFINITY)<kick.time+.115) continue
                val nextHit=tracks[1].getOrNull(index+1)?.time ?: Double.POSITIVE_INFINITY
                val nextBass=bassNotes.getOrNull(next+if(ringingCandidate!=null) 1 else 0)?.time ?: Double.POSITIVE_INFINITY
                val limit=min(audio.frames.toDouble()/rate,min(nextHit,nextBass))
                val found=sounds.recover(kick.time,limit,earlyLow?.note)
                    ?: sounds.recoverFromStablePartials(kick.time,limit,earlyLow?.note)
                    ?: continue
                // A delayed, lower ringing estimate cannot take precedence over
                // the separately corroborated upper-partial note from the attack.
                if(ringingCandidate!=null) {
                    if(found.first-ringingCandidate.note !in 3..15) continue
                    ringing+=ringingCandidate
                }
                if(earlyLow!=null) ringing+=earlyLow
                val band=((kick.time+.060)/dt).roundToInt().coerceIn(0,n-1)
                val velocity=sqrt(bands[0][band]/max(1e-8,peaks[0])).toFloat().coerceIn(.22f,1f)
                recoveries+=Strike(kick.time,velocity,found.first,found.second)
            }
            if(recoveries.isNotEmpty()) {
                bassNotes.removeAll(ringing)
                bassNotes.addAll(recoveries)
                bassNotes.sortBy{it.time}
            }
        }
        // Search gaps after a kick for a sustained, newly plucked bass.
        // Short notes remain under the existing attack detector.
        if(!bassReference) {
            val notes=tracks[0]
            val added=mutableListOf<Strike>()
            for((index,kick) in tracks[1].withIndex()) {
                if(index%32==0) check()
                val next=notes.binarySearch { it.time.compareTo(kick.time-.025) }.let { if(it<0) -it-1 else it }
                if(notes.getOrNull(next-1)?.let { it.time+it.duration>kick.time }==true) continue
                if(added.lastOrNull()?.let { it.time+it.duration>kick.time }==true) continue
                val limit=audio.frames.toDouble()/rate
                if(limit-kick.time<.32 || (notes.getOrNull(next)?.time ?: Double.MAX_VALUE)<kick.time+.18) continue
                val offset=sounds.secondAttack(kick.time,kick.time+.155) ?: kick.time
                val held=sounds.heldPluck(offset,limit) ?: continue
                val following=notes.getOrNull(next)
                if(following!=null && following.time<offset+held.second && following.note!=held.first) continue
                val end=min(offset+held.second,following?.time ?: limit)
                if(end-offset>=.14) added+=Strike(offset,kick.level,held.first,end-offset)
            }
            if(added.isNotEmpty()) {
                notes.addAll(added)
                notes.sortBy { it.time }
            }
        }
        // Restore a continuous pluck fragmented by autocorrelation dropouts.
        // Preserve a new strike if its attack rises again or silence separates it.
        if(!bassReference && tracks[0].size>1) {
            val joined=mutableListOf<Strike>()
            for(note in tracks[0]) {
                val prior=joined.lastOrNull()
                if(prior!=null && prior.note==note.note && note.time-prior.time-prior.duration in -.01.. .15) {
                    val from=((prior.time+prior.duration-.03)/dt).toInt().coerceIn(0,n-1)
                    val to=((note.time+.03)/dt).toInt().coerceIn(from,n-1)
                    val level=(from..to).maxOf{bands[0][it]}
                    val steady=(from..to).all{bands[0][it]>level*.22 &&
                        transient[2][it]<level*.09 && transient[1][it]<level*.25}
                    if(steady && prior.contour==null) {
                        joined[joined.lastIndex]=prior.withColor(null,note.time+note.duration-prior.time)
                        continue
                    }
                }
                joined+=note
            }
            tracks[0].clear()
            tracks[0].addAll(joined)
        }
        val roots=music.chords.mapNotNull { chord ->
            val root=pitchNames.indices.filter{chord.name.startsWith(pitchNames[it])}.maxByOrNull{pitchNames[it].length}
            root?.let{ Strike(chord.start,1f,if(it>=8) 24+it else 36+it) }
        }
        val notes=FollowCursor();val chords=FollowCursor()
        val kicks=tracks[1].map { hit ->
            val bass=notes.at(tracks[0],hit.time+.075)?.takeIf{it.time+it.duration>=hit.time}
            Strike(hit.time,hit.level,bass?.note ?: chords.at(roots,hit.time)?.note ?: 0,.17)
        }
        val pulse=(if(music.rhythmClockAnalyzed) music.rhythmPulse?.beats else music.pulse?.beats)
            .orEmpty().toDoubleArray()
        // A mid-dominant hit can pass the broad hat gate even when the very
        // high band is only already-ringing cymbal spill. Veto only when both
        // the spectral balance and the lack of a fresh upper edge agree.
        if(rate>=24000 && tracks[3].isNotEmpty()) {
            val highA=1-exp(-2*PI*6000/rate)
            val middleA=1-exp(-2*PI*1900/rate)
            val hats=tracks[3].iterator()
            var index=0
            while(hats.hasNext()) {
                if(index++ % 32 == 0) check()
                val time=hats.next().time
                val before=((time-.033)*rate).roundToInt()
                val beforeEnd=((time-.006)*rate).roundToInt()
                val after=((time-.003)*rate).roundToInt()
                val afterEnd=((time+.024)*rate).roundToInt()
                if(before<0 || afterEnd>audio.frames) continue
                var hi=0.0;var mid=0.0
                var previousUpper=0.0;var onsetUpper=0.0;var onsetMiddle=0.0
                for(j in max(0,before-rate/100) until afterEnd) {
                    val v=if(right==null) left[j].toDouble() else (left[j]+right[j])*.5
                    hi+=highA*(v-hi);mid+=middleA*(v-mid)
                    val upper=v-hi
                    if(j in before until beforeEnd) previousUpper+=upper*upper
                    if(j>=after) {
                        onsetUpper+=upper*upper
                        val lower=hi-mid
                        onsetMiddle+=lower*lower
                    }
                }
                // Both measuring windows have the same duration (within one sample).
                if(onsetUpper<onsetMiddle*.71 && onsetUpper<previousUpper*6.3) hats.remove()
            }
        }
        // Keep bass tracking and all existing snare detections unchanged. A
        // recovered hit must not replace or double an already accepted snare.
        if(tailSnareCandidates.isNotEmpty()) {
            val snares=tracks[2]
            val additions=mutableListOf<Strike>()
            for(candidate in tailSnareCandidates) {
                val ix=snares.binarySearch{it.time.compareTo(candidate.time)}
                if(ix>=0) continue
                val next=-ix-1
                if(candidate.time-(snares.getOrNull(next-1)?.time ?: -1.0)<.085 ||
                   (snares.getOrNull(next)?.time ?: Double.POSITIVE_INFINITY)-candidate.time<.085 ||
                   candidate.time-(additions.lastOrNull()?.time ?: -1.0)<.085) continue
                additions+=candidate
            }
            snares.addAll(additions)
            snares.sortBy{it.time}
        }
        // Use local evidence around detected attacks, not the whole mix's treble or loudness.
        // Overlapping transients or flat background energy invalidate tail evidence.
        val drumTimes=(tracks[1]+tracks[2]+tracks[3]).map{it.time}.sorted().toDoubleArray()
        fun window(values:DoubleArray,start:Int,end:Int,squared:Boolean):Double {
            var total=0.0
            for(j in max(0,start) until min(n,end)) total+=if(squared) values[j]*values[j] else values[j]
            return total/(end-start).coerceAtLeast(1)
        }
        fun nextAfter(times:DoubleArray,after:Double):Double {
            val i=times.binarySearch(after)
            return times.getOrElse(if(i<0) -i-1 else i) { Double.POSITIVE_INFINITY }
        }
        val bassTimes=tracks[0].map{it.time}.toDoubleArray()
        val colored=Array<List<Strike>>(4){lane->
            tracks[lane].mapIndexed { i,hit ->
                if(i%32==0) check()
                val hold=if(lane==0) min(hit.duration,
                    min(audio.frames.toDouble()/rate,tracks[0].getOrNull(i+1)?.time ?: Double.MAX_VALUE)-hit.time
                ).coerceAtLeast(0.0) else hit.duration
                val start=(hit.time/dt).roundToInt()
                val body1=start+1
                val body2=min(n,start+if(lane==0) 8 else 5)
                if(body2<=body1) return@mapIndexed hit.withColor(null,hold)
                val lo=window(bands[0],body1,body2,true)
                val midBand=window(bands[1],body1,body2,true)
                val hi=window(bands[2],body1,body2,true)
                if(lo+midBand+hi<1e-8) return@mapIndexed hit.withColor(null,hold)
                val darknessRef=when(lane){0->.18;1->.11;2->.44;else->.65}
                val spectral=(if(lane==0 || lane==1) midBand+hi else hi)/(lo+midBand+hi)
                val tone=((spectral-darknessRef)*2.4).toFloat().coerceIn(-1f,1f)
                val side=window(stereoSide,body1,body2,false)
                val center=window(stereoMid,body1,body2,false)
                val width=sqrt(side/(side+center+1e-12)).toFloat().coerceIn(0f,1f)
                val endTime=hit.time+if(lane==0) hold else .045
                val earlyTail=(endTime/dt).roundToInt()+2
                val lateTail=earlyTail+5
                val tailEnd=lateTail+6
                val tailBand=bands[if(lane==0) 0 else lane-1]
                val incoming=min(nextAfter(drumTimes,hit.time+.013),
                    nextAfter(bassTimes,hit.time+.013))
                val after=if(tailEnd>=n || incoming<tailEnd*dt) null else {
                    val early=window(tailBand,earlyTail,lateTail,true)
                    val late=window(tailBand,lateTail,tailEnd,true)
                    val before=window(tailBand,start-6,start-2,true)
                    val body=window(tailBand,body1,body2,true)
                    if(early<1e-7 || late<before*1.65 || late>=early*.79 || early>=body*.50) null
                    else (sqrt((late-before).coerceAtLeast(0.0)/(body+1e-12))*.80).toFloat().coerceAtMost(.16f)
                }
                hit.withColor(StrikeColor(after,tone,width),hold)
            }
        }
        return FollowMap(colored,pulse,roots,kicks,
            if(music.rhythmClockAnalyzed) music.rhythmPulse?.downbeatIndex else music.pulse?.downbeatIndex,
            if(music.rhythmClockAnalyzed) music.rhythmPulse?.beatsPerBar else music.pulse?.beatsPerBar)
    }
}

// The 90ms Hann window starts after the broad kick attack. Resolving the
// higher partials instead of passing the low band through a new threshold
// distinguishes a simultaneous note from a kick's low ringing.
private class BassKickEvidence(private val input:AudioData) {
    private val rate=input.sampleRate
    private val decimation=max(1,rate/4400)
    private val fs=rate.toDouble()/decimation
    private val size=4096
    private val spectrum=DoubleArray(size)
    private val magnitude=DoubleArray(size/2)
    private val hzPerBin=fs/size
    private val fft=DoubleFFT_1D(size.toLong())
    private val upperStart=(155/hzPerBin).roundToInt()
    private val upperEnd=(820/hzPerBin).roundToInt()
    private val median=DoubleArray(upperEnd-upperStart+1)
    private val harmonics=DoubleArray(9)
    private data class Spectrum(val peak:Double,val floor:Double)
    private fun scan(center:Double, seconds:Double):Spectrum {
        val count=(seconds*fs).roundToInt().coerceIn(2,size)
        val start=((center-seconds*.5)*rate).roundToInt()
        spectrum.fill(0.0)
        val left=input.samples[0]; val right=input.samples.getOrNull(1)
        for (i in 0 until count) {
            var mix=0.0
            val from=start+i*decimation
            for(j in max(0,from) until min(input.frames,from+decimation)) {
                val mono=if(right==null) left[j].toDouble() else (left[j]+right[j])*.5
                mix+=mono
            }
            spectrum[i]=(.5-.5*cos(2*PI*i/count))*mix/decimation/count
        }
        fft.realForward(spectrum)
        var top=0.0
        for(i in 1 until magnitude.size) {
            val v=hypot(spectrum[2*i],spectrum[2*i+1])
            magnitude[i]=v
            if(v>top) top=v
        }
        magnitude.copyInto(median,0,upperStart,upperEnd+1)
        median.sort()
        return Spectrum(top,max(top*.002,median[median.size/2]*3.2))
    }

    private fun peaks(note:Int):DoubleArray {
        harmonics.fill(0.0)
        val hz=noteFrequency(note)
        for(partial in 2 until harmonics.size) {
            val due=hz*partial
            if(due<155 || due>820) continue
            val band=max(max(5.0,hz*.12),due*.026)
            val lo=max(1,ceil((due-band)/hzPerBin).toInt())
            val hi=min(magnitude.lastIndex-1,floor((due+band)/hzPerBin).toInt())
            for (i in lo..hi) if(magnitude[i]>=magnitude[i-1] && magnitude[i]>=magnitude[i+1]) {
                harmonics[partial]=max(harmonics[partial],magnitude[i])
            }
        }
        return harmonics
    }
    private fun score(note:Int,floor:Double):Double {
        val h=peaks(note)
        val threshold=max(floor,h.maxOrNull()!!*.09)
        val good=(2 until h.size).filter{h[it]>threshold}
        // Require several partial orders rather than one bright harmonic, or
        // the all-even partial set of an octave error.
        if(good.size<3 || good.none{it%2==1} || good.none{it%2==0}) return 0.0
        return h.sum()*sqrt(good.size/7.0)
    }
    private fun track(note:Int):Double=peaks(note).sum()
    fun recover(kick:Double,limit:Double,earlyLow:Int?):Pair<Int,Double>? {
        if(limit-kick<.112) return null
        val window=scan(kick+.065,.09)
        val ranked=(21..48).map{it to score(it,window.floor)}.sortedByDescending{it.second}
        val note=ranked[0].first
        val best=ranked[0].second
        if(best<max(.0006,window.peak*.095) || best<ranked[1].second*1.42) return null
        if(earlyLow!=null && (abs(earlyLow-note)>3 || best<window.peak*.22 ||
            earlyLow!=note && score(earlyLow,window.floor)>best*.45)) return null
        val after=track(note)
        // A snare or kick body can briefly look like an upper bass note. Check
        // that higher partials persist after impact before accepting that probe.
        // Lower bass uses the existing path: its shorter plucks often have too
        // few resolved upper partials in this window for this extra check.
        if(note>=38) {
            val initial=bassLines(note)
            val late=scan(kick+.101,.076)
            val sustained=bassLines(note)
            val carriers=(1..5).filter { order ->
                initial[order]>=window.peak*.027 &&
                    sustained[order]>=max(late.peak*.022,initial[order]*.35)
            }
            if(carriers.size<2 || carriers.none{it%2==0}) return null
        }
        scan(kick-.040,.070)
        val before=track(note)
        // A held chord or guitar harmonic already present in front of the kick
        // must not turn into a new bass note.
        if(before>after*.31) return null
        // Check that this is an actual short event and not a steady pad: look
        // for its note-specific partials to release. Shorter, overlapped follow
        // windows are normalized so the threshold compares amplitude.
        var release=kick+.13
        val maxRelease=min(limit,kick+.21)
        while(release<=maxRelease) {
            scan(release,.056)
            if(track(note)<after*.43) return note to (release-kick-.005)
            release+=.015
        }
        return null
    }
    fun secondAttack(first:Double,until:Double):Double? {
        val hop=max(1,rate/100)
        val from=(first*rate).roundToInt()
        val count=min(19,((until-first)*100).roundToInt()+2)
        if(count<7 || from+count*hop>input.frames) return null
        val signal=input.samples[0]
        val flux=DoubleArray(count) { block ->
            var total=0.0
            val offset=from+block*hop
            for(i in max(1,offset) until offset+hop) {
                val d=signal[i]-signal[i-1]
                total+=d*d
            }
            sqrt(total/hop)
        }
        for(i in 5 until count-1) {
            val floor=(flux[i-1]+flux[i-2])*.5
            if(floor>1e-6 && flux[i]>floor*1.55 && flux[i+1]>floor*1.55 &&
                max(flux[i],flux[i+1])>floor*2.1 && flux[i-1]<flux.take(3).max()*.45)
                return first+i*.01
        }
        return null
    }

    fun heldPluck(at:Double,limit:Double):Pair<Int,Double>? {
        if(limit-at<.30) return null
        val notes=24..45
        scan(at-.055,.10)
        val before=notes.map(::bassLines)
        val first=scan(at+.123,.116)
        val early=notes.map(::bassLines)
        val last=scan(at+.220,.116)
        val scores=notes.mapIndexed { i,note ->
            val late=bassLines(note)
            val lines=(1..5).filter { h ->
                early[i][h]>max(first.floor,max(first.peak*.031,before[i][h]*2)) &&
                    late[h]>max(last.floor,max(last.peak*.04,before[i][h]*1.6))
            }
            val supported=1 in lines && lines.size>=3 && lines.any{it%2==0} &&
                lines.any{it>=3} && (late[0]>last.peak*.10 ||
                    lines.count { late[it]>last.peak*.19 }>=3)
            note to if(supported) lines.sumOf { min(early[i][it],late[it]) } else 0.0
        }.sortedByDescending{it.second}
        val (note,level)=scores.first()
        if(level<max(.0006,first.peak*.2) || level<scores[1].second*1.5) return null
        var t=.27
        while(at+t<limit && t<1.2) {
            scan(at+t,.09)
            if(bassLines(note).drop(1).sum()<level*.25) break
            t+=.035
        }
        return note to min(t,limit-at)
    }

    private fun line(hz:Double, tolerance:Double=5.0):Double {
        val lo=max(1,ceil((hz-tolerance)/hzPerBin).toInt())
        val hi=min(magnitude.lastIndex-1,floor((hz+tolerance)/hzPerBin).toInt())
        return (lo..hi).maxOfOrNull { magnitude[it] } ?: 0.0
    }
    fun hasThinTonalBody(at:Double):Boolean {
        val w=scan(at+.058,.094)
        val low=(32..140 step 6).maxOf { line(it.toDouble()) }
        return low<w.peak*.16 && w.floor<w.peak*.06
    }
    fun hasStableLowLine(at:Double,hz:Double,duration:Double):Boolean {
        if(duration<.12) return false
        scan(at+.04,.08)
        val attack=line(hz)
        val later=scan(at+min(.135,duration-.025),.085)
        return line(hz)>max(attack*.38,later.peak*.32) &&
            (2..5).any { line(hz*it)>max(later.floor,later.peak*.09) }
    }
    fun supportsBass(center:Double,hz:Double,duration:Double):Boolean {
        val w=scan(center,min(duration,.125))
        if(hz < 51 && duration <= .36) {
            // A kick sweep crosses several pitches. A sustained sub has either
            // upper harmonics or a fundamental that survives the attack.
            val first=line(hz)
            if ((4..8).none { line(hz*it)>max(w.floor,w.peak*.075) }) {
                scan(center+duration*.42,.09)
                if (line(hz)<first*.57) return false
                scan(center,min(duration,.125))
            }
        }
        return line(hz)>max(w.floor*.35,w.peak*.06) ||
            (2..6).count{line(hz*it)>max(w.floor,w.peak*.08)}>=2
    }
    private fun bassLines(note:Int):DoubleArray {
        val f0=noteFrequency(note)
        return DoubleArray(6) { order ->
            val target=f0*(order+1)
            val tolerance=max(4.5,target*.024)
            val from=ceil((target-tolerance)/hzPerBin).toInt().coerceAtLeast(1)
            val to=floor((target+tolerance)/hzPerBin).toInt().coerceAtMost(magnitude.lastIndex-1)
            (from..to).filter { magnitude[it]>=magnitude[it+1] && magnitude[it]>magnitude[it-1] }
                .maxOfOrNull { magnitude[it] } ?: 0.0
        }
    }

    // Track the bass's harmonics through more than one window after the kick.
    // A single low peak or a steady guitar harmonic cannot supply this evidence.
    fun recoverFromStablePartials(kick:Double,limit:Double,earlyLow:Int?):Pair<Int,Double>? {
        if(limit-kick<.136) return null
        val range=24..48
        scan(kick-.042,.074)
        val background=range.map(::bassLines)
        val first=scan(kick+.066,.082)
        val body=range.map(::bassLines)
        val later=scan(kick+.108,.082)
        val stable=range.map(::bassLines)
        val evidence=range.mapIndexed { index,note ->
            val votes=(1..5).filter { order ->
                body[index][order]>=max(first.peak*.045,background[index][order]*1.9) &&
                    stable[index][order]>=max(later.peak*.045,background[index][order]*1.6) &&
                    stable[index][order]>=body[index][order]*.38
            }
            val energy=votes.sumOf { order ->
                min(body[index][order],stable[index][order]) / sqrt(order.toDouble()+1)
            }
            val supported=1 in votes && votes.any { it%2==0 } && votes.size>=3
            note to if(supported) energy else 0.0
        }.sortedByDescending{it.second}
        val (note,score)=evidence.first()
        if(score<max(.00065,max(first.peak,later.peak)*.062) ||
                score<evidence[1].second*1.26 || earlyLow!=null && abs(note-earlyLow)>6) return null
        val at=note-range.first
        val bodyEnergy=(1..5).sumOf{stable[at][it]}
        var quiet=0
        var t=kick+.142
        val last=min(limit+.025,kick+.36)
        while(t<=last) {
            scan(t,.052)
            val tail=bassLines(note)
            val amount=(1..5).sumOf { (tail[it]-background[at][it]).coerceAtLeast(0.0) }
            if(amount<bodyEnergy*.34) {
                quiet++
                if(quiet==2) return note to min(limit-kick,t-kick-.022)
            } else quiet=0
            t+=.015
        }
        return null
    }

    // A weak fundamental can lose to its much louder second harmonic.
    // Only change an already tracked octave when the lower spectral line
    // is individually resolved twice and odd partials corroborate it.
    fun lowerOctaveEvidence(center:Double,hz:Double,duration:Double):Boolean {
        if(hz !in 92.0..150.0 || duration<.13) return false
        val sub=hz*.5
        fun votes(at:Double):Set<Int> {
            val w=scan(at,.126)
            fun peak(target:Double,drift:Double):Double {
                val from=ceil((target-drift)/hzPerBin).toInt().coerceAtLeast(1)
                val to=floor((target+drift)/hzPerBin).toInt().coerceAtMost(magnitude.lastIndex-1)
                return (from..to).filter{magnitude[it]>magnitude[it-1] && magnitude[it]>=magnitude[it+1]}
                    .maxOfOrNull{magnitude[it]} ?: 0.0
            }
            fun side(target:Double):Double = max(peak(target-16,4.0),peak(target+16,4.0))
            val main=peak(hz,5.0)
            val low=peak(sub,4.2)
            val odd=listOf(3,5,7,9).filter { order ->
                val f=order*sub
                val line=peak(f,max(5.0,f*.024))
                line>max(w.peak*.029,max(side(f)*1.28,main*.060))
            }
            return if(low>max(w.peak*.050,max(side(sub)*2.25,main*.078))) odd.toSet() else emptySet()
        }
        val a=votes(center)
        val b=votes(center+.038)
        return (a intersect b).isNotEmpty() && (a union b).size>=2
    }

    fun looksLikeSweepingDrum(edge:Double,hz:Double):Boolean {
        fun peak(f:Double,tolerance:Double):Pair<Double,Double>? {
            val lo=ceil((f-tolerance)/hzPerBin).toInt().coerceAtLeast(1)
            val hi=floor((f+tolerance)/hzPerBin).toInt()
            val k=(lo..hi).filter{magnitude[it]>magnitude[it-1] && magnitude[it]>=magnitude[it+1]}
                .maxByOrNull { magnitude[it] } ?: return null
            return k*hzPerBin to magnitude[k]
        }
        scan(edge-.045,.082)
        val background=doubleArrayOf(peak(hz*2,7.0)?.second ?: 0.0,peak(hz*3,8.0)?.second ?: 0.0)
        val first=scan(edge+.060,.096)
        val early=peak(hz,12.0) ?: return false
        val laterScan=scan(edge+.183,.106)
        val late=peak(hz,12.0) ?: return false
        if(log2(early.first/late.first)<.135 || early.second<first.peak*.70 ||
            late.second>early.second*.65 || late.second<laterScan.peak*.42) return false
        // A harmonic bass pluck remains plausible even with a decaying kick
        // fundamental, so prefer retention whenever new harmonics support it.
        for(order in 2..3) {
            val upper=peak(hz*order,if(order==2) 7.0 else 8.0)?.second ?: continue
            if(upper>=late.second*.22 && upper>=background[order-2]*1.85) return false
        }
        return true
    }

}
