package com.shubab.app

import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class ExportPeakAuditTest {
    private val rate=48000
    private val count=5600
    private fun wave(i:Int,n:Int=count):Float {
        val envelope=minOf(1.0,i/40.0,(n-1-i)/40.0)
        return (.58*sin(PI/2*i+PI/4)*envelope).toFloat()
    }
    private val dry=AudioData(arrayOf(FloatArray(count){wave(it)}),rate)
    private val standard=ExportSpec(ExportFormat.WAV32_FLOAT,rate)
    private val boosted=Fx(bypass=true,wholeMixInput=true,originalRhythm=OriginalRhythmInputs(drums=dry),
        originalBoost=OriginalBoostSettings(drumsOn=true,drumsDb=6f))

    @Test fun boostedOnlyExportCatchesBetweenSampleOvers() {
        val e=assertThrows(IllegalArgumentException::class.java){checkExport(dry,null,boosted,standard){}}
        assertTrue(e.message.orEmpty().contains("dBTP"))
        val off=boosted.copy(originalBoost=OriginalBoostSettings())
        val zero=boosted.copy(originalBoost=OriginalBoostSettings(drumsOn=true,drumsDb=0f))
        val compare=checkExport(dry,null,off,standard){}
        assertEquals(compare,checkExport(dry,null,zero,standard){},0f)
        assertEquals(compare,checkExport(dry,null,boosted.copy(originalRhythm=OriginalRhythmInputs()),standard){},0f)
        assertEquals(compare,checkExport(dry,null,boosted.copy(wholeMixInput=false),standard){},0f)
        assertEquals(compare,checkExport(dry,null,boosted,standard.copy(vocalOnly=true)){},0f)
        assertEquals(compare,checkExport(dry,null,boosted,standard.copy(originalStem=true)){},0f)
        assertEquals(compare,checkExport(dry,dry,boosted.copy(backing=1f),standard.copy(backingOnly=true)){},0f)
        val low=AudioData(arrayOf(FloatArray(count){wave(it)*.55f}),rate)
        assertTrue(checkExport(low,null,boosted.copy(originalRhythm=OriginalRhythmInputs(drums=low)),standard){}<.66f)
    }

    @Test fun targetChannelAndBlockBoundariesDoNotHidePeak() {
        val frames=300
        val x=FloatArray(frames*2) { i ->
            val j=i/2
            if(i%2==0) .1f else if(j in 124..180) (1.1*sin(PI/2*j+PI/4)).toFloat() else 0f
        }
        assertTrue(x.maxOf{abs(it)}<1f)
        val whole=ExportPeakAudit(2).also{it.accept(x,frames)}.finish()
        val split=ExportPeakAudit(2)
        for(start in 0 until frames step 13) {
            val stop=minOf(start+13,frames)
            split.accept(x.copyOfRange(start*2,stop*2),stop-start)
        }
        assertTrue(whole>1.05)
        assertEquals(whole,split.finish(),0.0)
        assertEquals(whole,split.finish(),0.0)
    }

    @Test fun activeBassUsesSameGuardAndLegacySamplePeakStillFails() {
        val bass=boosted.copy(originalRhythm=OriginalRhythmInputs(bass=dry),
            originalBoost=OriginalBoostSettings(bassOn=true,bassDb=6f))
        assertTrue(assertThrows(IllegalArgumentException::class.java){
            checkExport(dry,null,bass,standard){}
        }.message.orEmpty().contains("dBTP"))
        val bad=AudioData(arrayOf(floatArrayOf(1.1f)),rate)
        assertTrue(assertThrows(IllegalArgumentException::class.java){
            checkExport(bad,null,Fx(bypass=true),standard){}
        }.message.orEmpty().contains("dBFS"))
    }

    @Test fun matchesBruteForceForHotSignalsAndPaddedEdges() {
        val random=kotlin.random.Random(181)
        for(n in listOf(9,17,83,128)){
            val x=FloatArray(n){(.91*(2*random.nextDouble()-1)).toFloat()}
            val stored=ExportPeakAudit(1)
            for(start in x.indices step 11) {
                val end=minOf(start+11,x.size)
                stored.accept(x.copyOfRange(start,end),end-start)
            }
            var expected=x.maxOf{abs(it)}.toDouble()
            for(q in 1..3){
                val taps=(-8..8).map { at->
                    val t=at-q/4.0
                    (sin(PI*t)/(PI*t))*(.5+.5*cos(PI*t/9.0))
                }
                val norm=taps.sum()
                for(i in -8 until n+8){
                    val value=taps.indices.sumOf{j->(x.getOrElse(i+j-8){0f}*(taps[j]/norm))}
                    expected=maxOf(expected,abs(value))
                }
            }
            val actual=stored.finish()
            if(expected>=1.0) assertEquals(expected,actual,2e-14)
            else assertTrue(actual<1.0)
        }
    }

    @Test fun quietAndOneFrameInputsAreHandled() {
        val empty=ExportPeakAudit(1)
        assertEquals(0.0,empty.finish(),0.0)
        val one=ExportPeakAudit(1)
        one.accept(floatArrayOf(.2f),1)
        assertEquals(.2,one.finish(),1e-6)
        val end=FloatArray(40){i->if(i>=14) (1.1*sin(PI/2*i+PI/4)).toFloat() else 0f}
        val atTail=ExportPeakAudit(1).also{it.accept(end.copyOfRange(0,39),39);it.accept(end.copyOfRange(39,40),1)}
        assertTrue(atTail.finish()>1.0)
    }

    @Test fun explicitPeakRepairPreservesWaveformAndKeepsProjectsUnchanged() {
        val strict = assertThrows(ExportPeakExceeded::class.java) {
            prepareExport(dry,null,boosted,standard,false){}
        }
        assertTrue(strict.message.orEmpty().contains("dBTP"))
        val repaired = prepareExport(dry,null,boosted,standard,true){}
        assertTrue(repaired.gain in 0f..1f && repaired.gain < 1f)
        assertTrue(repaired.peak < 1f)

        fun samples(bytes: ByteArray): Pair<Int,FloatArray> {
            val wav=java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            assertEquals("data",bytes.copyOfRange(48,52).toString(Charsets.US_ASCII))
            val channels=wav.getShort(22).toInt()
            wav.position(56)
            return channels to FloatArray(wav.remaining()/4){wav.float}
        }
        val uncorrected=java.io.ByteArrayOutputStream()
        encodeMix(uncorrected,dry,null,boosted,standard){}
        val corrected=java.io.ByteArrayOutputStream()
        encodeMixWithGain(corrected,dry,null,boosted,standard,repaired.gain){}
        val (channels,source)=samples(uncorrected.toByteArray())
        val (savedChannels,output)=samples(corrected.toByteArray())
        assertEquals(channels,savedChannels)
        assertEquals(source.size,output.size)
        assertTrue(output.isNotEmpty())
        for(i in source.indices) assertEquals(source[i]*repaired.gain,output[i],1e-6f)
        val peak=ExportPeakAudit(channels).also { it.accept(output,output.size/channels) }.finish()
        assertTrue(peak < 1.0)
        assertTrue(peak <= 10.0.pow(-1.0/20.0)+1e-5)
        assertEquals(6f,boosted.originalBoost.drumsDb,0f)
        // A clean signal is never made quieter by the optional repair route.
        val quiet=prepareExport(dry,null,boosted.copy(originalBoost=OriginalBoostSettings()),standard,true){}
        assertEquals(1f,quiet.gain,0f)
    }
}
