package com.shubab.app

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.OutputStream
import kotlin.math.*
import org.jtransforms.fft.DoubleFFT_1D

data class MelodyNote(val midi: Int, val start: Double, val end: Double)
data class ChordSpan(val name: String, val start: Double)
data class MusicResult(val notes: List<MelodyNote>, val chords: List<ChordSpan>, val bpm: Int?, val key: String?, val pulse: PulseEstimate? = null,
    val rhythmPulse: RhythmPulse? = null, val rhythmClockAnalyzed: Boolean = false)

data class PulseEstimate(val beats: List<Double>, val confidence: Double, val beatsPerBar: Int?, val downbeatIndex: Int?)

val pitchNames = listOf("C", "C♯", "D", "E♭", "E", "F", "F♯", "G", "A♭", "A", "B♭", "B")
fun noteName(midi: Int) = pitchNames[midi % 12] + (midi / 12 - 1)

internal class PitchTracker(private val rate: Int) {
    private val stride = (rate / 8000).coerceAtLeast(1)
    private val effectiveRate = rate.toDouble() / stride
    private val minLag = (effectiveRate / 1050).toInt().coerceAtLeast(2)
    private val maxLag = (effectiveRate / 65).toInt()
    private val size = (effectiveRate * 0.022).toInt()
    private val signal = DoubleArray(size + maxLag)
    private val difference = DoubleArray(maxLag + 1)

    fun estimate(audio: AudioData, center: Int, anchor: Double? = null): Double? {
        var energy = 0.0
        val offset = center - signal.size * stride / 2
        for (i in signal.indices) {
            val index = offset + i * stride
            val sample = audio.samples[0].getOrElse(index) { 0f }
            signal[i] = sample.toDouble()
            energy += signal[i] * signal[i]
        }
        if (energy / signal.size < 0.000015) return null
        var sum = 0.0
        var best = minLag
        for (lag in 1..maxLag) {
            var distance = 0.0
            for (i in 0 until size) {
                val d = signal[i] - signal[i + lag]
                distance += d * d
            }
            sum += distance
            difference[lag] = if (sum > 0) distance * lag / sum else 1.0
            if (lag >= minLag && difference[lag] < difference[best]) best = lag
        }
        var lag = minLag
        while (lag < maxLag && difference[lag] >= 0.15) lag++
        while (lag < maxLag && difference[lag + 1] < difference[lag]) lag++
        if (lag == maxLag) lag = best
        if (difference[lag] > 0.29) return null
        if (anchor != null) {
            val previousLag = effectiveRate / anchor
            val from = max(minLag, floor(previousLag * .88).toInt())
            val to = min(maxLag - 1, ceil(previousLag * 1.14).toInt())
            val ambiguousOctave = abs(abs(log2(previousLag / lag)) - 1) < .13
            if (ambiguousOctave) for (candidate in from..to) {
                if (difference[candidate] <= difference[candidate - 1] &&
                    difference[candidate] <= difference[candidate + 1] &&
                    difference[candidate] <= .19 &&
                    difference[candidate] <= difference[lag] + (if (candidate < lag) .035 else -.025)) {
                    lag = candidate
                    break
                }
            }
        }
        val before = difference[lag - 1]
        val after = difference[min(lag + 1, maxLag)]
        val denominator = 2 * (2 * difference[lag] - after - before)
        val correction = if (abs(denominator) > 1e-9) ((after - before) / denominator).coerceIn(-0.5, 0.5) else 0.0
        return effectiveRate / (lag + correction)
    }
}

object MusicAnalysis {
    private val templates = linkedMapOf(
        "" to intArrayOf(0, 4, 7), "m" to intArrayOf(0, 3, 7), "dim" to intArrayOf(0, 3, 6),
        "aug" to intArrayOf(0, 4, 8), "sus4" to intArrayOf(0, 5, 7),
        "7" to intArrayOf(0, 4, 7, 10), "maj7" to intArrayOf(0, 4, 7, 11),
        "m7" to intArrayOf(0, 3, 7, 10), "m7♭5" to intArrayOf(0, 3, 6, 10),
        "add9" to intArrayOf(0, 4, 7, 2), "9" to intArrayOf(0, 4, 7, 10, 2),
        "maj9" to intArrayOf(0, 4, 7, 11, 2), "m9" to intArrayOf(0, 3, 7, 10, 2)
    )
    private val major = doubleArrayOf(6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88)
    private val minor = doubleArrayOf(6.33, 2.68, 3.52, 5.38, 2.60, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17)

