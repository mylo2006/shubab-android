package com.shubab.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlin.math.roundToInt

private val voiceAccent = Color(0xFF54E8F9)
private val voiceAccents = listOf(voiceAccent, Color(0xFFAF86FF), Color(0xFFF5CE60))
private val voiceSurface = Color(0xFF102938)
private val voiceCard = Color(0xFF123143)
private val slotDefaults = listOf(VoiceScene.CLASSIC, VoiceScene.SOFT_MELODY_VOCODER, VoiceScene.SPECTRAL)
private val voicePresets = listOf(null, VoiceScene.CLASSIC, VoiceScene.SOFT_MELODY_VOCODER, VoiceScene.MELODY_VEIL) +
    VoiceScene.entries.filterNot { it == VoiceScene.CLASSIC || it == VoiceScene.SOFT_MELODY_VOCODER || it == VoiceScene.MELODY_VEIL }
private val presetGroups = listOf(
    Triple("전체", "All", voicePresets),
    Triple("보코더", "Vocoder", listOf(VoiceScene.CLASSIC, VoiceScene.SOFT_MELODY_VOCODER, VoiceScene.ADDITIVE, VoiceScene.FILTER)),
    Triple("신스·변조", "Synth", listOf(VoiceScene.MELODY_VEIL, VoiceScene.ROBOT, VoiceScene.MELODIC_ROBOT, VoiceScene.SOFT, VoiceScene.HARD, VoiceScene.ABSTRACT)),
    Triple("실험적", "Experimental", listOf(VoiceScene.DREAM, VoiceScene.SPECTRAL, VoiceScene.GRANULAR)),
)
private val pitchModes = setOf(VoiceEngine.CLASSIC, VoiceEngine.EXTERNAL, VoiceEngine.VOCODER_11)
private fun namedScene(name: String?) = VoiceScene.entries.firstOrNull { it.name == name }

/** Fitting never changes card height or the accessibility label. */
@Composable
private fun VoiceFitText(label: String, base: TextStyle, min: Int, lines: Int, color: Color) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val width = constraints.maxWidth
        val style = remember(label, width, base, min, lines, measurer) {
            var points = base.fontSize.value.roundToInt().coerceAtLeast(min)
            var fit = base.copy(fontSize = points.sp, lineHeight = (points + 2).sp)
            while (points > min && measurer.measure(label, fit, maxLines = lines,
                    constraints = Constraints(maxWidth = width)).hasVisualOverflow) {
                points--
                fit = base.copy(fontSize = points.sp, lineHeight = (points + 2).sp)
            }
            fit
        }
        Text(label, style = style, color = color, textAlign = TextAlign.Center,
            maxLines = lines, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun VoicePanelCard(body: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = voiceSurface,
        border = BorderStroke(1.dp, voiceAccent.copy(alpha = .24f))) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp), content = body)
    }
}

@Composable
private fun VoiceValue(ko: String, en: String, value: Float, accent: Color, range: ClosedFloatingPointRange<Float> = 0f..1f,
                       onValue: (Float) -> Unit) {
    val language = LocalStudioLanguage.current
    val label = language.primary(ko, en)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        DualName(ko,en,Modifier.width(96.dp),MaterialTheme.typography.labelMedium,align=TextAlign.Start,lines=2,englishLines=2)
        androidx.compose.runtime.CompositionLocalProvider(LocalControlAccent provides accent) {
            StudioSlider(value, onValue, Modifier.weight(1f).semantics { contentDescription = label }, valueRange = range)
        }
        androidx.compose.runtime.CompositionLocalProvider(LocalControlAccent provides accent) {
            StudioControlValue("${(value * 100f).roundToInt()}%")
        }
    }
}

