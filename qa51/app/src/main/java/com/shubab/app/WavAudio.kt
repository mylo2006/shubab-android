package com.shubab.app

import java.io.DataInputStream
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*
import kotlin.math.sin
import kotlin.math.tanh

object WavAudio {
    fun read(input: InputStream, cache: File? = null, check: () -> Unit = {}): AudioData {
        val stream = DataInputStream(input.buffered())
        fun tag() = ByteArray(4).also(stream::readFully).toString(Charsets.US_ASCII)
        fun uint() = Integer.toUnsignedLong(Integer.reverseBytes(stream.readInt()))
        fun ushort() = java.lang.Short.toUnsignedInt(java.lang.Short.reverseBytes(stream.readShort()))
        fun skip(bytes: Long) {
            var left = bytes
            while (left > 0) {
                val skipped = stream.skip(left)
                if (skipped == 0L) { stream.readByte(); left-- } else left -= skipped
            }
        }
        require(tag() == "RIFF") { "PCM WAV 파일만 지원 / PCM WAV required" }
        var remaining = uint()
        require(remaining >= 4 && tag() == "WAVE") { "WAV 헤더 오류 / Invalid WAV header" }
        remaining -= 4
        var channels = 0
        var rate = 0
        var bits = 0
        var floating = false
        while (remaining >= 8) {
            val id = tag()
            val bytes = uint()
            val padded = bytes + (bytes and 1)
            remaining -= 8
            require(padded <= remaining) { "잘린 WAV 데이터 / Truncated WAV data" }
            when (id) {
                "fmt " -> {
                    require(bytes >= 16) { "WAV 형식 헤더 오류 / Invalid WAV format chunk" }
                    val format = ushort()
                    floating = format == 3
                    channels = ushort()
                    rate = uint().toInt()
                    uint()
                    val alignment = ushort()
                    bits = ushort()
                    require((format == 1 || floating && bits == 32) && channels in 1..2 && rate in 8000..192000 &&
                        (bits == 8 || bits == 16 || bits == 24 || bits == 32) && alignment == channels * bits / 8) {
                        "지원하지 않는 WAV PCM 구성 / Unsupported WAV PCM layout"
                    }
                    skip(padded - 16)
                }
                "data" -> {
                    val frameBytes = channels * bits / 8
                    require(frameBytes > 0 && bytes > 0 && bytes % frameBytes == 0L) {
                        "WAV 샘플 데이터 오류 / Invalid WAV sample data"
                    }
                    val frames = bytes / frameBytes
                    require(frames * channels * 4 <= (if (cache == null) 128L else 512L) * 1024 * 1024) {
                        "파일이 너무 큽니다 / Decoded audio exceeds the memory/storage limit"
                    }
                    val length = frames.toInt()
                    val result = Array(channels) { SampleBuffer.allocate(cache, length, check) }
                    val buffer = ByteArray(frameBytes * 4096)
                    for (begin in 0 until length step 4096) {
                        check()
                        val count = minOf(4096, length - begin)
                        stream.readFully(buffer, 0, count * frameBytes)
                        var offset = 0
                        for (i in begin until begin + count) for (channel in 0 until channels) {
                            val low = buffer[offset++].toInt() and 255
                            val middle = if (bits == 8) 0 else buffer[offset++].toInt()
                            result[channel][i] = when (bits) {
                                8 -> (low - 128) / 128f
                            16 -> ((middle shl 8) or low) / 32768f
                                24 -> ((buffer[offset++].toInt() shl 16) or ((middle and 255) shl 8) or low) / 8388608f
                                else -> {
                                    val third = buffer[offset++].toInt() and 255
                                    val most = buffer[offset++].toInt()
                                    val value = (most shl 24) or (third shl 16) or ((middle and 255) shl 8) or low
                                if (floating) Float.fromBits(value).let { if (it.isFinite()) it else 0f }
                                else value / 2147483648f
                                }
                            }
                        }
                    }
                    return AudioData(Array(channels) { result[it].samples }, rate)
                }
                else -> skip(padded)
            }
            remaining -= padded
        }
        error("WAV 데이터 영역 없음 / Missing WAV sample data")
    }

