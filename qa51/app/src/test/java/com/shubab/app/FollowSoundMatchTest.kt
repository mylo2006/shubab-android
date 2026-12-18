package com.shubab.app

import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class FollowSoundMatchTest {
    private val rate=44100
    private val music=MusicResult(emptyList(),emptyList(),120,null)
    @Test fun low808ReportsA0AndNotTheOctaveOvertone() {
        val samples=FloatArray(rate*2){i ->
            val t=i.toDouble()/rate-.23
            if(t !in 0.0.. .54) 0f else
                (.31*min(1.0,t/.014)*(sin(2*PI*27.5*t)+.42*sin(2*PI*55*t))).toFloat()
        }
        val map=FollowAnalysis.read(AudioData(arrayOf(samples),rate),music)
        val note=map.tracks[0].single()
        assertEquals(21,note.note)
        assertEquals(.23,note.time,.042)
        assertEquals(.54,note.duration,.075)
    }

    @Test fun aStereoSourceEstimatesMoreSpaceAndKeepsVelocityEvidence() {
        val setup=doubleArrayOf(.2,.8,1.4,2.0)
        fun render(wet:Boolean):FollowMap {
            val direct=FloatArray(rate*3)
            val tail=FloatArray(rate*3)
            for((hitTime,onset) in setup.withIndex()) {
                val base=(onset*rate).roundToInt()
                val velocity=if(hitTime==1) .40 else .9
                for(i in 0 until (rate*.22).toInt()) {
                    val t=i.toDouble()/rate
                    val edge=min(1.0,t/.001)
                    direct[base+i]=(velocity*edge*exp(-t/.017)*sin(2*PI*(51*t+.40*(1-exp(-60*t))))).toFloat()
                    if(wet && t>.024) tail[base+i]=(.38*velocity*edge*exp(-t/.067)*sin(2*PI*63*t)).toFloat()
                }
            }
            return FollowAnalysis.read(AudioData(arrayOf(
                FloatArray(direct.size){direct[it]+1.42f*tail[it]},
                FloatArray(direct.size){direct[it]+.58f*tail[it]}),rate),music)
        }
        val dry=render(false)
        val wet=render(true)
        assertEquals(4,dry.tracks[1].size)
        assertEquals(4,wet.tracks[1].size)
        val p=requireNotNull(wet.profile(false))
        assertTrue(p.width>0.01f)
        assertTrue(p.room>requireNotNull(dry.profile(false)).room+.015f)
        assertTrue(p.dynamics>.12f)
    }

    @Test fun matchingIsIndependentFromManualRoomAndOffHasNoTail() {
        val profile=FollowSoundProfile(.14f,-.55f,.65f,.5f)
        fun render(manual:Float, source:FollowSoundProfile?, on:Boolean):FloatArray {
            val p=InstrumentFx(room=manual)
            val bus=InstrumentBus(rate,false)
            bus.setup(p,120,on,source=source)
            return FloatArray(rate/3) { i ->
                val input=if(i in 4410..5500) (.25*sin(i*1.2)).toFloat() else 0f
                bus.at(input,i,p,on)
            }
        }
        fun tail(x:FloatArray)=x.drop(6600).sumOf{it.toDouble()*it}
        val dry=render(0f,null,true)
        val matched=render(0f,profile,true)
        val mixed=render(.55f,profile,true)
        assertTrue(tail(dry)==0.0)
        assertTrue(tail(matched)>1e-7)
        assertTrue(tail(mixed)>tail(matched)*2)
        assertTrue(render(0f,profile,false).contentEquals(dry))
        assertTrue(matched.all{it.isFinite() && abs(it)<1f})
    }
}
