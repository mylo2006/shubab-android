package com.shubab.app

import org.junit.Test
import org.junit.Assume.assumeTrue
import java.io.File
import kotlin.math.*
import kotlinx.coroutines.runBlocking

class AutoMasterTest {
    @Test fun commands(){
        for(s in listOf("최적화해줘","원곡 최적화 해줘","이 곡을 최적화해 줘","전체 최적화","자동 마스터링","마스터링 해줘"))
            check(masterRequest(s)==MasterRequest.FULL){s}
        check(masterRequest("음량만 맞춰줘")==MasterRequest.LEVEL)
        for(s in listOf("최적화하지 마","마스터링이 뭐야?","취소","원곡 듣기"))
            check(masterRequest(s)==MasterRequest.NONE)
    }
    @Test fun conditionalControlsAndSave(){
        val boomy=MixStats(-1.0,-5.0,-19.0,-25.0,-20.0,-25.0,19.0,8.5,true)
        val a=balanceMaster(boomy,MasterSettings())
        check(a.eq.eq[1]<0 && a.mud>0 && a.clarity>0 && a.width>.5 && a.compression>0 && a.transientDb<0)
        val b=balanceMaster(MixStats(-18.0,-10.0,-6.0,-9.0,-7.0,-2.0,10.0,4.0,true),MasterSettings())
        check(b.deEss>0 && b.deHarsh>0 && b.eq.eq[8]<0 && b.eq.eq[1]>0 && b.transientDb>0 && b.width<.5f)
        val c=balanceMaster(boomy.copy(stereo=false),MasterSettings())
        check(c.width==.5f && c.limiter && c.aiCeiling)
        check(Presets.decode(Presets.encode(Fx(master=a))).master==a)
        check(balanceMaster(boomy,a)==a)
    }
    @Test fun noSilence()=runBlocking {
        val a=AudioData(arrayOf(FloatArray(44100)),44100)
        check(runCatching{fullMaster(a,Fx(),StudioEffects(),measureAi(a))}.isFailure)
    }
    @Test fun renderFiles()=runBlocking {
        val path=System.getenv("SHUBAB_OPTIMIZE_DIR")
        assumeTrue(path!=null)
        val dir=File(requireNotNull(path))
        for(name in listOf("known-mix","real-song")){
            val src=File(dir,"$name.wav").inputStream().use{WavAudio.read(it)}
            val level=measureAi(src)
            val stats=mixStats(src)
            val edit=fullMaster(src,Fx(),StudioEffects(),level)
            val fx=edit.switches.applyTo(edit.fx).copy(wholeMixInput=true)
            val output=File(dir.parentFile,"$name-optimized.wav")
            output.outputStream().use{ encodeMix(it,src,null,fx,ExportSpec(ExportFormat.WAV32_FLOAT)){} }
            val back=output.inputStream().use{ WavAudio.read(it) }
            val test=measureAi(back)
            println("$name $stats\n${edit.note}\nWAV $level -> $test")
            check(back.frames==src.frames && back.channels==src.channels && back.sampleRate==src.sampleRate)
            check(test.peak<= -1.49 && test.lufs!=null)
            check(edit.switches.eq && edit.switches.quality && fx.master.aiCeiling)
            check(fx.master.copy(output=.5f,limiter=false,aiCeiling=false)!=MasterSettings())
            check(abs(src.samples[0][500]-back.samples[0][500])>1e-8f || (0 until back.frames step 100).any{abs(src.samples[0][it]-back.samples[0][it])>.0001f})
        }
    }
}
