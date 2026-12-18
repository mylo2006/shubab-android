package com.shubab.app

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*
import org.jtransforms.fft.FloatFFT_1D

/** Test runner only. No call or asset in the main application. */
internal object BeatThisTrial {
    private const val RATE=22050
    private const val FFT=1024
    private const val HOP=441
    private const val MEL=128
    private const val BORDER=6
    data class Result(val beats:DoubleArray,val frames:Int,val analysisMs:Double,val modelMs:Double)

    fun detect(audio:AudioData, model:ByteArray, chunkFrames:Int=1500, stage:(String)->Unit={}, check:()->Unit={}):Result {
        require(chunkFrames==750 || chunkFrames==1500)
        val step=chunkFrames-2*BORDER
        require(audio.sampleRate in 16000..96000 && audio.channels in 1..2)
        require(audio.frames.toLong()<=audio.sampleRate.toLong()*360)
        var audible=false
        for(i in 0 until audio.frames) {
            if(i%8192==0) check()
            for(c in 0 until audio.channels) {
                val x=audio.samples[c][i]
                require(x.isFinite())
                if(abs(x)>.001f) audible=true
            }
        }
        if(!audible || audio.frames<audio.sampleRate*2) return Result(doubleArrayOf(),0,0.0,0.0)
        val start=System.nanoTime()
        stage("resample_begin")
        val pcm=resample(audio,check)
        stage("resample_end")
        if(pcm.all { abs(it)<.001f }) return Result(doubleArrayOf(),0,0.0,0.0)
        stage("mel_begin")
        val spect=logMel(pcm,check)
        stage("mel_end")
        val frames=spect.size/MEL
        val featureMs=(System.nanoTime()-start)/1e6
        val logits=FloatArray(frames){-1000f}
        stage("ort_environment_begin")
        val env=OrtEnvironment.getEnvironment()
        stage("ort_environment_end")
        val inference=System.nanoTime()
        OrtSession.SessionOptions().use { opts ->
            opts.setIntraOpNumThreads(2);opts.setInterOpNumThreads(1)
            stage("session_begin")
            env.createSession(model,opts).use { session ->
                stage("session_end")
                require(session.inputNames==setOf("spect") && session.outputNames.contains("beat"))
                val input=ByteBuffer.allocateDirect(chunkFrames*MEL*4).order(ByteOrder.nativeOrder()).asFloatBuffer()
                val row=FloatArray(chunkFrames*MEL)
                val starts=(0 until frames step step).toMutableList()
                if(frames>step) starts[starts.lastIndex]=frames-step
                for(p in starts.asReversed()) {
                    check()
                    val from=max(0,p-BORDER)
                    val until=min(frames,p-BORDER+chunkFrames)
                    row.fill(0f)
                    spect.copyInto(row,(from-p+BORDER)*MEL,from*MEL,until*MEL)
                    input.clear(); input.put(row); input.flip()
                    OnnxTensor.createTensor(env,input,longArrayOf(1,chunkFrames.toLong(),MEL.toLong())).use { tensor ->
                        stage("chunk_begin offset=$p")
                        session.run(mapOf("spect" to tensor),setOf("beat")).use { output ->
                            stage("chunk_end offset=$p")
                            val logitsBatch=output.get("beat").get().value as Array<*>
                            val predictions=logitsBatch.single() as FloatArray
                            require(predictions.size==chunkFrames && predictions.all{it.isFinite()})
                            val n=min(step,frames-p)
                            predictions.copyInto(logits,p,BORDER,BORDER+n)
                        }
                    }
                }
            }
        }
        val inferenceMs=(System.nanoTime()-inference)/1e6
        val candidates=ArrayList<Int>()
        for(i in logits.indices) {
            val logit=logits[i]
            if(logit<=0 || (max(0,i-3)..min(logits.lastIndex,i+3)).any{logits[it]>logit}) continue
            if(candidates.isNotEmpty() && i==candidates.last()+1) {
                if(logit>logits[candidates.last()]) candidates[candidates.lastIndex]=i
            } else candidates.add(i)
        }
        val beats=candidates.map{it/50.0}.filter { time ->
            val center=(time*audio.sampleRate).roundToInt()
            val half=(audio.sampleRate*.055).roundToInt()
            val lo=max(0,center-half);val hi=min(audio.frames,center+half)
            var sum=0.0
            for(j in lo until hi) {
                val l=audio.samples[0][j].toDouble()
                val r=audio.samples.getOrNull(1)?.get(j)?.toDouble() ?: l
                sum+=max(l*l,r*r)
            }
            hi>lo && sum/(hi-lo)>=1e-6
        }.toDoubleArray()
        return Result(beats,frames,featureMs,inferenceMs)
    }