    fun writePcm16(audio: AudioData): ByteArray {
        val channels = audio.channels
        val dataSize = audio.frames * channels * 2
        val out = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        fun putAscii(s: String) = out.put(s.toByteArray(Charsets.US_ASCII))
        putAscii("RIFF"); out.putInt(36 + dataSize); putAscii("WAVE")
        putAscii("fmt "); out.putInt(16); out.putShort(1); out.putShort(channels.toShort())
        out.putInt(audio.sampleRate); out.putInt(audio.sampleRate * channels * 2)
        out.putShort((channels * 2).toShort()); out.putShort(16)
        putAscii("data"); out.putInt(dataSize)
        for (i in 0 until audio.frames) for (ch in 0 until channels) {
            val v = (audio.samples[ch][i].coerceIn(-1f, 1f) * 32767f).toInt()
            out.putShort(v.toShort())
        }
        return out.array()
    }
}

/**
 * Experimental vocal-oriented effect chain.
 * It preserves timing and the source's main pitch contour. It is not source separation
 * or a neural voice-conversion model.
 */
object VocalDsp {
    private fun fft(r: DoubleArray, im: DoubleArray, inverse: Boolean) {
        val n=r.size; var j=0
        for(i in 1 until n){ var bit=n shr 1; while(j and bit != 0){j=j xor bit; bit=bit shr 1}; j=j xor bit
            if(i<j){val x=r[i];r[i]=r[j];r[j]=x;val y=im[i];im[i]=im[j];im[j]=y} }
        var len=2
        while(len<=n){val angle=(if(inverse) 2 else -2)*PI/len;val c=cos(angle);val d=sin(angle)
            for(k in 0 until n step len){var u=1.0;var v=0.0
                for(t in 0 until len/2){val x=k+t;val y=x+len/2;val rr=r[y]*u-im[y]*v;val ii=r[y]*v+im[y]*u
                    r[y]=r[x]-rr;im[y]=im[x]-ii;r[x]+=rr;im[x]+=ii;val z=u*c-v*d;v=u*d+v*c;u=z}}
            len*=2 }
        if(inverse) for(i in 0 until n){r[i]/=n.toDouble();im[i]/=n.toDouble()}
    }
    fun process(input: AudioData, smear: Float, formant: Float, vocoder: Float, reverb: Float=0f, pitch: Float=0f, wet: Float=1f): AudioData {
        if(input.frames==0 || wet==0f || listOf(smear,formant,vocoder,reverb,pitch).all{it==0f}) return input
        val n=2048; val hop=n/4; val half=n/2; val window=DoubleArray(n){0.5-0.5*cos(2*PI*it/n)}
        val output=Array(input.channels){ch ->
            val src=input.samples[ch];val out=FloatArray(src.size);val norm=FloatArray(src.size)
            val r=DoubleArray(n);val im=DoubleArray(n);val mag=DoubleArray(half+1);val smooth=DoubleArray(half+1);val prev=DoubleArray(half+1);val env=DoubleArray(half+1);val phase=DoubleArray(half+1);val oldPhase=DoubleArray(half+1);val nr=DoubleArray(n);val ni=DoubleArray(n)
            val ratio=2.0.pow(pitch*12/12.0);val shift=2.0.pow(formant*0.5);val alpha=smear*0.90
            for(start in -n+hop until src.size step hop){
                for(i in 0 until n){r[i]=(src.getOrElse(start+i){0f})*window[i];im[i]=0.0};fft(r,im,false)
                for(k in 0..half) mag[k]=hypot(r[k],im[k])
                for(k in 0..half){var sum=0.0;var count=0;for(q in max(0,k-10)..min(half,k+10)){sum+=mag[q];count++};env[k]=sum/count
                    prev[k]=alpha*prev[k]+(1-alpha)*mag[k];smooth[k]=mag[k]*(1-smear*0.65)+prev[k]*smear*0.65}
                nr.fill(0.0);ni.fill(0.0)
                for(k in 0..half){val ph=atan2(im[k],r[k]);val expected=2*PI*k*hop/n;var delta=ph-oldPhase[k]-expected;delta-=2*PI*round(delta/(2*PI));oldPhase[k]=ph
                    phase[k]=if(start==-n+hop) ph else phase[k]+(expected+delta)*ratio
                    val target=(k*ratio).roundToInt();if(target>half)continue
                    val e=env[(k/shift).roundToInt().coerceIn(0,half)];val gain=((e+0.0001)/(env[k]+0.0001)).coerceIn(0.25,4.0)
                    val hz=k.toDouble()*input.sampleRate/n;val low=1.0/(1.0+(hz/(6500-4500*smear)).pow(4));val color=(1-vocoder)+vocoder*(0.4+0.6*exp(-hz/3500))*sqrt((env[k]+0.001)/(mag[k]+env[k]+0.001))
                    val amp=smooth[k]*gain*low*color;val p=if(pitch==0f)ph else phase[k];nr[target]+=amp*cos(p);ni[target]+=amp*sin(p)}
                ni[0]=0.0;ni[half]=0.0;for(k in 1 until half){nr[n-k]=nr[k];ni[n-k]=-ni[k]};fft(nr,ni,true)
                for(i in 0 until n){val j=start+i;if(j in src.indices){out[j]+=(nr[i]*window[i]).toFloat();norm[j]+=(window[i]*window[i]).toFloat()}}
            }
            for(i in out.indices)out[i]/=norm[i].coerceAtLeast(0.00001f)
            val base=out.copyOf();val delay=(input.sampleRate*0.035).toInt().coerceAtLeast(1)
            for(i in out.indices){var tail=0f;for(t in 1..8)tail+=base.getOrElse(i+t*delay){0f}*(t/36f);val x=base[i]*(1-reverb*0.4f)+tail*reverb*0.6f;out[i]=src[i]*(1-wet)+x*wet}
            out
        }
        var peak=1f;for(c in output)for(x in c)peak=max(peak,abs(x));if(peak>1f)for(c in output)for(i in c.indices)c[i]/=peak
        return AudioData(output,input.sampleRate)
    }
}

