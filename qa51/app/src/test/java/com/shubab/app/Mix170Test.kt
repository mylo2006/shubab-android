package com.shubab.app
import kotlin.math.*
import java.io.*
import org.junit.Test
import org.junit.Assert.*

class Mix170Test {
    private val rate=48000
    private val punch=InstrumentFx(0,true,9,.45f,.43f,.5f,.21f,.1f)
    private val map=FollowMap(arrayOf(listOf(Strike(.25,.76f,33,.104)),listOf(Strike(.61,1f)),listOf(Strike(.09,.8f)),listOf(Strike(.328,.5f))),doubleArrayOf(),emptyList(),emptyList())
    private fun render(r:RhythmSettings):FloatArray {
        val synth=RhythmSynth(rate);synth.configure(r)
        return FloatArray(rate){synth.sample(it,r)}
    }
    private val bass=BassSettings(strength=.6f,mode=FollowMode.SOURCE)
    private val drums=BeatSettings(strength=.6f,mode=FollowMode.SOURCE)
    @Test fun independentTimingSampleAccurate() {
        for(d in listOf(-37,0,28)){
            val bus=InstrumentFx(offsetMs=d)
            for(b in listOf(true,false)){
                val r=if(b) RhythmSettings(bass=bass.copy(bus=bus),guide=map) else RhythmSettings(beat=drums.copy(bus=bus),guide=map)
                val baseline=render(if(b)r.copy(bass=bass) else r.copy(beat=drums))
                val shifted=render(r)
                assertEquals(d*48,shifted.indexOfFirst{abs(it)>.001f}-baseline.indexOfFirst{abs(it)>.001f})
            }
        }
    }
    @Test fun heldBassSurvivesShortNotes(){
        val held=render(RhythmSettings(bass=bass,guide=map))
        val short=render(RhythmSettings(bass=bass.copy(long808=false),guide=map))
        assertTrue(held.sliceArray(26000..29000).any{abs(it)>.1})
        assertTrue(short.sliceArray(26000..29000).all{it==0f})
    }
    @Test fun boostAndGainAreNotTheSameControl(){
        for(b in listOf(true,false)){
            fun sound(enabled:Boolean):FloatArray {
                val bus=InstrumentFx(boostOn=enabled,boostDb=9)
                return render(if(b)RhythmSettings(bass=bass.copy(bus=bus,strength=1f),guide=map)
                    else RhythmSettings(beat=drums.copy(bus=bus,strength=1f),guide=map))
            }
            val wet=sound(true); val dry=sound(false)
            assertTrue(wet.all{it.isFinite() && abs(it)<1})
            assertTrue(wet.sumOf{it.toDouble()*it}>dry.sumOf{it.toDouble()*it}*1.1)
        }
    }
    @Test fun isolatedDelayAndRoomAndSeek() {
        val bus=InstrumentBus(rate,false)
        val echo=InstrumentFx(echo=1f,echoBeats=.5f)
        bus.setup(echo,120,true)
        val y=FloatArray(13000){bus.at(if(it==0).35f else 0f,it,echo,true)}
        assertTrue(y.sliceArray(1..11999).all{it==0f})
        assertTrue(abs(y[12000])>.02)
        for(i in 31000..48000)assertEquals(0f,bus.at(0f,i,echo,true),0f)
        val verb=echo.copy(echo=0f,room=.7f)
        bus.setup(verb,120,true)
        assertTrue((0..11000).any{abs(bus.at(if(it==0).45f else 0f,it,verb,true))>.0001f && it>1000})
    }
    @Test fun midiChannelsAndTiming() {
        for(b in listOf(true,false)){
            val out=ByteArrayOutputStream()
            map.writePart(out,b,InstrumentFx(offsetMs=-13),120)
            val velocities=mutableListOf<Int>()
            val notes=MidiAudio.readPart(out.toByteArray().inputStream(),!b,velocities)
            assertEquals(if(b) listOf(97) else listOf(102,64,127),velocities)
            assertEquals(if(b)listOf(33) else listOf(38,42,36),notes.map{it.midi})
            assertEquals(if(b).237 else .077,notes.first().start,.0001)
            assertEquals(notes.size,guidePart(notes,b).sumOf{it.size})
        }
    }
    @Test fun negativeTimingTrimsMidiPrerollWithoutDelayingNoteEnds() {
        val early=FollowMap(arrayOf(
            listOf(Strike(.012,.8f,36,.022),Strike(.061,1f,43,.16),Strike(.47,.8f,45,.12)),
            listOf(Strike(.02,.9f),Strike(.09,1f)),emptyList(),emptyList()),
            doubleArrayOf(),emptyList(),emptyList())
        fun midi(b:Boolean):List<MelodyNote> {
            val out=ByteArrayOutputStream()
            early.writePart(out,b,InstrumentFx(offsetMs=-100),120)
            return MidiAudio.readPart(out.toByteArray().inputStream(),!b)
        }
        val bass=midi(true)
        assertEquals(listOf(43,45),bass.map{it.midi})
        assertEquals(0.0,bass[0].start,.00015)
        assertEquals(.121,bass[0].end,.00015)
        assertEquals(.370,bass[1].start,.00015)
        assertEquals(.490,bass[1].end,.00015)
        val drums=midi(false)
        assertEquals(listOf(36),drums.map{it.midi})
        assertEquals(0.0,drums[0].start,.00015)
        assertEquals(.045,drums[0].end,.00015)
    }
    @Test fun presetAndStereoRenderMatch() {
        val r=RhythmSettings(120,bass.copy(sustain=.81f,bus=punch),drums.copy(bus=punch.copy(offsetMs=-12)))
        assertEquals(r,decodeRhythm(encodeRhythm(r)))
        val src=AudioData(Array(2){c->FloatArray(rate){(.6*sin(it*.044+c)).toFloat()}},rate)
        val fx=Fx(bypass=true,wholeMixInput=true,rhythm=r.copy(guide=map))
        val live=LiveDsp(src);val temp=FloatArray(1024)
        var count=0
        MixRender(src,null,fx,ExportSpec()).blocks({}){data,n->
            for(i in 0 until n step 512) {
                val length=min(512,n-i)
                live.floatBlock(count,length,fx,temp)
                for(j in 0 until length*2){
                    assertEquals(temp[j],data[i*2+j],0f)
                    assertTrue(abs(temp[j])<1f)
                }
                count+=length
            }
        }
        assertEquals(rate,count)
    }
}
