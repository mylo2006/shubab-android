package com.shubab.app

import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class VocoderEnvelopeGuardTest {
    @Test fun guardNeverLeaksDryAndSuppressesUnvoicedTail() {
        val rate=48000
        val g=VocoderEnvelopeGuard(rate)
        repeat(1000){assertEquals(0f,g.sample(it,.5f,0f),0f)}
        g.reset()
        var peak=0f;var tail=0f
        for(i in 0 until rate){
            val wet=.12f*sin(2*PI*220*i/rate).toFloat()
            val dry=if(i<rate/2) .2f*sin(2*PI*220*i/rate).toFloat() else 0f
            val y=g.sample(i,dry,wet)
            assertTrue(y.isFinite() && abs(y)<=.95f)
            if(i<rate/2)peak=max(peak,abs(y))
            if(i>rate*.75)tail=max(tail,abs(y))
        }
        assertTrue(peak>.05f)
        assertTrue(tail<1e-5f)
    }
    @Test fun frameDiscontinuityRestartsWithoutOldSignal() {
        val g=VocoderEnvelopeGuard(44100)
        repeat(1000){g.sample(it,.3f,.2f)}
        assertEquals(VocoderEnvelopeGuard(44100).sample(2000,.12f,.2f),g.sample(2000,.12f,.2f),0f)
    }
    @Test fun sameModulatorEnvelopePreservesPolarityIsolation() {
        val a=VocoderEnvelopeGuard(16000);val b=VocoderEnvelopeGuard(16000)
        for(i in 0..16000){
            val x=.1f*sin(2*PI*147*i/16000).toFloat()
            val z=.12f*sin(2*PI*200*i/16000).toFloat()
            assertEquals(a.sample(i,x,z),b.sample(i,-x,z),0f)
        }
    }
}