@Composable
private fun VoiceAction(label:String, modifier:Modifier, ink:Color, selected:Boolean, english:String?=null, action:()->Unit) {
    val shape=RoundedCornerShape(10.dp)
    Box(modifier.height(48.dp).clip(shape).studioFinish().background(if(selected) ink else voiceCard)
        .border(1.dp,ink.copy(alpha=.32f),shape)
        .selectable(selected,role=Role.Tab,onClick=action).padding(horizontal=3.dp),
        contentAlignment=Alignment.Center) {
        val fg=if(selected) voiceSurface else MaterialTheme.colorScheme.onSurface
        val symbol=if(selected) voiceSurface else ink
        if(label in listOf("편집","편집 중","Edit","Editing")) {
            Row(verticalAlignment=Alignment.CenterVertically,modifier=Modifier.padding(horizontal=6.dp)) {
                StudioActionGlyph(label,symbol,true)
                DualName(label,english,style=MaterialTheme.typography.labelLarge,ink=fg)
            }
        } else if (label in listOf("세부 설정","믹서","조합 저장","곡 정보","Details","Mixer","Save mix","Source")) {
            Column(horizontalAlignment=Alignment.CenterHorizontally) {
                StudioActionGlyph(if(label=="Save mix") "조합 저장" else label,symbol,true)
                Spacer(Modifier.height(3.dp))
                DualName(label,english,style=MaterialTheme.typography.labelMedium,ink=fg)
            }
        } else DualName(label,english,style=MaterialTheme.typography.labelLarge,ink=fg)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MultiVocoderPanel(
    fx: Fx, activeSlot: Int, setActiveSlot: (Int) -> Unit, voiceOn: Boolean,
    masterOn: Boolean, comparingOriginal: Boolean, wholeSong: Boolean,
    toggleVoice: (Boolean) -> Unit, edit: (Fx) -> Unit, arm: (Fx) -> Unit,
    page: Int, setPage: (Int) -> Unit, headerOnly: Boolean,
) {
    val language = LocalStudioLanguage.current
    val typography = MaterialTheme.typography
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val slots = fx.extraVoiceSlots()
    fun extra(index: Int): VoiceSlot =
        slots.getOrNull(index - 1) ?: slotDefaults[index].toVoiceSlot().copy(enabled = false)
    fun laneSet(index: Int, change: (VoiceSlot) -> VoiceSlot) = edit(fx.withVoiceSlot(index - 1, change(extra(index))))
    val selected = activeSlot.coerceIn(0, 2)
    val accent = voiceAccents[selected]
    val selectedScene = if (selected == 0) namedScene(fx.scene) else namedScene(extra(selected).preset)
    val conversion = if (selected == 0) fx.conversion else extra(selected).conversion
    val character = if (selected == 0) fx.character else extra(selected).character
    fun laneOn(index: Int) = if (index == 0) fx.voicePrimaryEnabled && (!fx.bypass || fx.scene != null) else extra(index).enabled
    fun weight(index: Int) = if (index == 0) fx.effectiveVoicePrimaryAmount() else extra(index).amount
    fun setWeight(index: Int, value: Float) {
        if (index == 0) edit(fx.withVoicePrimary(amount = value))
        else laneSet(index) { it.copy(amount = value) }
    }
    fun setConversion(value: VoiceSettings, clearMidi: Boolean = false) {
        if (selected == 0) edit(fx.copy(conversion = value, midiPitch = if (clearMidi) null else fx.midiPitch))
        else laneSet(selected) { it.copy(conversion = value) }
    }
    fun setCharacter(value: VoiceCharacter) {
        if (selected == 0) edit(fx.copy(character = value))
        else laneSet(selected) { it.copy(character = value) }
    }
    fun toggleLane(index: Int, on: Boolean) {
        if (index == 0) {
            val updated = fx.withVoicePrimary(enabled = on)
            if (on) arm(updated.copy(bypass = false)) else edit(updated)
        } else {
            var updated = fx.withVoiceSlot(index - 1, extra(index).copy(enabled = on))
            if (on && fx.bypass && fx.scene == null) updated = updated.withVoicePrimary(enabled = false)
            if (on) arm(updated.copy(bypass = false)) else edit(updated)
        }
    }
    fun changePreset(scene: VoiceScene) {
        val updated = fx.replaceVocoderSound(selected, scene)
        if (fx.bypass && !updated.bypass) arm(updated) else edit(updated)
    }
    fun resetSelected() {
        if (selected == 0) {
            val base = fx.withVoicePrimary()
            val reset = selectedScene?.apply(base) ?: base.copy(
                conversion = VoiceSettings(engine = base.conversion.engine),
                character = VoiceCharacter(), vocoder = 0f)
            edit(reset.copy(bypass = fx.bypass, wet = fx.wet))
        } else {
            laneSet(selected) { old -> (selectedScene ?: slotDefaults[selected]).toVoiceSlot(old.amount).copy(enabled = old.enabled) }
        }
    }
    fun laneLabel(index: Int) = language.primary("보코더 ${index + 1}", "Vocoder ${index + 1}")
    val canHear = masterOn && voiceOn && !fx.bypass && !comparingOriginal && fx.wet > 0f
    if (headerOnly) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (i in 0..2) {
                val current = if (i == 0) namedScene(fx.scene) else namedScene(extra(i).preset)
                val ink = voiceAccents[i]
                val editing = selected == i
                val shape = RoundedCornerShape(14.dp)
                val title = current?.let { language.primary(it.title, studioEnglish(it,it.title)) }
                    ?: language.primary("직접 설정", "Custom")
                CompositionLocalProvider(LocalControlAccent provides ink) {
                    Column(Modifier.weight(1f).clip(shape).background(if (editing) voiceCard else voiceSurface)
                        .border(if (editing) 2.dp else 1.dp, ink.copy(alpha=if(editing) 1f else .35f), shape)
                        .padding(4.dp), horizontalAlignment=Alignment.CenterHorizontally) {
                        Row(verticalAlignment=Alignment.CenterVertically,modifier=Modifier.padding(horizontal=4.dp,vertical=2.dp)) {
                            PresetGlyph(current,current?.title ?: "보컬",i,17.dp)
                            DualName(laneLabel(i),"Vocoder ${i+1}",style=typography.titleSmall,ink=ink)
                        }
                        Column(Modifier.fillMaxWidth().height(if(language==StudioLanguage.BOTH) 80.dp else 56.dp).clip(RoundedCornerShape(10.dp))
                            .studioFinish().background(ink.copy(alpha=.13f)).clickable(role=Role.Button) {
                                setActiveSlot(i); setPage(1)
                            }.padding(horizontal=2.dp),verticalArrangement=Arrangement.Center) {
                            DualName(title,current?.let { studioEnglish(it,it.title) } ?: "Custom",
                                style=typography.labelMedium,ink=MaterialTheme.colorScheme.onSurface,lines=2,englishLines=2)
                            DualName("소리 바꾸기 ▾","Change ▾",style=typography.labelLarge,ink=ink)
                        }
                        Box(Modifier.semantics { contentDescription = laneLabel(i) }) {
                            StudioSwitch(laneOn(i), { toggleLane(i,it) })
                        }
                        VoiceFitText(language.primary("혼합 ","Mix ") + "${(weight(i)*100).roundToInt()}%",
                            typography.labelMedium,9,1,if(laneOn(i)) ink else muted)
                        StudioSlider(weight(i), { setWeight(i,it) }, Modifier.fillMaxWidth().semantics {
                            contentDescription = laneLabel(i) + language.primary(" 혼합"," mix")
                        })
                        val focused = editing && page == 0
                        VoiceAction(language.primary(if(focused) "편집 중" else "편집",if(focused) "Editing" else "Edit"),
                            Modifier.fillMaxWidth(),ink,focused,if(focused) "Editing" else "Edit") { setActiveSlot(i); setPage(0) }
                    }
                }
            }
        }
        return
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        listOf("세부 설정" to "Details","믹서" to "Mixer","조합 저장" to "Save mix","곡 정보" to "Source")
            .zip(listOf(0,2,3,4)).forEach { (label,id) ->
                VoiceAction(language.primary(label.first,label.second),Modifier.weight(1f),accent,page==id,label.second) { setPage(id) }
            }
    }
    if (page == 2 || !voiceOn || fx.bypass) Row(Modifier.fillMaxWidth(), verticalAlignment=Alignment.CenterVertically) {
        DualName("보코더 전체","Vocoder Bus",Modifier.weight(1f),align=TextAlign.Start)
        StudioSwitch(voiceOn,toggleVoice)
    }
        if (!canHear && (0..2).any { laneOn(it) }) Text(language.primary(
            when {
                !masterOn -> "전체 효과가 꺼져 있어요."
                comparingOriginal -> "지금 원본을 듣는 중이에요. 위에서 변환음을 선택해 보세요."
                !voiceOn || fx.bypass -> "보코더 전체가 꺼져 있어요."
                else -> "보컬 변환 비율이 0%예요."
            },
            when {
                !masterOn -> "Master effects are off."
                comparingOriginal -> "Listening to the original. Switch the player to processed audio to hear these effects."
                !voiceOn || fx.bypass -> "The vocoder bus is off."
                else -> "Vocal wet mix is 0%."
            }), color = muted, style = typography.bodySmall)
    CompositionLocalProvider(LocalControlAccent provides accent) {
    if (page == 0) VoicePanelCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            DualName("보코더 ${selected + 1} 세부 설정","Vocoder ${selected+1} Settings",
                Modifier.weight(1f),typography.titleMedium,accent,TextAlign.Start)
            ResetIcon(::resetSelected, language.primary("보코더 ${selected + 1} 세부값 초기화", "Reset vocoder ${selected + 1} settings"))
        }
        if (!laneOn(selected)) Text(language.primary("꺼진 상태에서도 세팅할 수 있어요. 켜면 적용돼요.",
            "Edit while off; switch this vocoder on to hear it."), style = typography.bodySmall, color = muted)
        if (selected == 0 && conversion.engine == VoiceEngine.LEGACY) {
            VoiceValue("변환 강도", "Conversion Strength", fx.vocoder, accent) { edit(fx.copy(vocoder = it)) }
        } else VoiceValue("변환 강도", "Conversion Strength", conversion.strength, accent) {
            setConversion(conversion.copy(strength = it))
        }
        VoiceValue("신시사이저 질감", "Synth Texture", character.synth, accent) { setCharacter(character.copy(synth = it)) }
        VoiceValue("포먼트 · 목소리 톤", "Formant · Voice Tone", character.formant, accent, -1f..1f) { setCharacter(character.copy(formant = it)) }
        var more by rememberSaveable(selected) { mutableStateOf(false) }
        VoiceAction(language.primary(if (more) "추가 설정 접기" else "추가 설정 펼치기",
            if (more) "Hide More Settings" else "More Settings"),Modifier.fillMaxWidth(),accent,more,if(more) "Hide More Settings" else "More Settings") { more = !more }
        if (more) {
            VoiceValue("기계적인 느낌", "Mechanical Tone", character.mechanical, accent) { setCharacter(character.copy(mechanical = it)) }
            VoiceValue("부드러움", "Softness", character.softness, accent) { setCharacter(character.copy(softness = it)) }
            if (conversion.engine == VoiceEngine.CLASSIC || conversion.engine == VoiceEngine.EXTERNAL) {
                VoiceValue("음색 밝기", "Brightness", conversion.brightness, accent, -1f..1f) { setConversion(conversion.copy(brightness = it)) }
            }
            if (conversion.engine in pitchModes) {
                EffectToggle16("멜로디 유지 · 추적", conversion.tracking) { setConversion(conversion.copy(tracking = it), clearMidi = true) }
            } else Text(language.primary("입력의 음높이 흐름을 사용해요.", "This mode follows the input pitch contour."),
                style = typography.bodySmall, color = muted)
        }
        if (selectedScene == VoiceScene.MELODY_VEIL) {
            Text(language.primary("멜로디는 따라가고 날카로운 자음·치찰음은 덜 전달해요.",
                "Follows the melody while softening sharp consonants and sibilance."),
                style = typography.bodySmall, color = muted)
        }
        if (wholeSong && (selectedScene == VoiceScene.SOFT_MELODY_VOCODER || selectedScene == VoiceScene.MELODY_VEIL)) {
            Text(language.primary("완성곡에서는 반주 음도 따라갈 수 있어요. 보컬 스템으로 시험해 보세요.",
                "In a full mix, the tracker may follow instruments. Try an isolated vocal."), style = typography.bodySmall, color = muted)
        }
    }
    if (page == 1) androidx.compose.ui.window.Dialog(
        onDismissRequest = { setPage(0) },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth=false)
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=24.dp)
            .clip(RoundedCornerShape(16.dp)).background(voiceSurface).padding(10.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text(language.primary("보코더 ${selected+1} · 소리 바꾸기","Vocoder ${selected+1} · Choose sound"),
                Modifier.weight(1f),style=typography.titleMedium,color=accent)
            VoiceAction(language.primary("닫기","Close"),Modifier.width(60.dp),accent,false,"Close") { setPage(0) }
        }
        Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState()),
            verticalArrangement=Arrangement.spacedBy(6.dp)) {

        Text(language.primary("선택한 보코더 ${selected + 1}에만 적용돼요. 원래 목소리는 보코더 전체를 잠시 끄고 설정은 보존해요.",
            "Presets affect only vocoder ${selected + 1}. Original Voice bypasses all vocoders without clearing settings."),
            color = muted, style = typography.bodySmall)
        var presetGroup by rememberSaveable(selected) { mutableIntStateOf(0) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            presetGroups.forEachIndexed { i, (ko, en, _) ->
                VoiceAction(language.primary(ko,en), Modifier.weight(1f), accent, i==presetGroup,en) {
                    presetGroup=i
                }
            }
        }
        presetGroups[presetGroup.coerceIn(presetGroups.indices)].third.chunked(3).forEachIndexed { row, items ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items.forEachIndexed { col, scene ->
                    val ko = scene?.title ?: "원래 목소리"
                    val en = scene?.let { studioEnglish(it, ko) } ?: "Original Voice"
                    val chosen = if (scene == null) !voiceOn || fx.bypass else scene == selectedScene
                    val active = canHear && laneOn(selected) && weight(selected) > 0f && scene != null && scene == selectedScene
                    ApprovedTile(ko,en,Modifier.weight(1f),selected=chosen,highlight=accent,
                        state=when {
                            active -> language.primary("적용 중","Active")
                            scene != null && scene == selectedScene -> language.primary("선택됨","Selected")
                            else -> null
                        }, stateColor=if(active) accent else muted,
                        onClick={
                            if (scene == null) toggleVoice(false) else changePreset(scene)
                            setPage(0)
                        },
                        selectionRole=Role.RadioButton) {
                        PresetGlyph(scene, ko, row * 3 + col)
                    }
                }
                repeat(3 - items.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
    }
    }
    if (page == 2) VoicePanelCard {
        Text(language.primary("보코더 믹서", "Vocoder Mixer"), color = voiceAccent, style = typography.titleMedium)
        Text(language.primary("켜둔 보코더끼리의 비중이에요. 아래에서 원래 목소리를 따로 섞어요.",
            "Weights blend enabled vocoders. Use the wet mix below to bring in the original."), style = typography.bodySmall, color = muted)
        for (i in 0..2) {
            val checked = laneOn(i)
            VoiceValue("보코더 ${i+1}${if (checked) "" else " · 꺼짐"}",
                "Vocoder ${i+1}${if (checked) "" else " · Off"}", weight(i), voiceAccents[i]) { setWeight(i, it) }
        }
        HorizontalDivider(color = voiceAccent.copy(alpha = .23f))
        VoiceValue("보컬 변환 비율", "Vocal Wet Mix", fx.wet, voiceAccent) { edit(fx.copy(wet = it)) }
    }
    }
}

