package com.shubab.app

import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class ReverbClarityTest {
    private val rate = 48_000
    private val starts = doubleArrayOf(.20,.45,.70,1.12,1.40,1.66)
    private val span = .16
    private val source = FloatArray(rate * 3) { i ->
        val t = i.toDouble()/rate
        val k = starts.indexOfLast { it <= t }
        if(k < 0 || t-starts[k] >= span) 0f else {
            val age=t-starts[k]
            val fade=min(1.0,age/.01)*min(1.0,(span-age)/.023)
            ((.65*sin(2*PI*(153+7*k)*age)+.25*sin(2*PI*715*age)+
                    .10*sin(2*PI*2455*age))*fade).toFloat()
        }
    }

    private fun render(signal:FloatArray, amount:Float, target:FxTarget):FloatArray {
        val audio=AudioData(arrayOf(signal),rate)
        val dsp=if(target==FxTarget.BACKING) LiveDsp(AudioData(arrayOf(FloatArray(0)),rate),audio) else LiveDsp(audio)
        val settings=Fx(bypass=true,backing=1f,post=PostSettings(target=target,reverbOn=amount>0,reverb=amount))
        val result=FloatArray(signal.size)
        val buffer=FloatArray(512)
        for(i in signal.indices step buffer.size){
            val n=min(buffer.size,signal.size-i)
            dsp.floatBlock(i,n,settings,buffer)
            buffer.copyInto(result,i,0,n)
        }
        return result
    }

    @Test fun reverbReturnDoesNotCoverSustainedSyllablesAtHigherDryLevel() {
        val low=FloatArray(source.size){source[it]*.048f}
        val high=FloatArray(source.size){source[it]*.43f}
        val hot=render(high,.75f,FxTarget.VOCAL)
        val soft=render(low,.75f,FxTarget.VOCAL)
        val lateBody=starts.flatMap { t -> ((t+.061)*rate).toInt() until ((t+.133)*rate).toInt() }
        fun relative(source:FloatArray, mixed:FloatArray) =
            lateBody.sumOf { (mixed[it]-source[it]).toDouble().pow(2) } /
                lateBody.sumOf { source[it].toDouble().pow(2) }
        val held=relative(high,hot)
        val quiet=relative(low,soft)
        assertTrue("The wet path should duck through the syllable body: $held vs $quiet",held<quiet*.70)
        assertTrue(hot.all { it.isFinite() && abs(it)<1f })
    }

    @Test fun reverbOffIsExactDryAndWetKeepsTheQuietTail() {
        val signal=FloatArray(source.size){source[it]*.43f}
        val mix=render(signal,1f,FxTarget.MIX)
        assertArrayEquals(signal,render(signal,0f,FxTarget.MIX),0f)
        val firstStart=(starts[0]*rate).toInt()
        for(i in firstStart until firstStart+(rate*.023).toInt()) assertEquals(signal[i],mix[i],0f)
        val end=((starts.last()+span)*rate).toInt()
        val tail=(end+rate/14 until end+rate/5).maxOf { abs(mix[it]) }
        assertTrue("Tail must remain when direct voice stops",tail>.001f)
        assertTrue((signal.size-rate/20 until signal.size).maxOf { abs(mix[it]) }<.0002f)
    }
}