    private fun i0(x:Double):Double {
        var a=1.0;var sum=1.0
        for(k in 1..18) {a*=x*x/(4*k*k);sum+=a}
        return sum
    }

    internal fun resample(audio:AudioData,check:()->Unit):FloatArray {
        val src=audio.sampleRate
        val frameCount=audio.frames
        val left=audio.samples[0]
        val right=audio.samples.getOrNull(1)
        fun mid(i:Int):Float = if(i<0 || i>=frameCount) 0f
            else if(right==null) left[i] else (left[i]+right[i])*.5f
        if(src==RATE) return FloatArray(frameCount){ i->
            if(i%8192==0) check()
            mid(i)
        }
        fun gcd(x:Int,y:Int):Int = if(y==0) x else gcd(y,x%y)
        val d=gcd(src,RATE); val advance=src/d;val phases=RATE/d
        val cutoff=min(1.0,RATE.toDouble()/src)
        val radius=ceil(10/cutoff).toInt()
        val inv=1.0/i0(5.0)
        val kernel=Array(phases) { p->
            val f=p.toDouble()/phases
            FloatArray(radius*2+1) { j->
                val t=j-radius-f
                val scaled=t*cutoff
                val a=if(abs(scaled)<1e-10) 1.0 else sin(PI*scaled)/(PI*scaled)
                val w=abs(scaled)/10
                if(w>1) 0f else (a*cutoff*i0(5*sqrt(1-w*w))*inv).toFloat()
            }.also{row->val sum=row.sum(); for(j in row.indices) row[j]/=sum }
        }
        val n=(frameCount.toLong()*RATE+src-1).div(src).toInt()
        val output=FloatArray(n)
        val block=8192
        val mono=FloatArray((block.toLong()*advance+phases-1).div(phases).toInt()+2*radius+1)
        // Decode each source sample once per block, not once per FIR tap. Retain
        // the same taps, float summation order, block halo and boundary zeros.
        var from=0
        while(from<n) {
            check()
            val to=min(from+block,n)
            val base=(from.toLong()*advance/phases).toInt()-radius
            val last=((to-1L)*advance/phases).toInt()+radius
            for(i in 0..(last-base)) mono[i]=mid(base+i)
            var at=from.toLong()*advance
            for(i in from until to) {
                val leftIndex=(at/phases).toInt()-radius-base
                val taps=kernel[(at%phases).toInt()]
                var x=0f
                for(j in taps.indices) x+=taps[j]*mono[leftIndex+j]
                output[i]=x
                at+=advance
            }
            from=to
        }
        return output
    }

    internal fun logMel(pcm:FloatArray,check:()->Unit):FloatArray {
        require(pcm.size>FFT/2)
        fun mel(f:Double)=if(f<1000) f/(200.0/3) else 15+ln(f/1000)/(ln(6.4)/27)
        fun hz(m:Double)=if(m<15) m*(200.0/3) else 1000*exp((m-15)*ln(6.4)/27)
        val edges=DoubleArray(MEL+2){hz(mel(30.0)+(mel(11000.0)-mel(30.0))*it/(MEL+1))}
        val bank=Array(MEL) { m->
            val lo=ceil(edges[m]*FFT/RATE).toInt()
            val hi=floor(edges[m+2]*FFT/RATE).toInt()
            lo to FloatArray((hi-lo+1).coerceAtLeast(0)){k->
                val f=(k+lo)*RATE.toDouble()/FFT
                min((f-edges[m])/(edges[m+1]-edges[m]),(edges[m+2]-f)/(edges[m+2]-edges[m+1]))
                    .coerceAtLeast(0.0).toFloat()
            }
        }
        val hann=FloatArray(FFT){(.5-.5*cos(2*PI*it/FFT)).toFloat()}
        val fft=FloatFFT_1D(FFT.toLong())
        val buf=FloatArray(2*FFT)
        val mag=FloatArray(FFT/2+1)
        val count=1+pcm.size/HOP
        val out=FloatArray(count*MEL)
        for(t in 0 until count) {
            if(t%64==0) check()
            val base=t*HOP-FFT/2
            for(k in 0 until FFT) {
                val j=base+k
                val p=if(j<0) -j else if(j>=pcm.size) 2*pcm.lastIndex-j else j
                buf[k]=pcm[p]*hann[k]
            }
            fft.realForwardFull(buf)
            for(k in mag.indices) {
                val a=buf[2*k];val b=buf[2*k+1];mag[k]=sqrt(a*a+b*b)/32
            }
            for(m in 0 until MEL) {
                val (lo,taps)=bank[m]
                var sum=0f
                for(k in taps.indices) sum+=taps[k]*mag[lo+k]
                out[t*MEL+m]=ln1p(1000*sum)
            }
        }
        return out
    }
}