    private fun midi(hz: Double) = (69 + 12 * log2(hz / 440)).roundToInt().coerceIn(0, 127)

    /** Both loading and explicit reanalysis must use the same source clock policy. */
    internal fun analyzeSource(vocal:AudioData, harmony:AudioData, hasRhythmSource:Boolean,
                               check:()->Unit={}):MusicResult {
        val legacy=analyze(vocal,harmony,check)
        return if(hasRhythmSource) legacy.copy(
            rhythmPulse=TrackRhythmFeatures.analyze(harmony,legacy.bpm,check),
            rhythmClockAnalyzed=true,
        ) else legacy
    }

    fun analyze(vocal: AudioData, harmony: AudioData, check: () -> Unit = {}): MusicResult {
        val tracker = PitchTracker(vocal.sampleRate)
        val step = vocal.sampleRate / 50
        val notes = mutableListOf<MelodyNote>()
        var current = -1
        var begin = 0
        var previous = -1
        var beforePrevious = -1
        for (i in 0 until vocal.frames + step * 2 step step) {
            if (i % (step * 50) == 0) check()
            val pitch = if (i < vocal.frames) tracker.estimate(vocal, i)?.let(::midi) ?: -1 else -1
            if (previous != current && (previous == pitch || previous == beforePrevious)) {
                val end = (i - step).coerceIn(0, vocal.frames)
                if (current >= 0 && end - begin >= step * 3) {
                    notes += MelodyNote(current, begin.toDouble() / vocal.sampleRate, end.toDouble() / vocal.sampleRate)
                }
                current = previous
                begin = end
            }
            beforePrevious = previous
            previous = pitch
        }
        val stride = max(1, harmony.sampleRate / 11025)
        val rate = harmony.sampleRate.toDouble() / stride
        val n = 4096
        val hop = (rate / 50).roundToInt()
        val fft = DoubleFFT_1D(n.toLong())
        val window = DoubleArray(n) { 0.5 - 0.5 * cos(2 * PI * it / n) }
        val frame = DoubleArray(n * 2)
        val spectrum = DoubleArray(n / 2)
        val old = DoubleArray(n / 2)
        val chroma = DoubleArray(12)
        val global = DoubleArray(12)
        val chordRoots = DoubleArray(12)
        val onsets = mutableListOf<Double>()
        val attacks = mutableListOf<Double>()
        var lastRms = 0.0
        val chords = mutableListOf<ChordSpan>()
        val segmentFrames = 50
        for ((index, center) in (0 until harmony.frames step (hop * stride)).withIndex()) {
            if (index % 50 == 0) check()
            for (j in 0 until n) {
                val position = center + (j - n / 2) * stride
                var x = 0.0
                for (channel in harmony.samples) x += channel.getOrElse(position) { 0f } / harmony.channels
                frame[j] = x * window[j]
            }
            fft.realForwardFull(frame)
            var flux = 0.0
            val top = min(n / 2 - 1, (4500 * n / rate).toInt())
            for (bin in 1..top) {
                spectrum[bin] = hypot(frame[2 * bin], frame[2 * bin + 1])
                val log = ln(1 + spectrum[bin])
                flux += max(0.0, log - old[bin])
                old[bin] = log
            }
            onsets += flux
            // The long FFT window anticipates transients. Locate beats with
            // short non-overlapping time-domain frames on the source timeline.
            var sumSquares=0.0
            var sampleCount=0
            val end=min(harmony.frames,center+hop*stride)
            for(pos in center until end step stride) for(channel in harmony.samples) {
                val value=channel[pos].toDouble()
                sumSquares+=value*value
                sampleCount++
            }
            val rms=sqrt(sumSquares/sampleCount.coerceAtLeast(1))
            attacks+=max(0.0,rms-lastRms)
            lastRms=rms
            val low = max(2, (45 * n / rate).toInt())
            val high = min(top - 1, (1800 * n / rate).toInt())
            for (bin in low..high) {
                val peak = spectrum[bin]
                if (peak < 0.015 || peak <= spectrum[bin - 1] || peak <= spectrum[bin + 1]) continue
                val delta = 0.5 * (spectrum[bin - 1] - spectrum[bin + 1]) /
                    (spectrum[bin - 1] - 2 * peak + spectrum[bin + 1])
                val pitch = midi((bin + delta) * rate / n) % 12
                val weight = peak.pow(0.85) / sqrt((bin * rate / n / 110).coerceAtLeast(1.0))
                chroma[pitch] += weight
                global[pitch] += weight
            }
            if (index % segmentFrames == segmentFrames - 1 || center + hop * stride >= harmony.frames) {
                val name = chord(chroma)
                val root = pitchNames.indices.filter { name.startsWith(pitchNames[it]) }
                    .maxByOrNull { pitchNames[it].length }
                if (root != null) chordRoots[root] += chroma.sum()
                if (chords.lastOrNull()?.name != name) {
                    chords += ChordSpan(name, (index / segmentFrames * segmentFrames) * hop / rate)
                }
                chroma.fill(0.0)
            }
        }
        val fps = rate / hop
        val bpm = tempo(onsets, fps)
        return MusicResult(notes, chords,bpm,key(global,chordRoots),bpm?.let { pulse(attacks,fps,it) })
    }

