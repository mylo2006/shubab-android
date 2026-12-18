package com.shubab.app
import org.junit.Test
import java.io.File
import java.nio.*
import kotlinx.coroutines.runBlocking
import shubab.ai.CommandModel
import kotlin.math.*

class AiIntegrationTest {
    private val model=CommandModel(File("src/main/assets/model.bin").inputStream())
    private fun edit(t:String,level:AiLevel?=null)=proposeAi(model,t,Fx(),StudioEffects(),level,true)
    @Test fun compound(){
        val p=edit("베이스 2dB 올려 그리고 리버브 10% 올려")
        val f=p.switches.applyTo(p.fx)
        check(f.originalBoost.bassOn && f.originalBoost.bassDb==2f && f.post.reverbOn && f.post.reverb==.1f)
        check(edit("드럼 3dB 높여").fx.originalBoost.drumsDb==3f)
        check(edit("보컬 선명하게").fx.master.clarity>0)
        check(edit("치찰음 줄여").fx.master.deEss>0)
    }
    @Test fun blocked(){
        for(t in listOf("베이스 올리지마","리버브 200% 올려","보컬 분리해","베이스 2 BPM 올려","자동 마스터링","베이스 올려 그리고 삭제"))
            check(runCatching{edit(t)}.isFailure){t}
    }
    @Test fun tones()=runBlocking {
        for(rate in listOf(44100,48000)){
            val tone=FloatArray(rate){(.1*sin(2*PI*1000*it/rate)).toFloat()}
            val a=measureAi(AudioData(arrayOf(tone),rate))
            check(abs(a.lufs!!+23.05)<.2 && abs(a.peak+20)<.02)
            check(measureAi(AudioData(arrayOf(FloatArray(rate)),rate)).lufs==null)
        }
    }
    @Test fun realInput()=runBlocking {
        val root=File("../../sound")
        org.junit.Assume.assumeTrue(root.isDirectory)
        for((name,loud) in listOf("real" to -9.13,"mix" to -14.96)){
            val buf=ByteBuffer.wrap(File(root,"$name-original.wav.raw").readBytes()).order(ByteOrder.LITTLE_ENDIAN)
            val n=buf.capacity()/8
            val data=Array(2){ch->FloatArray(n){buf.getFloat(it*8+ch*4)}}
            val a=measureAi(AudioData(data,44100))
            check(abs(a.lufs!!-loud)<.1){a}
            val p=edit("자동 마스터링",a)
            val m=p.switches.applyTo(p.fx).master
            check(m.limiter)
            val bus=MasterBus(44100,2)
            bus.configure(m)
            val frame=FloatArray(2)
            for(i in 0 until n){
                for(ch in 0..1) frame[ch]=data[ch][i]
                bus.sample(frame,m)
                for(ch in 0..1) data[ch][i]=frame[ch]
            }
            val b=measureAi(AudioData(data,44100))
            println("$name $a -> $b")
            check(b.peak < -1.0 && abs(b.lufs!!+14)<2)
        }
    }
}
