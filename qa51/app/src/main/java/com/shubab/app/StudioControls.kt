package com.shubab.app

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier

import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@Composable
internal fun EnginePanel(fx: Fx, change: (Fx) -> Unit, monitorConversion: () -> Unit) {
    val p = fx.conversion
    fun update(settings: VoiceSettings) = change(fx.copy(conversion = settings))
    val engines = listOf(
        VoiceEngine.CLASSIC to "클래식 보코더 · 16대역",
        VoiceEngine.LEGACY to "기존 음색 효과",
        VoiceEngine.VOCODER_11 to "11번 보코더 / No. 11",
        VoiceEngine.EXTERNAL to "합성 보코더",
        VoiceEngine.FILTER_BANK to "대역 필터",
        VoiceEngine.SPECTRAL to "주파수 재합성",
        VoiceEngine.GRANULAR to "잘게 겹치기",
    )
    Choices(engines,p.engine) { engine ->
        if (engine == VoiceEngine.CLASSIC && p.engine != engine) {
            monitorConversion()
            change(fx.copy(bypass = false, wet = 1f,
                conversion = VoiceSettings(engine = engine, wave = ExternalCarrier.SAW),scene=null,character=VoiceCharacter()))
        } else if (engine != p.engine) {
            change(fx.copy(bypass=false,conversion=p.copy(engine=engine,tracking=engine==VoiceEngine.VOCODER_11,dictionVeil=false),scene=null,character=VoiceCharacter()))
        }
    }
    HelpButton(voiceLabel(p.engine), engineDescription(p.engine))
    if (p.engine in listOf(VoiceEngine.SPECTRAL, VoiceEngine.GRANULAR, VoiceEngine.FILTER_BANK, VoiceEngine.LEGACY)) {
        EffectToggle("강한 음색 모드", fx.enhancedTexture) { change(fx.copy(enhancedTexture = it)) }
    }
    Level("변환된 소리 비율",fx.wet, reset = { change(fx.copy(wet = 1f)) }) { change(fx.copy(wet = it)) }
    if (p.engine == VoiceEngine.CLASSIC) {
        if (fx.bypass) Text("보컬 변환이 꺼져 있습니다")
        Text("변환된 소리 100%에서 원본 보컬은 빠집니다.")
        Text("변환 강도를 올리면 음역별 강약을 더 많이 반영합니다.")
    }
    if (p.engine == VoiceEngine.LEGACY) {
        Level("강도",fx.vocoder, reset = { change(fx.copy(vocoder = 0f)) }) { change(fx.copy(vocoder = it)) }
        Text("자동 음정 추적 · 실험용")
        Choices(listOf(8,16,32,64).map { it to "$it" },fx.bands) { change(fx.copy(bands = it)) }
        Choices(listOf(Carrier.SINE to "사인", Carrier.TRIANGLE to "삼각",
            Carrier.SAW to "톱니"),fx.carrier) { change(fx.copy(carrier = it)) }
        return
    }
    HelpButton("보코더 설정", "톱니파는 밝고, 펄스파는 날카롭고, 가산파는 부드럽습니다. 대역 수가 많으면 음역별 강약을 세밀하게 따라갑니다. 원곡 추적은 실험용입니다.")
    Level("변환 강도",p.strength, reset = { update(p.copy(strength = 1f)) }) { update(p.copy(strength = it)) }
    if (p.engine != VoiceEngine.EXTERNAL && p.engine != VoiceEngine.VOCODER_11 && p.engine != VoiceEngine.CLASSIC) return
    if (fx.midiPitch != null) {
        Text("MIDI 음정 제어 중")
        TextButton({ change(fx.copy(midiPitch = null)) }) { StudioActionLabel("MIDI 제어 해제") }
    }
    Choices(listOf(false to "음높이 고정",true to "원곡 음높이 따라가기 · 실험용"),
        p.tracking) { change(fx.copy(conversion = p.copy(tracking = it), midiPitch = null)) }
    if (p.tracking && fx.midiPitch == null) Text("음정이 순간적으로 튈 수 있습니다")
    else RangeControl("합성 소리 높이",p.fixedHz,65f..400f,"Hz", { update(p.copy(fixedHz = 155f)) }) { update(p.copy(fixedHz = it)) }

    if (p.engine == VoiceEngine.VOCODER_11) {
        Text("가산파 · 8대역 · 시작 8 ms · 사라짐 42 ms")
        return
    }
    StudioChoices(ExternalCarrier.entries.map { it to carrierLabel(it) },p.wave) { update(p.copy(wave = it)) }
    if (p.wave != ExternalCarrier.PULSE) Level("펄스파 섞기",p.pulseMix, reset = { update(p.copy(pulseMix = 0f)) }) { update(p.copy(pulseMix = it)) }
    RangeControl("포먼트",fx.character.formant*100,-100f..100f,"%",{ change(fx.copy(character=fx.character.copy(formant=0f))) }) {
        change(fx.copy(character=fx.character.copy(formant=it/100)))
    }
    Level("높은 배음",p.harmonics, reset = { update(p.copy(harmonics = 0f)) }) { update(p.copy(harmonics = it)) }
    RangeControl("밝기",p.brightness*100,-100f..100f,"%", { update(p.copy(brightness = 0f)) }) { update(p.copy(brightness = it/100)) }
    if (p.engine != VoiceEngine.CLASSIC)
        Choices(listOf(8,16,32,64).map { it to "$it 밴드" },p.bands) { update(p.copy(bands = it)) }
    RangeControl("반응 시작 시간",p.attack,1f..80f,"ms", { update(p.copy(attack = 6f)) }) { update(p.copy(attack = it)) }
    RangeControl("잔류 시간",p.release,5f..240f,"ms", { update(p.copy(release = 43f)) }) { update(p.copy(release = it)) }
}