object AudioMixer {
    fun mix(vocal: AudioData, backing: AudioData, vocalGain: Float, backingGain: Float): AudioData {
        val rate = maxOf(vocal.sampleRate, backing.sampleRate)
        val channels = maxOf(vocal.channels, backing.channels)
        fun length(a: AudioData) = kotlin.math.ceil(a.frames.toDouble() * rate / a.sampleRate).toInt()
        val n = maxOf(length(vocal), length(backing))
        fun sample(a: AudioData, ch: Int, i: Int): Float {
            val t = i.toDouble() * a.sampleRate / rate
            val j = t.toInt()
            if (j >= a.frames) return 0f
            val src = a.samples[minOf(ch, a.channels - 1)]
            val f = (t - j).toFloat()
            return src[j] * (1-f) + src[minOf(j+1, a.frames-1)] * f
        }
        val out = Array(channels) { ch -> FloatArray(n) { i -> sample(vocal,ch,i)*vocalGain.coerceIn(0f,1f) + sample(backing,ch,i)*backingGain.coerceIn(0f,1f) } }
        var peak = 1f
        for (channel in out) for (x in channel) peak = maxOf(peak, kotlin.math.abs(x))
        if (peak > 1f) for (channel in out) for (i in channel.indices) channel[i] /= peak
        return AudioData(out, rate)
    }
}
