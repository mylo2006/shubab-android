package com.shubab.app

/** Tempo metadata for the exported MIDI, independent of the extra beat control. */
internal data class MidiExportTiming(val bpm:Int, val fromSource:Boolean, val representative:Boolean=false, val downbeatSeconds:Double?=null) {
    val microsPerBeat: Int get() = 60_000_000 / bpm
    fun ticksPerSecond(division:Int): Double = division * 1e6 / microsPerBeat

    fun downbeatTick(division:Int):Int? =
        downbeatSeconds?.takeIf{it.isFinite() && it>=0}?.let{(it*ticksPerSecond(division)).toInt().coerceIn(0,0x0ffffff0)}

    val description: String get() = when {
        representative -> "원곡 대표 ${bpm} BPM · 템포 변화는 MIDI에 기록되지 않음"
        fromSource -> "원곡 추정 ${bpm} BPM"
        else -> "원곡 BPM 미확인 · 저장 기준 ${bpm} BPM"
    }

    companion object {
        fun forSource(music:MusicResult?, fallbackBpm:Int=120):MidiExportTiming {
            val sourceBpm=SourceAutoMatch.infer(music,null)?.bpm
                ?: music?.takeUnless { it.rhythmClockAnalyzed }?.bpm?.takeIf { it in 40..240 }
            val pulse=music?.rhythmPulse
            val anchor=pulse?.downbeatIndex?.let { pulse.beats.getOrNull(it) }
            return if(sourceBpm!=null) MidiExportTiming(sourceBpm,true,pulse?.varying==true,anchor)
            else MidiExportTiming(fallbackBpm.coerceIn(40,240),false)
        }

        fun fixed(bpm:Int) = MidiExportTiming(bpm.coerceIn(40,240),false)
    }
}
