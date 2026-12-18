package com.shubab.app

import kotlin.math.pow

/** The two source-stem gains are not EQ presets or switches for newly generated parts. */
data class OriginalBoostSettings(
    val bassOn: Boolean = false, val bassDb: Float = 8f,
    val drumsOn: Boolean = false, val drumsDb: Float = 7f,
) {
    fun enabled(bass: Boolean) = if (bass) bassOn else drumsOn
    fun db(bass: Boolean) = safeDb(if (bass) bassDb else drumsDb)
    fun change(bass: Boolean, enabled: Boolean = enabled(bass), amount: Float = db(bass)) =
        if (bass) copy(bassOn=enabled,bassDb=safeDb(amount)) else copy(drumsOn=enabled,drumsDb=safeDb(amount))
    internal fun extra(bass: Boolean): Float = if (enabled(bass)) 10f.pow(db(bass)/20f)-1f else 0f
    companion object {
        internal fun safeDb(value: Float) = value.takeIf(Float::isFinite)?.coerceIn(0f,12f) ?: 0f
    }
}

/** Phase-aligned audio at project time zero. Not serialized with effect presets. */
data class OriginalRhythmInputs(val bass: AudioData? = null, val drums: AudioData? = null)