    private fun pulse(flux: List<Double>, fps: Double, bpm: Int): PulseEstimate? {
        val step = 60.0*fps/bpm
        val bins = step.roundToInt().coerceAtLeast(1)
        val phase = DoubleArray(bins)
        flux.forEachIndexed { i, value -> phase[((i % step)/step*bins).toInt().coerceIn(phase.indices)] += value }
        val peakPhase=phase.indices.maxBy { phase[it] }
        val first = if (peakPhase>=bins-1) 0.0 else peakPhase.toDouble()/bins*step
        val beats = mutableListOf<Double>()
        val strengths = mutableListOf<Double>()
        var center = first
        var locked = 0
        val mean = flux.average()
        while (center < flux.size) {
            val lo = (center-step*.18).roundToInt().coerceIn(flux.indices)
            val hi = (center+step*.18).roundToInt().coerceIn(lo,flux.lastIndex)
            val peak = (lo..hi).maxBy { flux[it] }
            val supported = flux[peak] > mean && (peak > lo || peak==0) && peak < hi
            val frame = if (supported) peak.toDouble() else center
            if (supported) locked++
            beats += frame/fps
            strengths += flux[peak]
            center += step + (frame-center)*.20
        }
        if (beats.size < 4 || locked == 0) return null
        // A meter is reported only when a recurring accent distinguishes it.
        val candidates = listOf(3,4).flatMap { meter ->
            (0 until meter).map { offset ->
                val accents = strengths.filterIndexed { i,_ -> i%meter==offset }
                val rest = strengths.filterIndexed { i,_ -> i%meter!=offset }
                Triple(if(accents.size>=4) accents.average()/rest.average().coerceAtLeast(1e-8) else 0.0,meter,offset)
            }
        }.sortedByDescending { it.first }
        val best = candidates.first().takeIf { it.first>1.30 && it.first>candidates[1].first*1.10 }
        return PulseEstimate(beats,locked.toDouble()/beats.size,best?.second,best?.third)
    }

    internal fun chord(chroma: DoubleArray): String {
        val total = chroma.sum()
        if (total <= 0.01) return "N.C."
        val peak = chroma.max()
        var best = -Double.MAX_VALUE
        var result = "N.C."
        for (root in 0..11) for ((name, intervals) in templates) {
            val tones = intervals.map { chroma[(root + it) % 12] / peak }
            if (tones.first() < 0.16 || tones.min() < 0.13) continue
            val score = tones.sum() / (total / peak) - 0.09 * intervals.size + 0.15 * tones.first()
            if (score > best) {
                best = score
                result = pitchNames[root] + name
            }
        }
        return result
    }

