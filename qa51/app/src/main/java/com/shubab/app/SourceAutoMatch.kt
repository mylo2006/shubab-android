package com.shubab.app

import kotlin.math.abs
import kotlin.math.roundToInt

/** Source estimates and conservative starting settings; not a judgment about artistic loudness. */
internal data class SourceMatch(
    val bpm: Int?,
    val firstBeat: Double?,
    val key: String?,
    val meter: Int?,
    val bass: SourceBassMatch?,
    val drums: SourceDrumMatch?,
    val space: Float?,
)
internal data class SourceBassMatch(
    val notes: Int, val medianHoldSeconds: Double,
    val brightness: Float, val punch: Float, val sustain: Float, val boostDb: Float,
)
internal data class SourceDrumMatch(
    val kicks: Int, val snares: Int, val hats: Int,
    val clarity: Float, val punch: Float, val boostDb: Float,
)

internal object SourceAutoMatch {
    private fun Double.gauge() = (this * 100.0).roundToInt() / 100f
    private fun Double.tenth() = (this * 10.0).roundToInt() / 10f
    private fun median(input: List<Double>): Double? {
        if (input.isEmpty()) return null
        val values = input.sorted()
        return (values[(values.size - 1) / 2] + values[values.size / 2]) * .5
    }

    fun infer(music: MusicResult?, guide: FollowMap?): SourceMatch? {
        val rhythm = music?.rhythmPulse
        val pulse = if (music?.rhythmClockAnalyzed == true) rhythm?.let {
            PulseEstimate(it.beats, it.confidence, it.beatsPerBar, it.downbeatIndex)
        } else music?.pulse
        val declaredBpm = (if (music?.rhythmClockAnalyzed == true) rhythm?.bpm else music?.bpm)
            ?.takeIf { it in 40..240 }
        val hasPulse = pulse != null && declaredBpm != null &&
            pulse.confidence.isFinite() && pulse.confidence >= .42 && pulse.beats.size >= 4 &&
            pulse.beats.first().isFinite() && pulse.beats.first() >= 0.0 &&
            pulse.beats.zipWithNext().all { (a,b) -> a.isFinite() && b.isFinite() && b > a } &&
            median(pulse.beats.zipWithNext { a,b -> b-a })?.let {
                abs(it * declaredBpm / 60.0 - 1.0) <= .22
            } == true
        val bpm = declaredBpm.takeIf { hasPulse }
        val firstBeat = pulse?.beats?.firstOrNull()?.takeIf { hasPulse }
        val key = music?.key?.trim()?.takeIf { it.isNotEmpty() && (music.notes.size >= 4 || music.chords.size >= 2) }
        val meter = pulse?.beatsPerBar?.takeIf { hasPulse && it in 2..12 }

        val bassEvents = guide?.tracks?.getOrNull(0).orEmpty().filter {
            it.time.isFinite() && it.time >= 0.0 && it.note in 19..53 &&
                it.duration.isFinite() && it.duration >= .065
        }
        val kick = guide?.tracks?.getOrNull(1).orEmpty()
        val snare = guide?.tracks?.getOrNull(2).orEmpty()
        val hats = guide?.tracks?.getOrNull(3).orEmpty()
        val events = kick + snare + hats
        fun tone(hits: List<Strike>) = median(hits.mapNotNull { event ->
            event.color?.tone?.takeIf(Float::isFinite)?.toDouble()
        }) ?: 0.0
        fun dynamics(hits: List<Strike>): Double {
            val levels = hits.mapNotNull { it.level.takeIf(Float::isFinite)?.toDouble() }.sorted()
            if (levels.size < 3) return .5
            return (levels[levels.lastIndex*8/10] - levels[levels.lastIndex*2/10]).coerceIn(0.0,1.0)
        }
        val bass = if (bassEvents.size >= 3) {
            val hold = requireNotNull(median(bassEvents.map { it.duration }))
            val beatSeconds = 60.0 / (bpm ?: 110)
            val length = (hold / beatSeconds).coerceIn(0.0, 1.0)
            SourceBassMatch(bassEvents.size,hold,
                brightness=(.50+.11*tone(bassEvents)).coerceIn(.39,.61).gauge(),
                punch=(.48+.11*dynamics(bassEvents)).gauge(),
                sustain=(.75+.12*length).gauge(),
                // Reserve a little more mix margin for sustained low notes than short stabs.
                boostDb=(8.2-.6*length).tenth())
        } else null
        val drums = if (events.size >= 5 && kick.size + snare.size >= 2) {
            val shellRatio = (kick.size + snare.size).toDouble() / events.size
            SourceDrumMatch(kick.size,snare.size,hats.size,
                clarity=(.50+.12*tone(events)).coerceIn(.38,.62).gauge(),
                punch=(.49+.13*dynamics(events)).gauge(),
                // A crowded hat lane is not evidence to turn up the original mix substantially.
                boostDb=(6.7+.6*shellRatio).tenth())
        } else null
        // Tail observations have to recur; null means no usable observation, not a dry room.
        val tails = ((if(bass != null) bassEvents else emptyList()) +
            (if(drums != null) events else emptyList())).mapNotNull {
            it.color?.room?.takeIf { value -> value.isFinite() && value in 0f..1f }?.toDouble()
        }
        val space = median(tails)?.takeIf { tails.size >= 2 }?.let {
            // With a room already present, prefer less added reverb.
            (.17-.42*it).coerceIn(.08,.17).gauge()
        }
        if (bpm==null && key==null && bass==null && drums==null && space==null) return null
        return SourceMatch(bpm,firstBeat,key,meter,bass,drums,space)
    }

