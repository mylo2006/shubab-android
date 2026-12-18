package com.shubab.app

import kotlin.math.*

/** Short multiband attack envelope, on the unwarped audio clock. */
internal object TrackRhythmFeatures {
    fun analyze(source: AudioData, legacyBpm: Int?, check: () -> Unit = {}): RhythmPulse? {
        val rate = source.sampleRate
        if (rate < 8000 || source.channels == 0) return null
        val hop = max(1, rate / 100)
        val count = (source.frames.toLong() + hop - 1).div(hop).toInt()
        val attack = MutableList(count) { 0.0 }
        val left = source.samples[0]
        val right = source.samples.getOrNull(1)
        val mono = right == null
        val lowA = 1.0 - exp(-2.0 * PI * 135 / rate)
        val midA = 1.0 - exp(-2.0 * PI * 1800 / rate)
        val alpha = 1.0 - exp(-hop / (rate * .6))
        val bandWeight = doubleArrayOf(.55, .30, .15)
        val bodyAttack = DoubleArray(count)
        val prior = DoubleArray(3)
        val slow = DoubleArray(3)
        val energy = DoubleArray(3)
        val lp = DoubleArray(2)
        val mp = DoubleArray(2)
        val absolute = DoubleArray(count)
        fun step(v: Double, i: Int) {
            lp[i] += lowA * (v - lp[i])
            mp[i] += midA * (v - mp[i])
            val a = lp[i]; val b = mp[i]-a; val c = v-mp[i]
            energy[0] += a*a; energy[1] += b*b; energy[2] += c*c
        }
        for (block in 0 until count) {
            if (block % 64 == 0) check()
            energy.fill(0.0)
            val begin = block * hop
            val end = min(source.frames, begin + hop)
            for (i in begin until end) {
                step(left[i].toDouble(), 0)
                if (!mono) step(right!![i].toDouble(), 1)
            }
            val samples = (end - begin).coerceAtLeast(1) * if (mono) 1 else 2
            var flux = 0.0
            for (band in 0..2) {
                val level = sqrt(energy[band] / samples)
                val white = (level - prior[band]).coerceAtLeast(0.0) / (slow[band] + .004)
                flux += bandWeight[band] * min(white, 8.0)
                if (band < 2) bodyAttack[block] += bandWeight[band] * min(white, 8.0)
                prior[band] = level
                slow[band] += alpha * (level - slow[band])
            }
            attack[block] = flux
            absolute[block] = sqrt(energy.sum() / samples)
        }
        // Very quiet fades can produce large ratios without credible rhythmic evidence.
        val reference = absolute.maxOrNull() ?: return null
        if (reference < .001) return null
        for (i in attack.indices) {
            val relative = absolute[i] / max(.001, .055 * reference)
            if (relative < 1.0) { attack[i] *= relative * relative; bodyAttack[i] *= relative * relative }
        }
        val fps = rate.toDouble()/hop
        val stable = RhythmPulseTracker.track(attack, fps, legacyBpm, check)
            ?: return SlowPhaseRecovery.recover(attack, bodyAttack, fps, legacyBpm, check)
        return RhythmPulseTracker.resolveHalfTime(stable, bodyAttack, fps)
    }
}
