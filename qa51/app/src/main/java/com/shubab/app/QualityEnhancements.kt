package com.shubab.app

// Array order is persisted as a bit mask. Append new presets, never reorder.
internal val presetsEq = listOf(
    "저음 강화" to mapOf(1 to 5f, 2 to 4f),
    "808 베이스 강화" to mapOf(0 to 7f, 1 to 6f, 3 to -3f),
    "킥 타격감" to mapOf(1 to 5f, 6 to 3f, 3 to -2f),
    "스네어 타격감" to mapOf(3 to 3f, 6 to 5f),
    "하이햇 선명도" to mapOf(8 to 5f, 9 to 3f),
    "비트 펀치" to mapOf(1 to 4f, 3 to -3f, 7 to 4f),
    "보컬 선명도" to mapOf(4 to -2f, 6 to 4f, 7 to 4f),
    "먹먹함 제거" to mapOf(3 to -5f, 4 to -4f),
    "고음 강화" to mapOf(7 to 2f, 8 to 4f, 9 to 5f),
)

internal val allQualityPresetsMask = (1 shl presetsEq.size) - 1

internal fun MasterSettings.activeQualityPresetMask(): Int =
    qualityPresetMask ?: presetsEq.indexOfFirst { (_, curve) ->
        qualityCurve.eq == eqFrequencies.indices.map { curve[it] ?: 0f }
    }.let { if (it < 0) 0 else 1 shl it }

internal fun MasterSettings.qualityPresetPercent(index: Int): Int = when (index) {
    0 -> bassQualityPercent
    5 -> beatQualityPercent
    else -> 100
}.coerceIn(0, 150)

internal fun MasterSettings.setQualityPresetPercent(index: Int, percent: Int): MasterSettings {
    val level = percent.coerceIn(0, 150)
    val next = when (index) {
        0 -> copy(bassQualityPercent=level)
        5 -> copy(beatQualityPercent=level)
        else -> return this
    }
    val bit = 1 shl index
    val mask = activeQualityPresetMask()
    return next.setQualityPresets(if (level == 0) mask and bit.inv() else mask or bit)
}

internal fun MasterSettings.setQualityPresets(mask: Int, percent: Int = qualityPercent): MasterSettings {
    val nonzeroMask = presetsEq.indices.fold(allQualityPresetsMask) { keep, index ->
        if (qualityPresetPercent(index) == 0) keep and (1 shl index).inv() else keep
    }
    val selected = mask and nonzeroMask
    val level = percent.coerceIn(0, 150)
    val eq = eqFrequencies.indices.map { band ->
        var combined = 0f
        presetsEq.forEachIndexed { index, (_, curve) ->
            if (selected and (1 shl index) != 0) {
                combined += (curve[band] ?: 0f) * qualityPresetPercent(index) / 100f
            }
        }
        (combined * level / 100f).coerceIn(-12f, 12f)
    }
    return copy(qualityCurve = qualityCurve.copy(eq=eq), qualityPresetMask=selected, qualityPercent=level)
}

internal fun MasterSettings.toggleQualityPreset(index: Int): MasterSettings {
    if (index !in presetsEq.indices) return this
    val bit = 1 shl index
    val mask = activeQualityPresetMask()
    return if (mask and bit == 0 && qualityPresetPercent(index) == 0) setQualityPresetPercent(index,100)
    else setQualityPresets(mask xor bit)
}

internal fun MasterSettings.needsQualityPeakProtection(): Boolean = qualityPresetMask?.let { mask ->
    mask != 0 && qualityPercent > 0 && (Integer.bitCount(mask) > 1 || presetsEq.indices.any { index ->
        mask and (1 shl index) != 0 && qualityPercent * qualityPresetPercent(index) > 10_000
    })
} ?: false