@Composable
internal fun VocoderOutputShortcuts(master: MasterSettings, qualityOn: Boolean, masterOn: Boolean,
                                     updateMaster: (MasterSettings) -> Unit, setQuality: (Boolean) -> Unit,
                                     openEq: () -> Unit, openPost: (Int) -> Unit) {
    val language = LocalStudioLanguage.current
    val labels = listOf("EQ" to "EQ", "컴프레서" to "Compressor", "리버브" to "Reverb",
        "딜레이" to "Delay", "디스토션" to "Distortion", "리미터" to "Limiter")
    var dialog by rememberSaveable { mutableIntStateOf(0) }
    val actions: List<() -> Unit> = listOf(openEq, { dialog=1 }, { openPost(0) }, { openPost(3) }, { openPost(4) }, { dialog=2 })
    if (dialog != 0) {
        val compression = dialog == 1
        val title = if (compression) labels[1] else labels[5]
        StudioDialog(onDismissRequest = { dialog=0 }, title = { Text(language.primary(title.first,title.second)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    EffectToggle16("음질 개선", qualityOn, change = setQuality)
                    if (!masterOn || !qualityOn) Text(language.primary("전체 효과와 음질 개선을 켜면 적용돼요.",
                        "Turn on both Master FX and Audio Quality to apply."),
                        style = MaterialTheme.typography.bodySmall)
                    if (compression) {
                        VoiceValue("큰 소리 눌러주기", "Compression Amount", master.compression, voiceAccent) {
                            updateMaster(master.copy(compression=it))
                        }
                    } else EffectToggle16("과한 음량 제한", master.limiter) { updateMaster(master.copy(limiter=it)) }
                }
            }, confirmButton = { TextButton({ dialog=0 }) { Text(language.primary("닫기", "Done")) } })
    }
    VoicePanelCard {
        Text(language.primary("후단 효과 · 전체 출력", "Post FX & Output"),
            style = MaterialTheme.typography.titleMedium, color = voiceAccent)
        labels.chunked(3).forEachIndexed { row, cells ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                cells.forEachIndexed { col, (ko, en) ->
                    val i = row * 3 + col
                    ApprovedTile(ko, en, Modifier.weight(1f), onClick = actions[i]) {
                        PresetGlyph(null, ko, i)
                    }
                }
            }
        }
    }
}