internal const val VOCAL_MUFFLE_CARD=14
internal const val VOCAL_DOUBLE_CARD=15
private const val vocalMuffleTitle="보컬 먹먹함"
private const val vocalDoubleTitle="보컬 더블트래킹"
private val isolatedVocalFx = setOf("보컬 찹","보컬 크러시",vocalMuffleTitle,vocalDoubleTitle)

private data class FxCardSpec(val title:String, val english:String, val on:Boolean, val value:Float,
                              val toggle:(Boolean)->Unit, val adjust:(Float)->Unit, val reset:()->Unit)

@Composable
internal fun PostPanel(p: PostSettings, routeEnabled:Boolean=true, wholeSong:Boolean=false,
                       hasBacking:Boolean=true, selectedCard:Int=0, selectCard:(Int)->Unit={},
                       chopTempo:Int?=null, canVocalOnlyFx:Boolean=true, openIsolatedVocal:(()->Unit)?=null,
                       currentVocalSeconds: ()->Double = { 0.0 }, vocalDuration: Double = 0.0,
                       loopVocalSeconds: Pair<Double,Double>?=null,
                       update: (PostSettings) -> Unit) {
    val language=LocalStudioLanguage.current
    fun targetLabel(target: FxTarget) = if (wholeSong && target == FxTarget.VOCAL) "원곡" else target.label

    StudioChoices(FxTarget.entries.map { it to targetLabel(it) },p.target) { update(p.copy(target=it)) }
    Text(language.primary("찹·크러시·먹먹함·더블트래킹은 분리 보컬에만 적용돼요.",
        "Chop, Crush, Muffle and Double Tracking apply only to an isolated vocal."),
        style=MaterialTheme.typography.bodySmall)
    if (!routeEnabled) Text(language.primary(
        "전체 효과와 후단 효과가 모두 켜져야 적용됩니다.",
        "Turn on both Master and Post FX to hear these effects."),
        style=MaterialTheme.typography.bodySmall)
    if (p.target == FxTarget.BACKING && !hasBacking) Text(language.primary(
        "불러온 반주가 없습니다. 완성곡에는 원곡 또는 전체를 선택하세요.",
        "No backing track loaded. Choose Original song or Mix for a complete song."),
        style=MaterialTheme.typography.bodySmall)
    Level("변환된 소리 비율",p.wet) { update(p.copy(wet=it)) }
    val defaults=PostSettings()
    val cards=listOf(
        FxCardSpec("리버브","Reverb",p.reverbOn,p.reverb,{ update(p.copy(reverbOn=it)) },{ update(p.copy(reverb=it)) },{ update(p.copy(reverbOn=false,reverb=defaults.reverb)) }),
        FxCardSpec("코러스","Chorus",p.chorusOn,p.chorus,{ update(p.copy(chorusOn=it)) },{ update(p.copy(chorus=it)) },{ update(p.copy(chorusOn=false,chorus=defaults.chorus)) }),
        FxCardSpec("트레몰로","Tremolo",p.tremoloOn,p.tremolo,{ update(p.copy(tremoloOn=it)) },{ update(p.copy(tremolo=it)) },{ update(p.copy(tremoloOn=false,tremolo=defaults.tremolo)) }),
        FxCardSpec("딜레이","Delay",p.delayOn,p.delay,{ update(p.copy(delayOn=it)) },{ update(p.copy(delay=it)) },{ update(p.copy(delayOn=false,delay=defaults.delay)) }),
        FxCardSpec("디스토션","Distortion",p.distortionOn,p.distortion,{ update(p.copy(distortionOn=it)) },{ update(p.copy(distortion=it)) },{ update(p.copy(distortionOn=false,distortion=defaults.distortion)) }),
        FxCardSpec("플랜저","Flanger",p.flangerOn,p.flanger,{ update(p.copy(flangerOn=it)) },{ update(p.copy(flanger=it)) },{ update(p.copy(flangerOn=false,flanger=defaults.flanger)) }),
        FxCardSpec("페이저","Phaser",p.phaserOn,p.phaser,{ update(p.copy(phaserOn=it)) },{ update(p.copy(phaser=it)) },{ update(p.copy(phaserOn=false,phaser=defaults.phaser)) }),
        FxCardSpec("글리치","Glitch",p.glitchOn,p.glitch,{ update(p.copy(glitchOn=it)) },{ update(p.copy(glitch=it)) },{ update(p.copy(glitchOn=false,glitch=defaults.glitch)) }),
        FxCardSpec("피치 시프트","Pitch Shift",p.pitchOn,p.pitch,{ update(p.copy(pitchOn=it)) },{ update(p.copy(pitch=it)) },{ update(p.copy(pitchOn=false,pitch=defaults.pitch)) }),
        FxCardSpec("그래뉼러","Granular",p.granularOn,p.granular,{ update(p.copy(granularOn=it)) },{ update(p.copy(granular=it)) },{ update(p.copy(granularOn=false,granular=defaults.granular)) }),
        FxCardSpec("스펙트럴 프리즈","Spectral Freeze",p.freezeOn,p.freeze,{ update(p.copy(freezeOn=it)) },{ update(p.copy(freeze=it)) },{ update(p.copy(freezeOn=false,freeze=defaults.freeze)) }),
        FxCardSpec("소리 번짐","Smearing",p.smearOn,p.smear,{ update(p.copy(smearOn=it)) },{ update(p.copy(smear=it)) },{ update(p.copy(smearOn=false,smear=defaults.smear)) }),
        FxCardSpec("보컬 찹","Vocal Chop",p.chopOn,p.chop,
            { update(p.copy(chopOn=it)) },{ update(p.copy(chop=it)) },
            { update(p.copy(chopOn=false,chop=defaults.chop,chopDivision=defaults.chopDivision,chopGate=defaults.chopGate)) }),
        FxCardSpec("보컬 크러시","Vocal Crush",p.crushOn,p.crush,
            { update(p.copy(crushOn=it)) },{ update(p.copy(crush=it)) },
            { update(p.copy(crushOn=false,crush=defaults.crush,crushBits=defaults.crushBits,crushHold=defaults.crushHold)) }),
        FxCardSpec(vocalMuffleTitle,"Vocal Muffle",p.muffle.enabled,p.muffle.amount,
            { update(p.copy(muffle=p.muffle.copy(enabled=it))) },
            { update(p.copy(muffle=p.muffle.copy(amount=it))) },
            { update(p.copy(muffle=defaults.muffle)) }),
        FxCardSpec(vocalDoubleTitle,"Vocal Double Tracking",p.doubleTrack.enabled,p.doubleTrack.amount,
            { update(p.copy(doubleTrack=p.doubleTrack.copy(enabled=it))) },
            { update(p.copy(doubleTrack=p.doubleTrack.copy(amount=it))) },
            { update(p.copy(doubleTrack=defaults.doubleTrack)) })
    )
    val selected = selectedCard.coerceIn(cards.indices)
    if (selected==VOCAL_MUFFLE_CARD) {
        val fx=p.muffle
        VocalTimedEffectPanel(VocalTimedFx.MUFFLE,VocalTimedUi(fx.enabled,fx.amount,fx.sectionOnly,fx.startSeconds,fx.endSeconds),
            canVocalOnlyFx,routeEnabled,p.wet>0f,currentVocalSeconds,vocalDuration,loopVocalSeconds,openIsolatedVocal) {
            update(p.copy(muffle=VocalMuffleSettings(it.enabled,it.amount,it.sectionOnly,it.startSeconds,it.endSeconds)))
        }
    } else if (selected==VOCAL_DOUBLE_CARD) {
        val fx=p.doubleTrack
        VocalTimedEffectPanel(VocalTimedFx.DOUBLE,VocalTimedUi(fx.enabled,fx.amount,fx.sectionOnly,fx.startSeconds,fx.endSeconds),
            canVocalOnlyFx,routeEnabled,p.wet>0f,currentVocalSeconds,vocalDuration,loopVocalSeconds,openIsolatedVocal) {
            update(p.copy(doubleTrack=VocalDoubleSettings(it.enabled,it.amount,it.sectionOnly,it.startSeconds,it.endSeconds)))
        }
    }
    Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
        cards.chunked(3).forEachIndexed { row,items ->
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                items.forEachIndexed { col,item ->
                    val index=row*3+col
                    val timeFxReady=when(index) {
                        VOCAL_MUFFLE_CARD -> p.muffle.amount>0f && (!p.muffle.sectionOnly || p.muffle.hasValidSection())
                        VOCAL_DOUBLE_CARD -> p.doubleTrack.amount>0f && (!p.doubleTrack.sectionOnly || p.doubleTrack.hasValidSection())
                        else -> true
                    }
                    StudioFxCard(item.title,item.english,item.on,selected==index,index,Modifier.weight(1f),
                        routeEnabled=routeEnabled && timeFxReady && (item.title !in isolatedVocalFx || canVocalOnlyFx)) { selectCard(index) }
                }
                repeat(3-items.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        if(selected==VOCAL_MUFFLE_CARD || selected==VOCAL_DOUBLE_CARD) return@Column
        val item=cards[selected.coerceIn(cards.indices)]
        Surface(shape=androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
            color=MaterialTheme.colorScheme.surfaceContainerHigh,modifier=Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                val dedicated=item.title in isolatedVocalFx
                if (dedicated && !canVocalOnlyFx) {
                    Text(language.primary("분리한 보컬을 열어 주세요.","Open an isolated vocal first."),
                        style=MaterialTheme.typography.titleMedium)
                    Text(language.primary("완성곡이나 반주는 자르거나 거칠게 만들지 않아요.",
                        "Complete songs and backing tracks are left untouched."),
                        style=MaterialTheme.typography.bodySmall)
                    if (openIsolatedVocal!=null) StudioButton("보컬만 불러오기",true,openIsolatedVocal)
                } else {
                EffectToggle(item.title,item.on,item.reset,item.toggle)
                if (item.title=="피치 시프트") Text("${((item.value-.5f)*24f).roundToInt()} st",style=MaterialTheme.typography.titleMedium)
                val chopping=item.title=="보컬 찹"
                Level(if (selected == 0) "울림 정도" else if(chopping) "자르는 깊이" else "효과 믹스",item.value,update=item.adjust)
                if (chopping) {
                    Text(chopTempo?.let { "$it BPM · "+language.primary("박자에 맞춰 자르기","Beat-synced slices") }
                        ?: language.primary("박자에 맞춰 자르기","Beat-synced slices"),
                        style=MaterialTheme.typography.bodyMedium)
                    StudioChoices(listOf(1 to "1/4",2 to "1/8",4 to "1/16"),chopSteps(p.chopDivision)) {
                        update(p.copy(chopDivision=it))
                    }
                    RangeControl("소리가 남는 길이",p.chopGate*100,12f..90f,"%",{ update(p.copy(chopGate=defaults.chopGate)) }) {
                        update(p.copy(chopGate=it/100f))
                    }
                    Text(language.primary("목소리를 박자에 맞춰 잘라요. 보컬만 자르려면 분리한 보컬에 적용하세요.",
                        "Slices follow the beat. Apply it to an isolated vocal to leave the backing intact."),
                        style=MaterialTheme.typography.bodySmall)
                }
                if (item.title=="보컬 크러시") {
                    RangeControl("해상도",p.crushBits.toFloat(),4f..16f,"bit",{ update(p.copy(crushBits=defaults.crushBits)) }) {
                        update(p.copy(crushBits=it.roundToInt()))
                    }
                    RangeControl("샘플링 줄이기",p.crushHold.toFloat(),1f..16f,"×",{ update(p.copy(crushHold=defaults.crushHold)) }) {
                        update(p.copy(crushHold=it.roundToInt()))
                    }
                    Text(language.primary("비트 수가 낮고 샘플링 배수가 높을수록 거칠고 디지털처럼 들려요.",
                        "Lower bit depth and a higher downsampling factor add a rough digital texture."),
                        style=MaterialTheme.typography.bodySmall)
                }
                val target = if(dedicated) language.primary("분리 보컬 전용","Isolated vocal only") else
                    targetLabel(p.target).let { language.primary(it,studioEnglish(p.target,it)) }
                Text("${item.english} · $target",
                    style=MaterialTheme.typography.bodySmall)
                if (selected == 0 && !item.on) Text(language.primary(
                    "리버브를 켜면 울림 정도가 적용됩니다.",
                    "Switch Reverb on to apply the amount."),
                    style=MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
internal fun MasterPanel(p: MasterSettings, effectsOn: Boolean, update: (MasterSettings) -> Unit) {
    val selected = p.activeQualityPresetMask()
    val lang = LocalStudioLanguage.current
    Text(lang.primary("여러 효과를 함께 켤 수 있어요. 스네어 타격감은 원곡의 대역을 보정하며 새 스네어를 추가하지 않습니다.",
        "Combine effects. Snare Punch shapes the original mix; it does not add a drum."),
        style=MaterialTheme.typography.bodySmall)
    presetsEq.withIndex().toList().chunked(3).forEach { row ->
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            row.forEach { (index, preset) ->
                val (name, _) = preset
                val checked = selected and (1 shl index) != 0
                val active = checked && effectsOn && p.qualityPercent > 0
                ApprovedTile(name,studioEnglish(name,name),Modifier.weight(1f),
                    selected=checked,
                    state=when {
                        active -> lang.primary("켜짐","ON")
                        checked -> lang.primary("선택됨 · 미적용","Selected · inactive")
                        else -> lang.primary("꺼짐","OFF")
                    },
                    stateColor=if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    onClick={ update(p.toggleQualityPreset(index)) },
                    highlight=if (active) MaterialTheme.colorScheme.primary else null) { PresetGlyph(name,name,index) }
            }
            repeat(3-row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
    if (selected != 0) {
        RangeControl("음질 효과 강도",p.qualityPercent.toFloat(),0f..150f,"%",
            { update(p.setQualityPresets(selected,100)) }) {
            update(p.setQualityPresets(selected,it.roundToInt()))
        }
        if (p.needsQualityPeakProtection()) Text(lang.primary("과한 피크를 제한합니다.","Peak protection is active for this combination."),
            style=MaterialTheme.typography.bodySmall)
    }
    RangeControl("공간감",p.width*200,0f..200f,"%", { update(p.copy(width=.5f)) }) { update(p.copy(width=it/200)) }
    Level("탁한 소리 줄이기",p.mud, reset = { update(p.copy(mud = 0f)) }) { update(p.copy(mud = it)) }
    Level("높은 소리 선명도",p.clarity, reset = { update(p.copy(clarity = 0f)) }) { update(p.copy(clarity = it)) }
    Level("큰 소리 눌러주기",p.compression, reset = { update(p.copy(compression = 0f)) }) { update(p.copy(compression = it)) }

    EffectToggle("과한 음량 제한",p.limiter, { update(p.copy(limiter = false)) }) { update(p.copy(limiter = it)) }
    RangeControl("출력 음량",(p.output-.5f)*36,-18f..18f,"dB", { update(p.copy(output = .5f)) }) { update(p.copy(output = it/36+.5f)) }

}

@Composable
internal fun StemPanel(p: StemSwitches, hasBacking: Boolean, update: (StemSwitches) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        StudioFilterChip(p.vocalMute,{ update(p.copy(vocalMute = !p.vocalMute)) },{ Text("보컬 음소거") })
        StudioFilterChip(p.vocalSolo,{ update(p.copy(vocalSolo = !p.vocalSolo)) },{ Text("보컬 솔로") })
        StudioFilterChip(p.backingMute,{ update(p.copy(backingMute = !p.backingMute)) },{ Text("반주 음소거") },
            enabled = hasBacking)
        StudioFilterChip(p.backingSolo,{ update(p.copy(backingSolo = !p.backingSolo)) },{ Text("반주 솔로") },
            enabled = hasBacking)
    }
}

@Composable
private fun EffectToggle(label: String, on: Boolean, reset: (() -> Unit)? = null, update: (Boolean)->Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        PresetGlyph(null,label,0)
        Spacer(Modifier.width(8.dp))
        StudioLabel(label,Modifier.weight(1f))
        effectDescription(label)?.let { HelpButton(label, it) }
        if (reset != null) ResetIcon(reset,"$label 초기화")
        StudioSwitch(on,update)
    }
}

@Composable
private fun <T> Choices(choices: List<Pair<T,String>>, selected: T, update: (T)->Unit) {
    StudioChoices(choices,selected,choose=update)
}

@Composable
internal fun RangeControl(label: String, value: Float, range: ClosedFloatingPointRange<Float>, unit: String,
                         reset: (() -> Unit)? = null, update: (Float)->Unit) {
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        PresetGlyph(null,label,0)
        Spacer(Modifier.width(8.dp))
        StudioLabel(label,Modifier.weight(1f))
        StudioControlValue("${value.roundToInt()}$unit")
        effectDescription(label)?.let { HelpButton(label, it) }
        if (reset != null) ResetIcon(reset,"$label 초기화")
    }
    StudioSlider(value,update,valueRange = range)
}

@Composable
internal fun ExportDialog(title: String, hasVocal: Boolean, hasBacking: Boolean, songSpeed: Float, showHelp: ()->Unit, close: ()->Unit, save: (ExportSpec,String)->Unit) {
    var format by remember { mutableStateOf(ExportFormat.WAV16) }
    var rate by remember { mutableIntStateOf(0) }
    var track by remember { mutableIntStateOf(if (hasVocal) 0 else 2) }
    var name by remember { mutableStateOf("${title}_SHUBAB") }
    StudioDialog(onDismissRequest = close, title = { Text("오디오 내보내기") }, text = {
        Column(Modifier.heightIn(max = 365.dp).verticalScroll(rememberScrollState())) {
            GuideEntry(open=showHelp)
            Text("형식 (WAV · MP3)", style=MaterialTheme.typography.titleSmall)
            StudioChoices(ExportFormat.entries.map {
                it to "${it.ext.uppercase()} ${it.bits} ${if(it.ext == "mp3") "kbps" else if(it == ExportFormat.WAV32_FLOAT) "bit float" else "bit"}"
            },format,colorful=true) { format = it }
            Spacer(Modifier.height(8.dp))
            Text("샘플레이트",style=MaterialTheme.typography.titleSmall)
            Text("보통 ‘원본’을 고르면 돼요.",style=MaterialTheme.typography.bodySmall)
            StudioChoices(listOf(0 to "원본",44100 to "44.1 kHz",48000 to "48 kHz"),rate,colorful=true) { rate = it }
            Spacer(Modifier.height(8.dp))
            Text("저장할 소리",style=MaterialTheme.typography.titleSmall)
            StudioChoices((if (hasVocal) listOf(0 to "합성본", 1 to "변환 보컬", 3 to "원본 보컬") else emptyList()) +
                (if (hasBacking) listOf(2 to "변환 반주",4 to "원본 반주") else emptyList()), track,colorful=true) { track = it }
            if (track == 0 && songSpeed != 1f) {
                Text("합성본 속도 · ${songSpeed}×",style=MaterialTheme.typography.bodySmall)
                if (format.ext != "mp3" && format.bits > 16) Text(
                    "속도 변환은 16비트로 처리됩니다. 원래 속도로 저장하면 이 제한이 없습니다.",
                    style=MaterialTheme.typography.bodySmall)
            }
            OutlinedTextField(name,{ name = it.take(120) },singleLine = true,label = { Text("파일명") })
        }
    },confirmButton = {
        StudioButton({
            val plain = name.trim().replace('/','_').replace('\\','_')
            save(ExportSpec(format,rate,vocalOnly = track in listOf(1,3), backingOnly = track in listOf(2,4), originalStem = track >= 3),
                if (plain.endsWith(".${format.ext}",true)) plain else "$plain.${format.ext}")
        },enabled = name.isNotBlank()) { StudioActionLabel("검사 후 저장") }
    },dismissButton = { TextButton(close) { StudioActionLabel("취소") } })
}
