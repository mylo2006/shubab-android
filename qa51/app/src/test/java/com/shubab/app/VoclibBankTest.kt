package com.shubab.app

import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

class VoclibBankTest {
    private fun mod(i:Int) = (i*37%401-200)*.0005f
    private fun car(i:Int) = (i*11%223-111)*.008f
    @Test fun portMatchesPinnedNativeKernel() {
        val data=javaClass.getResourceAsStream("/voclib/native-24b-4f-30ms-f32le.bin")!!.use{it.readBytes()}
        val ref=ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        val bank=VoclibBank(48000,24,4)
        var maxError=0f; var sq=0.0; var power=0.0
        for(i in 0 until ref.capacity()){
            val expected=ref.get(i);val actual=bank.sample(mod(i),car(i))
            val e=abs(actual-expected)
            maxError=max(maxError,e);sq+=e.toDouble()*e;power+=expected.toDouble()*expected
        }
        assertTrue("max absolute error $maxError",maxError<1e-5f)
        assertTrue("relative RMS error ${sqrt(sq/power)}",sqrt(sq/power)<.001)
    }
    @Test fun resetPolarityAndSilence() {
        val bank=VoclibBank(44100,16)
        val truth=FloatArray(8000){bank.sample(mod(it),car(it))}
        assertTrue(truth.any{abs(it)>1e-4f})
        bank.reset()
        for(i in truth.indices)assertEquals(truth[i],bank.sample(-mod(i),car(i)),1e-8f)
        bank.reset()
        for(i in truth.indices)assertEquals(0f,bank.sample(0f,car(i)),0f)
    }
    @Test fun controlsIndependentlyChangeEnvelopeAndBandTilt() {
        fun wave(a:Float,r:Float,b:Float):FloatArray {
            val bank=VoclibBank(48000,16)
            bank.configure(a,r,b)
            return FloatArray(12000){bank.sample(if(it<6000)mod(it) else 0f,car(it))}
        }
        val base=wave(30f,30f,0f)
        val fast=wave(8f,30f,0f)
        assertTrue(base.indices.any{abs(base[it]-fast[it])>1e-5f})
        val release=wave(30f,140f,0f)
        assertTrue((6000 until base.size).any{abs(base[it]-release[it])>1e-5f})
        val bright=wave(30f,30f,.8f)
        assertTrue(base.indices.any{abs(base[it]-bright[it])>1e-5f})
    }
    @Test fun lowSampleRatesAndMultipleBanksStayFinite() {
        for(rate in intArrayOf(8000,16000,44100,48000)) {
            val banks=listOf(VoclibBank(rate,8),VoclibBank(rate,16),VoclibBank(rate,32))
            for(i in 0 until rate/4) for(b in banks) assertTrue(b.sample(mod(i),car(i)).isFinite())
        }
    }
    @Test fun boundedMakeupDoesNotLeakDryOrClip() {
        val makeup=VoclibMakeup(48000)
        repeat(10000){ assertEquals(0f,makeup.sample(mod(it),0f),0f) }
        repeat(10000){ assertTrue(abs(makeup.sample(mod(it),1f))<=.95f) }
    }
}