    private fun key(chroma: DoubleArray, chordRoots: DoubleArray): String? {
        if (chroma.count { it > chroma.max() * 0.12 } < 3) return null
        val mean = chroma.average()
        val scale = chroma.sum().coerceAtLeast(1e-9)
        val chordScale = chordRoots.sum().coerceAtLeast(1e-9)
        var best = -Double.MAX_VALUE
        var result: String? = null
        for (root in 0..11) for ((profile, label) in listOf(major to "major", minor to "minor")) {
            val average = profile.average()
            val score = profile.indices.sumOf { i -> (profile[i] - average) * (chroma[(root + i) % 12] - mean) } /
                (sqrt(profile.sumOf { (it - average).pow(2) }) * scale) +
                0.16 * chordRoots[root] / chordScale
            if (score > best) { best = score; result = "${pitchNames[root]} $label" }
        }
        return result
    }

    private fun tempo(onsets: List<Double>, framesPerSecond: Double): Int? {
        if (onsets.size < framesPerSecond * 3) return null
        val mean = onsets.drop(10).average()
        val signal = onsets.mapIndexed { i, x -> if (i < 10) 0.0 else max(0.0, x - mean) }
        val energy = signal.sumOf { it * it }
        if (energy < 1e-5) return null
        val minLag = (framesPerSecond * 60 / 180).roundToInt()
        val maxLag = (framesPerSecond * 60 / 62).roundToInt()
        fun correlation(lag: Int) = (lag until signal.size).sumOf { signal[it] * signal[it - lag] } / energy
        val lag = (minLag..maxLag).maxBy { correlation(it) + 0.25 * correlation(it * 2) }
        if (correlation(lag) < 0.09) return null
        return (60 * framesPerSecond / lag).roundToInt()
    }

    fun writeMidi(result: MusicResult, stream: OutputStream) =
        writeMidi(result,stream,MidiExportTiming.forSource(result))

    internal fun writeMidi(result:MusicResult, stream:OutputStream, timing:MidiExportTiming) {
        val ticksPerSecond=timing.ticksPerSecond(480)
        val track = ByteArrayOutputStream()
        fun variable(value: Int) {
            var shift = 0
            while (value ushr (shift + 7) != 0 && shift < 21) shift += 7
            while (shift > 0) { track.write((value ushr shift and 127) or 128); shift -= 7 }
            track.write(value and 127)
        }
        val micros = timing.microsPerBeat
        track.write(byteArrayOf(0, 0xff.toByte(), 0x51, 3, (micros ushr 16).toByte(), (micros ushr 8).toByte(), micros.toByte()))
        var last = 0
        var priorEnd = 0
        var downbeat = timing.downbeatTick(480)?.takeIf { it <= (result.notes.lastOrNull()?.end?.times(ticksPerSecond) ?: -1.0) }
        fun markerBefore(tick:Int) {
            val mark=downbeat ?: return
            if(mark>tick) return
            val name="Source downbeat".toByteArray(Charsets.US_ASCII)
            variable(mark-last); track.write(byteArrayOf(0xff.toByte(),0x06,name.size.toByte()));track.write(name)
            last=mark;downbeat=null
        }
        for (note in result.notes) {
            val start = (note.start * ticksPerSecond).roundToInt().coerceAtLeast(priorEnd)
            val end = (note.end * ticksPerSecond).roundToInt().coerceAtLeast(start + 1)
            markerBefore(start)
            variable(start - last)
            track.write(byteArrayOf(0x90.toByte(), note.midi.toByte(), 85))
            last=start
            markerBefore(end)
            variable(end - last)
            track.write(byteArrayOf(0x80.toByte(), note.midi.toByte(), 0))
            last=end;priorEnd=end
        }
        track.write(byteArrayOf(0, 0xff.toByte(), 0x2f, 0))
        val out = DataOutputStream(stream)
        out.writeBytes("MThd")
        out.writeInt(6)
        out.writeShort(0)
        out.writeShort(1)
        out.writeShort(480)
        out.writeBytes("MTrk")
        out.writeInt(track.size())
        track.writeTo(out)
        out.flush()
    }
}
