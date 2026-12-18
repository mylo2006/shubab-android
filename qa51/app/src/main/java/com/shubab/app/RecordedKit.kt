package com.shubab.app

import java.io.InputStream
import kotlin.math.*

/** Immutable, decoded once on an IO worker. Never read files in the audio callback. */
internal class RecordedKit private constructor(private val open: (String) -> InputStream) {
    private fun load(name: String): FloatArray {
        val a = open("kit/$name.wav").use { WavAudio.read(it) }
        require(a.channels == 1 && a.sampleRate == 44100 && a.frames > 256)
        val raw = a.samples[0]
        var peak = 0f
        for (i in raw.indices) peak = max(peak, abs(raw[i]))
        require(peak > .001f)
        return FloatArray(a.frames) { i -> raw[i] / peak * min(1f, (a.frames-1-i)/220f) }
    }
    private data class Hit(val full: FloatArray, val body: FloatArray)
    private fun drum(name: String, bodyHz: Double): Hit {
        val full = load(name)
        val a = (1.0 - exp(-2 * PI * bodyHz / 44100)).toFloat()
        var first = 0f
        var second = 0f
        val body = FloatArray(full.size) { i ->
            first += a * (full[i] - first)
            second += a * (first - second)
            second
        }
        return Hit(full,body)
    }

    private fun layer(name: String) = arrayOf(drum("Kick-$name",190.0),
        drum("Snare-$name",750.0), drum("HatClosed-$name",5800.0))
    private val soft = layer("Soft")
    private val medium = layer("Med")
    private val hard = layer("Hard")
    private val ride = drum("Ride-Med",6200.0)
    private val notes = Array(16) { load("bass${24+3*it}") }

    // Unvoiced sample for analysis fixtures; the live path uses drumSample().
    fun hit(lane: Int, pattern: BeatPattern, level: Float): FloatArray =
        (if (lane == 2 && pattern.ride) ride
        else if (pattern.mellow || level < .9f) medium[lane]
        else hard[lane]).full

    private fun hit(lane: Int, character: DrumCharacter, velocity: Float): Hit {
        if (lane == 2 && character.ride) return ride
        val accent = velocity + character.layerBias
        return when {
            accent < .48f -> soft[lane]
            accent < .86f -> medium[lane]
            else -> hard[lane]
        }
    }

    fun drumSample(lane: Int, character: DrumCharacter, velocity: Float, position: Double): Float {
        if (position < 0) return 0f
        val hit = hit(lane,character,velocity)
        val index = position * character.speed[lane]
        if (index >= hit.full.lastIndex) return 0f
        val body = at(hit.body,index)
        val edge = at(hit.full,index) - body
        // Retain the skin/cymbal's own decay and the played transient. Don't layer an unrelated click.
        val high = character.edge[lane] * (.72f + .28f*velocity)
        return body*character.body[lane] + edge*high
    }
    private val keys = intArrayOf(28,30,31,34,36,38,40,42,44,45,49,52,56,59)
    private val pizz = Array(keys.size) { load("pizz${keys[it]}") }
    fun root(note: Int, acoustic: Boolean): Int = if (acoustic)
        keys.minBy { abs(it-note) } else 24+3*((note-24)/3.0).roundToInt().coerceIn(0,15)
    fun bass(root: Int, acoustic: Boolean) = if (acoustic) pizz[keys.indexOf(root)] else notes[(root-24)/3]

    fun playBass(sample: FloatArray, position: Double, seconds: Double, acoustic: Boolean, sustain: Float): Float {
        val dry = at(sample,position)
        // Favor the note's recorded low end rather than summing an arbitrary-phase oscillator.
        // Keep the attack unchanged, support the decaying string gradually, and preserve the end fade.
        val elapsed = ((seconds-.06)*1.45).coerceIn(0.0,1.2).toFloat()
        val support = if (acoustic) .44f else 1.10f
        return dry * (1f + sustain * support * elapsed)
    }

    companion object {
        @Volatile var active: RecordedKit? = null
            private set
        @Synchronized fun prepare(open: (String) -> InputStream) {
            if (active == null) active = RecordedKit(open)
        }
        fun at(pcm: FloatArray, position: Double): Float {
            val i = position.toInt()
            if (position < 0 || i >= pcm.lastIndex) return 0f
            return pcm[i] + (pcm[i+1]-pcm[i]) * (position-i).toFloat()
        }
    }
}

/** Drum voicing families share the same recordings and rhythm but not their playback or balance. */
internal class DrumCharacter private constructor(
    val ride: Boolean, val layerBias: Float, val speed: DoubleArray, val body: FloatArray, val edge: FloatArray
) {
    companion object {
        private val roomKit = DrumCharacter(false,-.13f,doubleArrayOf(.99,1.0,.99),
            floatArrayOf(1.18f,1.15f,.86f),floatArrayOf(.76f,.88f,.80f))
        private val rideKit = DrumCharacter(true,-.18f,doubleArrayOf(1.0,1.015,.98),
            floatArrayOf(1.10f,1.08f,.83f),floatArrayOf(.66f,.81f,.79f))
        private val deepKit = DrumCharacter(false,-.04f,doubleArrayOf(.91,.955,.97),
            floatArrayOf(1.36f,1.22f,.84f),floatArrayOf(.57f,.91f,.74f))
        private val liveKit = DrumCharacter(false,.03f,doubleArrayOf(.97,1.01,1.015),
            floatArrayOf(1.18f,1.14f,.91f),floatArrayOf(.84f,.99f,.88f))
        private val softKit = DrumCharacter(false,-.26f,doubleArrayOf(1.0,1.025,1.0),
            floatArrayOf(1.09f,1.11f,.85f),floatArrayOf(.68f,.79f,.72f))
        fun of(pattern: BeatPattern) = when (pattern) {
            BeatPattern.JAZZ, BeatPattern.SWING, BeatPattern.BEBOP, BeatPattern.COOL, BeatPattern.JAZZ_WALTZ -> rideKit
            BeatPattern.HOUSE, BeatPattern.BASS_HOUSE, BeatPattern.TRAP, BeatPattern.TECHNO,
            BeatPattern.JERSEY, BeatPattern.DRILL, BeatPattern.GARAGE, BeatPattern.HIPHOP, BeatPattern.BOOM_BAP,
            BeatPattern.FOUR, BeatPattern.TRIP_HOP -> deepKit
            BeatPattern.ROCK, BeatPattern.ALT, BeatPattern.INDIE_ROCK, BeatPattern.INDIE_POP,
            BeatPattern.BRITPOP, BeatPattern.FUNK, BeatPattern.BREAKBEAT, BeatPattern.DOUBLE -> liveKit
            else -> if (pattern.mellow) softKit else roomKit
        }
    }
}
