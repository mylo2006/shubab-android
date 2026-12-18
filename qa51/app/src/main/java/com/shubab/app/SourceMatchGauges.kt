package com.shubab.app

import kotlin.math.roundToInt

internal fun effectiveMatchState(
    tab:WorkTab?, fx:Fx, switches:StudioEffects, reference:Boolean, bass:StemBoostState, drums:StemBoostState,
): Boolean? = when(tab) {
    null -> switches.enabled && !reference &&
        (fx.originalBoost.extra(true)>0f && bass.ready || fx.originalBoost.extra(false)>0f && drums.ready)
    WorkTab.BASS -> switches.enabled && !reference && switches.bass && fx.rhythm.bass.strength>0f
    WorkTab.BEAT -> switches.enabled && !reference && switches.beat && fx.rhythm.beat.strength>0f
    WorkTab.FX, WorkTab.SPATIAL -> switches.enabled && !reference && switches.post && fx.post.reverbOn &&
        fx.post.reverb>0f && fx.post.wet>0f
    else -> null
}

internal fun sourceMatchGauges(
    tab:WorkTab?, fx:Fx, switches:StudioEffects, match:SourceMatch?,
    bass:StemBoostState, drums:StemBoostState, reference:Boolean, externalGuide:Boolean, manualTempo:Boolean,
    lang:StudioLanguage=StudioLanguage.KO,canOriginalRhythm:Boolean=true,analyzing:Boolean=false,
): List<MatchGauge> {
    fun gauge(ko:String,en:String,value:Float) = MatchGauge(GuideLine(ko,en),"${(100*value).roundToInt()}%",value)
    fun info(ko:String,en:String,value:String) = MatchGauge(GuideLine(ko,en),value)
    fun mode(value:FollowMode) = lang.primary(value.title,when(value) {
        FollowMode.FREE -> "Free"
        FollowMode.SOURCE -> "Source"
        FollowMode.GRID -> "Beat grid"
        FollowMode.CHORD -> "Chords"
        FollowMode.KICK -> "Kick"
    })
    return when(tab) {
        null -> if (!canOriginalRhythm) emptyList() else listOf(true,false).map { lane ->
            val settings=fx.originalBoost
            val state=if (lane) bass else drums
            val name=if(lane) GuideLine("원곡 베이스","Original bass") else GuideLine("원곡 드럼","Original drums")
            val now=switches.enabled && !reference && settings.extra(lane)>0f && state.ready
            val db=if(now) settings.db(lane) else 0f
            val tenth=(10*db).roundToInt()
            val level=if (!now) "0 dB" else if (tenth%10==0) "+${tenth/10} dB"
                else "+${tenth/10}.${tenth%10} dB"
            val reason=when {
                now -> null
                !settings.enabled(lane) || !switches.enabled -> lang.primary("꺼짐","Off")
                reference -> lang.primary("원본 듣기","Original preview")
                state==StemBoostState.ANALYZING || analyzing -> lang.primary("분석 중","Analyzing")
                else -> lang.primary("미적용","Inactive")
            }
            val value=lang.primary("적용 $level","Applied $level")
            MatchGauge(name,if(reason==null) value else "$value · $reason",db/12f)
        }
        WorkTab.BASS -> if (SourceMatchSelection.isAutomatic(fx,tab) && !externalGuide &&
            (match?.bass==null || !canOriginalRhythm)) {
                if(canOriginalRhythm && match?.bpm!=null && !manualTempo) listOf(info("추종 방식","Follow mode",
                    lang.primary("악기 감지 없음 · 박자만","No instrument evidence · beat grid only"))) else emptyList()
            } else listOf(
            info("추종 방식","Follow mode",if(externalGuide) lang.primary("지정 음원·MIDI","Custom audio/MIDI") else mode(fx.rhythm.bass.mode)),
            gauge("음색 밝기","Brightness",if(!switches.bass && SourceMatchSelection.isAutomatic(fx,tab)) match?.bass?.brightness ?: fx.rhythm.bass.brightness else fx.rhythm.bass.brightness),
            gauge("타격감","Punch",if(!switches.bass && SourceMatchSelection.isAutomatic(fx,tab)) match?.bass?.punch ?: fx.rhythm.bass.punch else fx.rhythm.bass.punch),
            gauge("지속 보정","Sustain",if(!switches.bass && SourceMatchSelection.isAutomatic(fx,tab)) match?.bass?.sustain ?: fx.rhythm.bass.sustain else fx.rhythm.bass.sustain),
        )
        WorkTab.BEAT -> if (SourceMatchSelection.isAutomatic(fx,tab) && !externalGuide &&
            (match?.drums==null || !canOriginalRhythm)) {
                if(canOriginalRhythm && match?.bpm!=null && !manualTempo) listOf(info("추종 방식","Follow mode",
                    lang.primary("악기 감지 없음 · 박자만","No instrument evidence · beat grid only"))) else emptyList()
            } else listOf(
            info("추종 방식","Follow mode",if(externalGuide) lang.primary("지정 음원·MIDI","Custom audio/MIDI") else mode(fx.rhythm.beat.mode)),
            gauge("선명도","Clarity",if(!switches.beat && SourceMatchSelection.isAutomatic(fx,tab)) match?.drums?.clarity ?: fx.rhythm.beat.clarity else fx.rhythm.beat.clarity),
            gauge("타격감","Punch",if(!switches.beat && SourceMatchSelection.isAutomatic(fx,tab)) match?.drums?.punch ?: fx.rhythm.beat.punch else fx.rhythm.beat.punch),
        )
        WorkTab.FX, WorkTab.SPATIAL -> if(switches.enabled && switches.post && fx.post.reverbOn)
            listOf(gauge("리버브 세기","Reverb amount",fx.post.reverb)) else
            listOf(gauge("리버브 적용량","Reverb applied",0f))
        WorkTab.VOICE -> listOf(gauge("보컬 변환 비율","Vocal wet mix",fx.wet),
            info("설정된 보코더","Configured vocoders",((if(!fx.bypass && fx.voicePrimaryEnabled && fx.voicePrimaryAmount>0f) 1 else 0) +
                fx.voiceSlots.count { it?.enabled==true && it.amount>0f }).toString()))
        WorkTab.EQ -> emptyList()
        WorkTab.SOUND -> listOf(MatchGauge(GuideLine("공간감","Width"),"${(fx.master.width*200).roundToInt()}%",fx.master.width))
        WorkTab.MIX -> listOf(gauge("보컬 레벨","Vocal level",fx.vocal),gauge("반주 레벨","Backing level",fx.backing))
        else -> listOfNotNull(match?.meter?.let { info("한 마디 박자 수(추정)","Beats per bar (estimated)",it.toString()) })
    } + if (manualTempo && (tab==WorkTab.BASS || tab==WorkTab.BEAT))
        listOf(info("직접 정한 템포","Manual tempo","${fx.rhythm.bpm} BPM")) else emptyList()
}
