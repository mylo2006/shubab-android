package com.shubab.app
import kotlin.math.*
import java.io.File
import org.junit.Test
import org.junit.Assert.*

class FollowTest {
    private val rate=44100
    private val music=MusicResult(emptyList(),listOf(ChordSpan("F♯m",0.0),ChordSpan("A",1.0)),120,null,
        PulseEstimate(listOf(.1,.65,1.11,1.61),1.0,4,0))
    private val src=AudioData(arrayOf(FloatArray(rate*2){ i->
        val t=i.toDouble()/rate
        when(t) {
            in .21.. .71 -> .22*sin(2*PI*55*t)
            in .93..1.49 -> .3*sin(2*PI*82.407*t)
            else -> 0.0
        }.toFloat()
    }),rate)
    private val bass=BassSettings(kind=BassKind.B808,strength=.55f,mode=FollowMode.SOURCE)
    private val drum=BeatSettings(strength=.5f,mode=FollowMode.SOURCE)
    @Test fun twoPitchesWithSilenceAndSourceOffset() {
        val map=FollowAnalysis.read(src,music)
        val events=map.tracks[0]
        println("notes "+events.map{listOf(it.time,it.note,it.duration)})
        assertEquals(listOf(33,40),events.map{it.note})
        assertEquals(.21,events[0].time,.04)
        assertEquals(.93,events[1].time,.04)
        assertEquals(listOf(42,33),map.roots.map{it.note})
        val settings=RhythmSettings(bass=bass,guide=map,startSeconds=1.2)
        val synth=RhythmSynth(rate)
        synth.configure(settings)
        val data=FloatArray(src.frames){synth.sample(it,settings)}
        assertTrue((0..rate/7).all{data[it]==0f})
        fun dominant(start:Double):Int=(40..110).maxBy{ f ->
            var a=0.0;var b=0.0
            for(i in (start*rate).toInt() until ((start+.26)*rate).toInt() step 4){
                val phase=2*PI*f*i/rate
                a+=sin(phase)*data[i];b+=cos(phase)*data[i]
            }
            hypot(a,b)
        }
        assertEquals(55.0,dominant(.35).toDouble(),2.0)
        assertEquals(82.4,dominant(1.1).toDouble(),2.0)
        assertTrue((0..rate/7).all{synth.sample(it,settings)==0f})
    }
    @Test fun recordedDrumsOffGrid() {
        RecordedKit.prepare { File("src/main/assets",it).inputStream() }
        val kit=RecordedKit.active!!
        val pcm=FloatArray(rate*3)
        val offsets=listOf(.17,.63,1.12,1.49,2.24)
        val which=listOf(0,1,2,0,0)
        for((i,t) in offsets.withIndex()){
            val hit=kit.hit(which[i],BeatPattern.STRAIGHT,1f)
            val start=(rate*t).roundToInt()
            for(j in 0 until min(hit.size,pcm.size-start)) pcm[start+j]+=hit[j]*.5f
        }
        val map=FollowAnalysis.read(AudioData(arrayOf(pcm),rate),music)
        println("drums "+map.tracks.map{track->track.map{it.time}})
        offsets.forEachIndexed { i,t ->assertTrue("lane ${which[i]} time $t",map.tracks[which[i]+1].any{abs(it.time-t)<.04})}
        val r=RhythmSettings(beat=drum,guide=map)
        val synth=RhythmSynth(rate)
        synth.configure(r)
        assertTrue((0 until rate/8).all{synth.sample(it,r)==0f})
        assertTrue((rate/6 until rate/4).any{abs(synth.sample(it,r))>.02f})
    }
    @Test fun silenceNeverFallsBackToAPattern() {
        val map=FollowAnalysis.read(AudioData(arrayOf(FloatArray(rate)),rate),music)
        val settings=RhythmSettings(bass=bass,beat=drum,guide=map)
        val synth=RhythmSynth(rate);synth.configure(settings)
        assertTrue((0 until rate).all{synth.sample(it,settings)==0f})
        assertEquals(settings.copy(guide=null),decodeRhythm(encodeRhythm(settings)))
    }
    @Test fun liveAndSavedPcmWithTempoChanges() {
        val map=FollowAnalysis.read(src,music)
        for(mode in listOf(FollowMode.GRID,FollowMode.CHORD,FollowMode.SOURCE)){
            val fx=Fx(bypass=true,wholeMixInput=true,rhythm=RhythmSettings(bass=bass.copy(mode=mode),guide=map))
            val dsp=LiveDsp(src)
            var count=0
            val live=FloatArray(512)
            MixRender(src,null,fx,ExportSpec()).blocks({}){data,n->
                for(offset in 0 until n step 512) {
                    val size=min(512,n-offset)
                    dsp.floatBlock(count,size,fx,live)
                    for(i in 0 until size) assertEquals(data[offset+i],live[i],.00001f)
                    count+=size
                }
            }
            assertEquals(src.frames,count)
        }
    }
    @Test fun isolatedKitsAreNotDoubleTriggered(){
        for((lane,file) in listOf(1 to "Kick-Hard",2 to "Snare-Hard",3 to "HatClosed-Hard",0 to "bass33",0 to "bass39")){
            val input=File("src/main/assets/kit/$file.wav").inputStream().use{WavAudio.read(it)}
            val map=FollowAnalysis.read(input,music)
            assertEquals(file,listOf(lane),map.tracks.indices.filter{map.tracks[it].isNotEmpty()})
        }
    }
    @Test fun kickLockAndPatternRestore(){
        val kick=listOf(Strike(.32,.9f,33,.2))
        val empty=FollowMap(Array(4){emptyList()},doubleArrayOf(),emptyList(),kick)
        val r=RhythmSettings(bass=bass.copy(mode=FollowMode.KICK,pattern=BassPattern.OFFBEAT),guide=empty)
        val synth=RhythmSynth(rate)
        synth.configure(r)
        assertTrue((0..rate/4).all{synth.sample(it,r)==0f})
        assertTrue((rate/3..rate/2).any{abs(synth.sample(it,r))>.01f})
        val manual=r.copy(bass=r.bass.copy(mode=FollowMode.FREE))
        synth.configure(manual)
        assertEquals(BassPattern.OFFBEAT,manual.bass.pattern)
        assertTrue((0..rate/3).any{abs(synth.sample(it,manual))>.01f})
    }
}
