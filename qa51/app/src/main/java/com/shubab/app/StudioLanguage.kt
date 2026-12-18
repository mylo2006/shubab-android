package com.shubab.app

import androidx.compose.runtime.compositionLocalOf

internal enum class StudioLanguage(val title:String) { BOTH("한국어 · English"), KO("한국어"), EN("English") }
internal val LocalStudioLanguage = compositionLocalOf { StudioLanguage.BOTH }

internal fun StudioLanguage.primary(korean:String,english:String?):String =
    if (this == StudioLanguage.EN && !english.isNullOrBlank()) english else korean

internal fun StudioLanguage.secondary(english:String?):String? =
    english?.takeIf { this==StudioLanguage.BOTH && it.isNotBlank() }

internal val screenNames = mapOf(
    WorkTab.VOICE to "Vocal", WorkTab.EQ to "Equalizer", WorkTab.SOUND to "Audio Quality",
    WorkTab.BASS to "Bass", WorkTab.BEAT to "Beat & Drums", WorkTab.MIX to "Mixer",
    WorkTab.FX to "FX", WorkTab.SFX to "SFX", WorkTab.LIBRARY to "Sound Library",
    WorkTab.TIMELINE to "Timeline", WorkTab.ANALYSIS to "Song Analysis", WorkTab.MIDI to "MIDI",
    WorkTab.SPATIAL to "Spatial FX"
)
