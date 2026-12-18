package com.shubab.app
import java.io.File
import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class StemRealInputProbe {
    @Test fun actualSongAndKnownMix() {
        org.junit.Assume.assumeTrue(System.getenv("SHUBAB_STEM_PROBE_DIR") != null)
        val root = File(requireNotNull(System.getenv("SHUBAB_STEM_PROBE_DIR")))
        val model = File(requireNotNull(System.getenv("SHUBAB_ONNX_TEST_MODEL")))
        val inputs = File(root,"inputs")
        val outputs = File(root,"outputs").apply { mkdirs() }
        val cache = File(root,"cache").apply { mkdirs() }
        val report = File(root,"results.tsv")
        report.writeText("input\tmode\tseconds\tchannels\tsample_rate\tframes\telapsed_s\tvocal_rms\tbacking_rms\tvocal_peak\tbacking_peak\trecombine_error\twav_error\tprogress_end\n")
        for (name in listOf("known-mix","real-song")) {
            val source = File(inputs,"$name.wav").inputStream().use { WavAudio.read(it,cache) {} }
            for (low in listOf(false,true)) {
                val mode=if(low) "low-memory" else "standard"
                var progress=0
                val start=System.nanoTime()
                val (v,b)=Separation.split(source,model,cache,{},low){progress=it}
                val elapsed=(System.nanoTime()-start)/1e9
                assertEquals(source.frames,v.frames);assertEquals(source.frames,b.frames)
                assertEquals(source.channels,v.channels);assertEquals(source.channels,b.channels)
                assertEquals(source.sampleRate,v.sampleRate);assertEquals(source.sampleRate,b.sampleRate)
                var vv=0.0;var bb=0.0;var vp=0.0;var bp=0.0;var err=0.0;var wavErr=0.0
                for(c in 0 until source.channels) for(i in 0 until source.frames){
                    val a=v.samples[c][i].toDouble();val z=b.samples[c][i].toDouble()
                    assertTrue(a.isFinite()&&z.isFinite());vv+=a*a;bb+=z*z
                    vp=max(vp,abs(a));bp=max(bp,abs(z))
                    err=max(err,abs(source.samples[c][i]-(a+z)))
                }
                val n=source.channels.toDouble()*source.frames
                assertTrue(err<0.000001);assertEquals(100,progress);assertTrue(vv>0);assertTrue(bb>0)
                for ((suffix,stem) in listOf("vocal" to v,"backing" to b)){
                    val wav=File(outputs,"$name-$mode-$suffix.wav")
                    wav.outputStream().use{writeStem(it,stem){}}
                    val restored=wav.inputStream().use{WavAudio.read(it,cache){}}
                    assertEquals(stem.frames,restored.frames);assertEquals(stem.channels,restored.channels);assertEquals(stem.sampleRate,restored.sampleRate)
                    for(c in 0 until stem.channels) for(i in 0 until stem.frames){
                        wavErr=max(wavErr,abs(stem.samples[c][i].toDouble()-restored.samples[c][i]))
                    }
                }
                assertEquals(0.0,wavErr,0.0)
                report.appendText(listOf(name,mode,source.frames.toDouble()/source.sampleRate,source.channels,source.sampleRate,source.frames,elapsed,sqrt(vv/n),sqrt(bb/n),vp,bp,err,wavErr,progress).joinToString("\t")+"\n")
            }
        }
    }
}
