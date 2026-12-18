package com.shubab.app

import java.io.File
import kotlin.math.*
import org.jtransforms.fft.DoubleFFT_1D

/**
 * Local, phase-aligned estimates of source instruments (not newly synthesized notes).
 * Bass uses a time-varying fundamental/harmonic mask from the note contour. Drums use
 * the spectral energy in excess of a robust temporal baseline, gated by detected hits.
 * The same real mask is applied to all channels, preserving their relative phase.
 * Bleed remains possible; a genuinely isolated, aligned stem is preferable.
 */
internal object OriginalRhythm {
    fun extract(source: AudioData, guide: FollowMap, cache: File?, bass: Boolean,
        check: () -> Unit = {}): AudioData {
        val rate = source.sampleRate
        val frames = source.frames
        val channels = source.channels
        check()
        // An unopened lane is represented by a cheap non-owning silent source.
        if (frames == 0 || !guide.available(FollowMode.SOURCE, bass))
            return AudioData(Array(channels) { object : Samples(frames) {
                override fun get(index: Int) = 0f
            } }, rate)

        // ~93 ms for bass, ~46 ms for drums at normal phone sample rates.
        val n = Integer.highestOneBit((rate * if (bass) .125 else .063).roundToInt()).coerceIn(512,8192)
        val hop = n / 4
        val half = n / 2
        val fft = DoubleFFT_1D(n.toLong())
        val window = DoubleArray(n) { .5 - .5 * cos(2 * PI * it / n) }
        val outputs = Array(channels) { SampleBuffer.allocate(cache, frames, check) }
        // Process at most a few windows in memory regardless of song duration.
        val lag = if (bass) 0 else 8
        val spectrum = Array(lag * 2 + 1) { Array(channels) { DoubleArray(n) } }
        val power = Array(lag * 2 + 1) { DoubleArray(half + 1) }
        val scratch = DoubleArray(n)
        val ringMask = n - 1
        val sum = Array(channels) { DoubleArray(n) }
        val gain = DoubleArray(half + 1)
        val temporal = DoubleArray(5)
        val cursors = Array(4) { FollowCursor() }
        val hzPerBin = rate.toDouble() / n
        val drumBands = if (bass) null else Array(3) { lane -> DoubleArray(half + 1) { k ->
            val hz = k * hzPerBin
            when(lane) {
                0 -> ((hz-18)/30).coerceIn(0.0,1.0) / (1+(hz/260).pow(3))
                1 -> ((hz-95)/180).coerceIn(0.0,1.0) / (1+(hz/7400).pow(3))
                else -> ((hz-2100)/3600).coerceIn(0.0,1.0)
            }
        } }
        val bassNoteTail = .02
        fun slot(i: Int) = Math.floorMod(i, spectrum.size)
        fun windowAt(i: Int) {
            val s = slot(i)
            val center = i.toLong() * hop
            val from = center - half
            power[s].fill(0.0)
            for (ch in 0 until channels) {
                val buf = spectrum[s][ch]
                buf.fill(0.0)
                for (k in max(0L,-from).coerceAtMost(n.toLong()).toInt() until
                    min(n.toLong(), frames - from).coerceAtLeast(0).toInt())
                    buf[k] = source.samples[ch][(from + k).toInt()] * window[k]
                fft.realForward(buf)
                power[s][0] += buf[0]*buf[0]
                power[s][half] += buf[1]*buf[1]
                for (k in 1 until half) power[s][k] += buf[2*k]*buf[2*k] + buf[2*k+1]*buf[2*k+1]
            }
        }
        fun bassMask(time: Double) {
            // The look-forward equals one subwindow, compensating the detector's
            // analysis window and avoiding a 40–50 ms swell on sharp bass attacks.
            val event = cursors[0].at(guide.tracks[0], time+.015) ?: return
            val offset = time - event.time
            val gate = min(((offset+.015)/.02).coerceIn(0.0,1.0),
                ((event.duration+bassNoteTail-offset)/.035).coerceIn(0.0,1.0))
            if (gate <= 0 || event.duration <= 0) return
            val start = (offset-.01).coerceIn(0.0, event.duration)
            val end = (offset+.01).coerceIn(0.0, event.duration)
            val hz = if(end-start > .001) (event.cycles(end) - event.cycles(start)) / (end-start)
                else noteFrequency(event.note)
            if (!hz.isFinite() || hz !in 23.0..260.0) return
            for (k in 1 until min(half,(600/hzPerBin).toInt()+1)) {
                val f = k * hzPerBin
                val partial = (f/hz).roundToInt()
                if (partial !in 1..7) continue
                val spread = hzPerBin*(if(partial==1) 1.04 else 1.12) + hz*.014*partial
                val distance = abs(f-hz*partial)/spread
                val harmonicWeight = if(partial==1) 1.0 else max(.22,.86-.095*partial)
                gain[k] = exp(-1.35*distance*distance)*gate*harmonicWeight
            }
        }
        fun drumMask(i: Int,time: Double) {
            fun hitGain(lane: Int, end: Double): Double {
                val event = cursors[lane].at(guide.tracks[lane],time+.016) ?: return 0.0
                val offset = time-event.time
                // Smooth entry and decaying tail, no rhythm quantization.
                return ((offset+.016)/.022).coerceIn(0.0,1.0) *
                    ((end-offset)/(end*.82)).coerceIn(0.0,1.0)
            }
            val kick = hitGain(1,.167)
            val snare = hitGain(2,.148)
            val hat = hitGain(3,.116)
            if (kick+snare+hat == 0.0) return
            val now = power[slot(i)]
            // A frequency-envelope preference is not the isolation: without excess
            // onset energy relative to the temporal median, the bin contributes zero.
            for (k in 1 until half) {
                val p = now[k]
                if (p < 1e-13) continue
                val hz = k*hzPerBin
                val bands = requireNotNull(drumBands)
                val eventWeight = max(kick*bands[0][k],max(snare*bands[1][k],hat*bands[2][k]))
                if (eventWeight < .002) continue
                temporal[0] = power[slot(i-8)][k]
                temporal[1] = power[slot(i-4)][k]
                temporal[2] = p
                temporal[3] = power[slot(i+4)][k]
                temporal[4] = power[slot(i+8)][k]
                temporal.sort()
                val broad = (now[k-1]+now[k+1])*.5
                val normalizedBaseline = temporal[2] / p
                val excess = (1.0-1.12*normalizedBaseline).coerceIn(0.0,1.0)
                // In the upper bands, stationary narrow spectral lines are less
                // likely to be drums than neighboring broadband energy.
                val width = if (hz<300) 1.0 else (.30+ .93*broad/p).coerceIn(.30,1.0)
                gain[k] = sqrt(excess)*eventWeight*width
            }
        }
        val first = -half/hop
        val last = ((frames.toLong()+half-1)/hop).toInt()
        for (i in first-lag until first+lag) windowAt(i)
        for (i in first..last) {
            if ((i-first) % 24 == 0) check()
            if (!bass) windowAt(i+lag)
            gain.fill(0.0)
            val center = i.toLong()*hop
            val time = center.toDouble()/rate
            if (bass) bassMask(time) else drumMask(i,time)
            val squareNorm = 1.5 // Sum of four periodic Hann^2 windows, quarter hop.
            val start = center-half
            val masked = gain.any { it > 0 }
            if (bass && masked) windowAt(i)
            for (ch in 0 until channels) {
                val pooled = sum[ch]
                if (masked) {
                    val buf = spectrum[slot(i)][ch]
                    // Omit DC and Nyquist; use JTransforms' packed positive frequencies.
                    scratch[0]=0.0; scratch[1]=0.0
                    for(k in 1 until half) {
                        scratch[k*2] = buf[k*2] * gain[k]
                        scratch[k*2+1] = buf[k*2+1] * gain[k]
                    }
                    fft.realInverse(scratch,true)
                    for(k in 0 until n) pooled[(start.toInt()+k) and ringMask] +=
                        scratch[k]*window[k]
                }
                for(k in 0 until hop) {
                    val frame = start+k
                    val at = frame.toInt() and ringMask
                    if(frame in 0L until frames.toLong()) outputs[ch][frame.toInt()] = (pooled[at]/squareNorm).toFloat()
                    pooled[at]=0.0
                }
            }
        }
        check()
        return AudioData(Array(channels) { outputs[it].samples }, rate)
    }
}