/** Voice landing page: navigation only; never changes DSP or slot state. */
@Composable
internal fun VocalMenu(voiceOn: Boolean, openVocoder: () -> Unit, openEq: () -> Unit,
                       openFx: () -> Unit, openQuality: () -> Unit, openMix: () -> Unit, openMidi: () -> Unit) {
    val language = LocalStudioLanguage.current
    val labels = listOf("멀티 보코더" to "Multi Vocoder", "보컬 EQ" to "Vocal EQ", "음향 효과" to "Effects",
        "음질 개선" to "Audio Quality", "보컬·반주 믹싱" to "Mixing", "MIDI" to "MIDI")
    val tabs = listOf(WorkTab.VOICE, WorkTab.EQ, WorkTab.FX, WorkTab.SOUND, WorkTab.MIX, WorkTab.MIDI)
    val actions = listOf(openVocoder, openEq, openFx, openQuality, openMix, openMidi)
    VoicePanelCard {
        Text(language.primary("보컬 편집", "Voice editing"), style = MaterialTheme.typography.titleSmall, color = voiceAccent)
        labels.chunked(3).forEachIndexed { row, items ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items.forEachIndexed { col, (ko,en) ->
                    val i = row * 3 + col
                    val shape = RoundedCornerShape(10.dp)
                    Column(Modifier.weight(1f).height(if(language==StudioLanguage.BOTH) 100.dp else 88.dp).clip(shape).background(voiceCard)
                        .border(1.dp, voiceAccent.copy(alpha=.19f), shape)
                        .clickable(role=Role.Button, onClick=actions[i]).padding(4.dp),
                        verticalArrangement=Arrangement.Center, horizontalAlignment=Alignment.CenterHorizontally) {
                        StudioGlyph(tabs[i], studioAccent(tabs[i]))
                        Spacer(Modifier.height(4.dp))
                        DualName(ko,en,style=MaterialTheme.typography.labelMedium,lines=2,englishLines=2)
                        if (i == 0) Text(if (voiceOn) "ON" else "OFF", style=MaterialTheme.typography.labelSmall,
                            color=if (voiceOn) voiceAccent else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