    fun supports(tab: WorkTab?): Boolean = when(tab) {
        null, WorkTab.BASS, WorkTab.BEAT, WorkTab.FX, WorkTab.SPATIAL -> true
        else -> false
    }

    fun canApply(tab: WorkTab?, match: SourceMatch?): Boolean {
        match ?: return false
        val grid = match.bpm != null && match.firstBeat != null
        return when (tab) {
            null -> match.bass != null || match.drums != null
            WorkTab.BASS -> match.bass != null || grid
            WorkTab.BEAT -> match.drums != null || grid
            WorkTab.FX, WorkTab.SPATIAL -> match.space != null
            else -> false
        }
    }

    /** Applies a recommended gauge only. Input switches, sound choices and routing stay intact. */
    fun apply(fx: Fx, tab: WorkTab?, match: SourceMatch, allowTempo: Boolean = true): Fx {
        if (!canApply(tab,match)) return fx
        val grid = match.bpm != null && match.firstBeat != null
        val timing = if (grid && allowTempo) fx.rhythm.copy(
            bpm=requireNotNull(match.bpm),startSeconds=requireNotNull(match.firstBeat)
        ) else fx.rhythm
        return when (tab) {
            null -> {
                var boosts = fx.originalBoost
                match.bass?.let { boosts = boosts.change(true,amount=it.boostDb) }
                match.drums?.let { boosts = boosts.change(false,amount=it.boostDb) }
                fx.copy(originalBoost=boosts)
            }
            WorkTab.BASS -> {
                val old = timing.bass
                val next = match.bass?.let {
                    old.copy(mode=FollowMode.SOURCE,brightness=it.brightness,punch=it.punch,sustain=it.sustain)
                } ?: if (grid) old.copy(mode=FollowMode.GRID) else old
                fx.copy(rhythm=timing.copy(bass=next))
            }
            WorkTab.BEAT -> {
                val old = timing.beat
                val next = match.drums?.let {
                    old.copy(mode=FollowMode.SOURCE,clarity=it.clarity,punch=it.punch)
                } ?: if (grid) old.copy(mode=FollowMode.GRID) else old
                fx.copy(rhythm=timing.copy(beat=next))
            }
            WorkTab.FX, WorkTab.SPATIAL -> fx.copy(post=fx.post.copy(reverb=requireNotNull(match.space)))
            else -> fx
        }
    }
}
