package com.shubab.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

internal enum class WorkTab(val label: String) {
    VOICE("보컬"), EQ("EQ"), SOUND("음질"), BASS("베이스"), BEAT("비트·드럼"), MIX("믹싱"), FX("음향 효과"), SFX("특수효과"), LIBRARY("라이브러리"), TIMELINE("타임라인"), ANALYSIS("곡 분석"), MIDI("MIDI"), SPATIAL("공간감");
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> StudioChoices(options: List<Pair<T,String>>, selected: T, showSelection: Boolean = true, feedback: Pair<String, Boolean>? = null,
    colorful: Boolean = false, choose: (T)->Unit) {
    Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
        options.chunked(3).forEachIndexed { rowIndex, items ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                items.forEachIndexed { index, (value,label) ->
                    val isSelected = showSelection && value == selected
                    val choiceState = if (isSelected) feedback else null
                    val accent = if(colorful) when((rowIndex*3+index)%3) {
                        0 -> Color(0xFF63DCC8)
                        1 -> Color(0xFF9DBFFF)
                        else -> Color(0xFFE7ABF5)
                    } else if (choiceState?.second == true) MaterialTheme.colorScheme.primary else null
                    val selectedLabel=if(colorful && isSelected) LocalStudioLanguage.current.primary("선택됨","Selected") else null
                    ApprovedTile(label,studioEnglish(value,label),Modifier.weight(1f),selected=isSelected,
                        state=selectedLabel ?: choiceState?.first,stateColor=accent ?: MaterialTheme.colorScheme.onSurfaceVariant,
                        onClick={choose(value)},highlight=accent,
                        tintStrength=if(colorful) (if(isSelected) .23f else .08f) else .14f) {
                        if(value is BeatPattern) BeatGlyph(value,studioAccent(WorkTab.BEAT))
                        else PresetGlyph(value,label,rowIndex*3+index)
                    }
                }
                repeat(3-items.size){Spacer(Modifier.weight(1f))}
            }
        }
    }
}

@Composable
internal fun ResetIcon(reset: ()->Unit, label: String = "초기화") {
    IconButton(reset, modifier = Modifier.size(40.dp).semantics { contentDescription = label }) {
        StudioActionGlyph("초기화")
    }
}

@Composable
internal fun FixedTransport(
    title: String, source: AudioData?, position: Int, length: Int, rate: Int, playing: Boolean,
    enabled: Boolean, repeat: Boolean, loopStart: Int?, loopEnd: Int?, original: Boolean, compact: Boolean,
    toggle: ()->Unit, seek: (Int)->Unit, toggleRepeat: ()->Unit, markStart: ()->Unit,
    markEnd: ()->Unit, clearLoop: ()->Unit, compare: (()->Unit)?, stop: ()->Unit, mascot: Boolean=false, working: Boolean=false, bpm: Int=0,
) {
    StudioCompactTransport(title,source,position,length,rate,playing,enabled,repeat,loopStart,loopEnd,
        original,compact,toggle,seek,toggleRepeat,markStart,markEnd,clearLoop,compare,stop,mascot,working,bpm)
}

internal enum class EqTarget(val label: String) { MASTER("전체"), VOCAL("보컬"), BACKING("반주") }


@Composable
internal fun EqGraph(settings: TrackSettings, rate: Int) {
    val accent = MaterialTheme.colorScheme.primary
    val line = MaterialTheme.colorScheme.outlineVariant
    val response = remember(settings,rate) {
        val filter=TrackFilter(rate).also { it.configure(settings) }
        FloatArray(128) { i ->
            val hz=20*Math.pow(minOf(20000.0,rate*.49)/20,i/127.0)
            filter.responseDb(hz).toFloat()
        }
    }
    Canvas(Modifier.fillMaxWidth().height(100.dp).semantics { contentDescription = "이퀄라이저 설정 그래프" }) {
        val middle = size.height/2
        drawLine(line,Offset(0f,middle),Offset(size.width,middle))
        var previous: Offset? = null
        response.forEachIndexed { i, db ->
            val point=Offset(size.width*i/response.lastIndex,middle-db.coerceIn(-18f,18f)/18f*(middle-4.dp.toPx()))
            previous?.let { drawLine(accent,it,point,strokeWidth=2.dp.toPx()) }
            previous=point
        }
    }
}

@Composable
internal fun EasyEq(fx: Fx, track: TrackSettings, update: (TrackSettings)->Unit, change: (Fx)->Unit) {
    Text("주파수 보정 · 원곡에서 악기를 분리하지 않습니다.", style=MaterialTheme.typography.bodySmall)
    var selected by rememberSaveable { mutableStateOf("") }
    StudioChoices(presetsEq.map { it.first to it.first },selected) { name ->
        val values = presetsEq.first { it.first == name }.second
        update(track.copy(eq=eqFrequencies.indices.map { values[it] ?: 0f }))
        selected = name
    }
    // Keep the two outer bands in expert mode and in existing presets.
    for (i in 1..8) ReductionControl16("${eqFrequencies[i]} Hz",track.eq[i],-12f..12f,"dB") { db ->
        update(track.copy(eq=track.eq.toMutableList().also { it[i]=db }))
    }

}

@Composable
internal fun BassPanel(settings: RhythmSettings, expert: Boolean, guide:FollowMap?, message:String, update: (RhythmSettings)->Unit) {
    val p=settings.bass
    fun change(next: BassSettings) = update(settings.copy(bass=next))
    Text("새 베이스 추가 · 원곡의 베이스는 그대로 유지됩니다.", style=MaterialTheme.typography.bodySmall)
    RangeControl("베이스 증폭", p.gainDb, 0f..18f, "dB", { change(p.copy(gainDb=9f)) }) {
        change(p.copy(gainDb=it.roundToInt().toFloat()))
    }
    StudioChoices(BassKind.entries.map { it to it.label },p.kind) { change(p.copy(kind=it,wave=null)) }
    if (p.kind == BassKind.ELECTRIC && p.wave == null && RecordedKit.active != null) {
        Text("일렉 베이스 · 연주 녹음 16음",style=MaterialTheme.typography.bodySmall)
    }
    if (p.kind == BassKind.ACOUSTIC && p.wave == null && RecordedKit.active != null) {
        Text("콘트라베이스 · 피치카토 녹음 14음",style=MaterialTheme.typography.bodySmall)
    }
    FollowSwitch(true,p.mode,guide,message,expert) { change(p.copy(mode=it)) }
    BusPanel(true,p.bus,p.mode==FollowMode.SOURCE || p.mode==FollowMode.KICK,settings.bpm){change(p.copy(bus=it))}
    if(p.kind==BassKind.B808 && p.wave==null){
        EffectToggle16("808 장음 모드",p.long808){change(p.copy(long808=it))}
        Level("지속력",p.sustain){change(p.copy(sustain=it))}
        Level("두께 · 드라이브",p.drive){change(p.copy(drive=it))}
        if(expert){
            Level("감쇠 시간",p.decay){change(p.copy(decay=it))}
            if(p.long808) Level("글라이드",p.glide){change(p.copy(glide=it))}
        }
    }
    if(p.mode!=FollowMode.SOURCE && p.mode!=FollowMode.KICK) StudioChoices(BassPattern.entries.map { it to it.label },p.pattern) { change(p.copy(pattern=it,custom=null)) }
    Level("베이스 강도",p.strength) { change(p.copy(strength=it)) }
    Level("저음 깊이",p.depth) { change(p.copy(depth=it)) }
    Level("타격감",p.punch) { change(p.copy(punch=it)) }
    Level("음색 밝기",p.brightness) { change(p.copy(brightness=it)) }
    if(p.mode==FollowMode.FREE) TempoControl(settings.bpm) { update(settings.copy(bpm=it)) }
    if (expert) {
        StudioChoices(listOf(null to "음색 기본파")+ExternalCarrier.entries.map { it to carrierLabel(it) },p.wave) {
            change(p.copy(wave=it))
        }
        if(p.mode==FollowMode.FREE || p.mode==FollowMode.GRID) {
        Text("베이스 음정 · ${noteName(p.note)}")
        StudioSlider(p.note.toFloat(),{ change(p.copy(note=it.roundToInt())) },valueRange=24f..72f,steps=47)
        }
        Level("배음",p.harmonics) { change(p.copy(harmonics=it)) }
        Level("필터",p.filter) { change(p.copy(filter=it)) }
        Level("음표 길이",p.length) { change(p.copy(length=it)) }
        Level("Attack",p.attack) { change(p.copy(attack=it)) }
        Level("Release",p.release) { change(p.copy(release=it)) }
        if(p.mode!=FollowMode.SOURCE && p.mode!=FollowMode.KICK) StepLane("베이스",p.custom ?: rhythmSteps(p.pattern.mask),16) { change(p.copy(custom=it)) }
    }
}

@Composable
internal fun BeatPanel(settings: RhythmSettings, expert: Boolean, guide:FollowMap?, message:String, playStep:Int = -1, update: (RhythmSettings)->Unit) {
    val p=settings.beat
    fun change(next: BeatSettings) = update(settings.copy(beat=next))
    if (RecordedKit.active != null) {
        val ride = p.pattern.ride
        Text(if (ride) "녹음 드럼 · 킥 / 스네어 / 라이드" else "녹음 드럼 · 킥 / 스네어 / 하이햇")
    }
    RangeControl("드럼 증폭", p.gainDb, 0f..18f, "dB", { change(p.copy(gainDb=12f)) }) {
        change(p.copy(gainDb=it.roundToInt().toFloat()))
    }
    var group by rememberSaveable(p.pattern.name) { mutableStateOf(p.pattern.family()) }
    Text("선택한 리듬 · ${p.pattern.label}  /  ${p.repeatSteps/4}박")
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        BeatPattern.entries.map { it.family() }.distinct().forEach { name ->
            StudioFilterChip(selected=group==name,onClick={ group=name },label={ Text(name) })
        }
    }
    StudioChoices(BeatPattern.entries.filter { it.family()==group }.map { it to it.label },p.pattern) {
        change(p.copy(pattern=it,repeatSteps=if(it.triple) 12 else if(p.pattern.triple) 16 else p.repeatSteps,kickSteps=null,snareSteps=null,hatSteps=null))
    }
    FollowSwitch(false,p.mode,guide,message,expert) { change(p.copy(mode=it)) }
    BusPanel(false,p.bus,p.mode==FollowMode.SOURCE,settings.bpm){change(p.copy(bus=it))}
    Level("비트 강도",p.strength) { change(p.copy(strength=it)) }
    Level("비트 펀치",p.punch) { change(p.copy(punch=it)) }
    Level("비트 선명도",p.clarity) { change(p.copy(clarity=it)) }
    Level("비트 음량",p.volume) { change(p.copy(volume=it)) }
    Level("킥 강도",p.kick) { change(p.copy(kick=it)) }
    Level("스네어 강도",p.snare) { change(p.copy(snare=it)) }
    Level(if (RecordedKit.active != null && (p.pattern.ride)) "라이드 강도" else "하이햇 강도",p.hat) { change(p.copy(hat=it)) }
    if(p.mode!=FollowMode.SOURCE) Level("스윙 강도",p.swing) { change(p.copy(swing=it)) }
    if(p.mode==FollowMode.FREE) TempoControl(settings.bpm) { update(settings.copy(bpm=it)) }
    if (expert && p.mode!=FollowMode.SOURCE) {
        Text("리듬 편집기 / Drum sequencer",style=MaterialTheme.typography.titleMedium)
        Text("한 칸은 16분음표입니다. 누를 때마다 꺼짐 → 약 → 중 → 강으로 바뀝니다.",style=MaterialTheme.typography.bodySmall)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
            listOf(4,8,12,16).forEach { count ->
                StudioFilterChip(selected=p.repeatSteps==count,onClick={change(p.copy(repeatSteps=count))},label={Text("${count/4}박")},modifier=Modifier.weight(1f))
            }
        }
        val laneScroll = rememberScrollState()
        StepLane("킥",p.kickSteps ?: rhythmSteps(p.pattern.kick),p.repeatSteps,playStep,laneScroll) { change(p.copy(kickSteps=it)) }
        StepLane("스네어",p.snareSteps ?: rhythmSteps(p.pattern.snare),p.repeatSteps,playStep,laneScroll) { change(p.copy(snareSteps=it)) }
        StepLane(if (RecordedKit.active != null && p.pattern.ride) "라이드" else "하이햇",p.hatSteps ?: rhythmSteps(p.pattern.hat),p.repeatSteps,playStep,laneScroll) { change(p.copy(hatSteps=it)) }
        var step by rememberSaveable { mutableIntStateOf(0) }
        val visible=step.coerceIn(0,p.repeatSteps-1)
        Text("미세 타이밍 · 스텝 ${visible+1}, ${p.offsetMs[visible]}ms")
        StudioSlider(visible.toFloat(),{ step=it.roundToInt() },valueRange=0f..(p.repeatSteps-1f),steps=p.repeatSteps-2)
        StudioSlider(p.offsetMs[visible].toFloat(),{
            change(p.copy(offsetMs=p.offsetMs.toMutableList().also { offsets -> offsets[visible]=it.roundToInt() }))
        },valueRange=-24f..24f,steps=47)
    }
}

@Composable
private fun TempoControl(bpm: Int, change: (Int)->Unit) {
    Text("템포 · $bpm BPM")
    StudioSlider(bpm.toFloat(),{ change(it.roundToInt()) },valueRange=40f..240f)
}

@Composable
private fun StepLane(title: String, sequence: List<Int>, length: Int, playStep:Int = -1, scroll: androidx.compose.foundation.ScrollState = rememberScrollState(), change: (List<Int>)->Unit) {
    val ink=Color(when(title){"킥"->0xFFF05252;"스네어"->0xFFED903B;"하이햇"->0xFF24CBA0;else->0xFF9564EF})
    val english=when(title){"킥"->"Kick";"스네어"->"Snare";"하이햇"->"Hi-hat";else->"Bass"}
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(8.dp).background(ink,RoundedCornerShape(4.dp)))
        Text("$title · $english",style=MaterialTheme.typography.labelLarge)
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val perRow=16
        Column(Modifier.horizontalScroll(scroll).width(maxOf(maxWidth, 840.dp)), verticalArrangement=Arrangement.spacedBy(6.dp)) {
            (0 until length).chunked(perRow).forEach { row ->
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                    row.chunked(4).forEach { beat ->
                        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                            Text("${beat.first()/4+1}박",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(horizontalArrangement=Arrangement.spacedBy(3.dp)) {
                                beat.forEach { i ->
                                    val intensity=sequence.getOrElse(i){0}.coerceIn(0,3)
                                    val shape=RoundedCornerShape(5.dp)
                                    val isPlaying=playStep>=0 && i==playStep%length
                                    val strength=listOf("꺼짐","약","중","강")[intensity]
                                    Box(Modifier.weight(1f).height(48.dp).clip(shape)
                                        .background(if(intensity==0) MaterialTheme.colorScheme.surfaceContainerHighest else ink.copy(alpha=.18f+.18f*intensity))
                                        .border(1.dp,if(isPlaying) MaterialTheme.colorScheme.onSurface else Color.Transparent,shape)
                                        .clickable(role=Role.Button) { change(sequence.toMutableList().also { it[i]=(intensity+1)%4 }) }
                                        .semantics { contentDescription="$title ${i+1}번째 칸, $strength" }
                                        .padding(4.dp),contentAlignment=Alignment.BottomCenter) {
                                        if(intensity>0) Box(Modifier.fillMaxWidth().fillMaxHeight(intensity/3f).background(ink,RoundedCornerShape(2.dp)))
                                    }
                                }
                            }
                        }
                    }
                    repeat((perRow-row.size)/4){Spacer(Modifier.weight(1f))}
                }
            }
        }
    }
}

internal fun carrierLabel(wave: ExternalCarrier) = when(wave) {
    ExternalCarrier.SAW -> "톱니파"
    ExternalCarrier.PULSE -> "펄스파"
    ExternalCarrier.SINE -> "사인파"
    ExternalCarrier.TRIANGLE -> "삼각파"
    ExternalCarrier.ADDITIVE -> "가산파"
}

@Composable
internal fun EasyVoiceControls(fx: Fx, change: (Fx)->Unit) {
    val p=fx.character
    val voice=fx.conversion
    val enabled=true
    Level("보컬 변환 비율",fx.wet,enabled,{ change(fx.copy(wet=1f)) }) { change(fx.copy(wet=it)) }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
        Text("원래 목소리",style=MaterialTheme.typography.labelSmall)
        Text("완전 변환",style=MaterialTheme.typography.labelSmall)
    }
    Level("변환 강도",voice.strength,enabled, { change(fx.copy(conversion=voice.copy(strength=1f))) }) {
        change(fx.copy(conversion=voice.copy(strength=it)))
    }
    Level("기계적인 느낌",p.mechanical,enabled,{ change(fx.copy(character=p.copy(mechanical=0f))) }) {
        change(fx.copy(character=p.copy(mechanical=it)))
    }
    Level("신시사이저 질감",p.synth,enabled,{ change(fx.copy(character=p.copy(synth=0f))) }) {
        change(fx.copy(character=p.copy(synth=it)))
    }
    Level("부드러움",p.softness,enabled,{ change(fx.copy(character=p.copy(softness=0f))) }) {
        change(fx.copy(character=p.copy(softness=it)))
    }
    Level("음색 밝기",(voice.brightness+1f)*.5f,enabled,{ change(fx.copy(conversion=voice.copy(brightness=0f))) }) {
        val value=it*2f-1f
        change(fx.copy(conversion=voice.copy(brightness=value),character=p.copy(formant=value*.35f)))
    }
    if (voice.engine in listOf(VoiceEngine.CLASSIC,VoiceEngine.EXTERNAL,VoiceEngine.VOCODER_11)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text("멜로디 유지 · 추적",Modifier.weight(1f))
            StudioSwitch(voice.tracking,{ change(fx.copy(conversion=voice.copy(tracking=it),midiPitch=null)) },enabled=enabled)
        }
    } else Text("이 방식은 입력의 음높이 흐름을 사용합니다.",style=MaterialTheme.typography.bodySmall)
}

@Composable
internal fun PostOrderPanel(settings: PostSettings, change:(PostSettings)->Unit) {
    Text("후단 효과 순서",style=MaterialTheme.typography.labelMedium)
    settings.order.forEachIndexed { index, stage ->
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text(stage.title,Modifier.weight(1f))
            TextButton({
                change(settings.copy(order=settings.order.toMutableList().also {
                    it[index]=it[index-1]; it[index-1]=stage
                }))
            },enabled=index>0) { Text("위로") }
        }
    }
}

private fun BeatPattern.family() = when (this) {
    BeatPattern.INDIE, BeatPattern.INDIE_POP, BeatPattern.INDIE_ROCK, BeatPattern.SLOWCORE,
    BeatPattern.SHOEGAZE, BeatPattern.DREAM_POP, BeatPattern.FOLK, BeatPattern.BALLAD -> "인디·포크"
    BeatPattern.ROCK, BeatPattern.ALT, BeatPattern.BRITPOP, BeatPattern.BLUES, BeatPattern.FUNK,
    BeatPattern.SOUL, BeatPattern.RNB, BeatPattern.DISCO -> "록·소울"
    BeatPattern.JAZZ, BeatPattern.BEBOP, BeatPattern.COOL, BeatPattern.SWING, BeatPattern.JAZZ_WALTZ,
    BeatPattern.WALTZ, BeatPattern.CLASSICAL, BeatPattern.MARCH -> "재즈·클래식"
    BeatPattern.BOSSA, BeatPattern.SAMBA, BeatPattern.TANGO, BeatPattern.SALSA -> "라틴"
    BeatPattern.HIPHOP, BeatPattern.TRAP, BeatPattern.DRILL, BeatPattern.BOOM_BAP, BeatPattern.TRIP_HOP -> "힙합"
    BeatPattern.GARAGE, BeatPattern.JERSEY, BeatPattern.BALTIMORE, BeatPattern.BREAKBEAT,
    BeatPattern.HOUSE, BeatPattern.BASS_HOUSE, BeatPattern.TECHNO -> "전자음악"
    else -> "기본"
}

@Composable private fun FollowSwitch(bass:Boolean,mode:FollowMode,guide:FollowMap?,message:String,
    expert:Boolean,choose:(FollowMode)->Unit) {
    val on=mode!=FollowMode.FREE
    val title=if(bass) "원곡 베이스 따라가기" else "원곡 비트 따라가기"
    Surface(color=if(on) Color(0xFF163D57) else Color(0xFF203343),shape=RoundedCornerShape(14.dp)) {
        Column(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=8.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text(title,Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                StudioSwitch(on,{ choose(if(it) FollowMode.SOURCE else FollowMode.FREE) })
            }
            val info=when {
                guide==null -> message
                !on -> if(bass) "켜면 선택한 음색으로 원곡의 저음을 따라가요." else "켜면 원곡의 킥·스네어·하이햇에 맞춰요."
                !guide.available(mode,bass) -> "이 곡에서 뚜렷한 연주를 찾지 못했어요. 따라가기를 끄면 기존 패턴이 들려요."
                mode==FollowMode.SOURCE -> if(bass) "베이스 음표 ${guide.tracks[0].size}개 감지 · 원곡 음정과 길이" else "킥 ${guide.tracks[1].size} · 스네어 ${guide.tracks[2].size} · 하이햇 ${guide.tracks[3].size}회 감지"
                mode==FollowMode.GRID -> "선택한 패턴을 원곡의 박자에 맞춰요."
                mode==FollowMode.CHORD -> "원곡의 코드 근음으로 선택한 패턴을 연주해요."
                else -> "원곡 킥이 울릴 때 베이스를 연주해요."
            }
            Text(info,style=MaterialTheme.typography.bodyMedium)
            if(on && (expert || mode!=FollowMode.SOURCE)) {
                val modes=if(bass) FollowMode.entries.drop(1) else listOf(FollowMode.SOURCE,FollowMode.GRID)
                modes.chunked(2).forEach { pair ->
                    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        pair.forEach { m -> StudioFilterChip(selected=m==mode,onClick={choose(m)},label={Text(m.title)},modifier=Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable private fun BusPanel(bass:Boolean,p:InstrumentFx,source:Boolean,bpm:Int,change:(InstrumentFx)->Unit) {
    val name=if(bass) "베이스" else "드럼"
    var open by rememberSaveable(bass){mutableStateOf(false)}
    Surface(color=Color(0xFF192F40),shape=RoundedCornerShape(14.dp)){
        Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            EffectToggle16("$name 부스터",p.boostOn){change(p.copy(boostOn=it))}
            if(p.boostOn){
                RangeControl("추가 증폭",p.boostDb.toFloat(),0f..12f,"dB",{change(p.copy(boostDb=6))}){
                    change(p.copy(boostDb=it.roundToInt()))
                }
                Text("새 연주가 들리는 동안 원곡을 최대 ${p.boostDb*.5} dB 낮춰요.",style=MaterialTheme.typography.bodySmall)
            }
            if(source){
                RangeControl("$name 타이밍",p.offsetMs.toFloat(),-120f..120f,"ms",{change(p.copy(offsetMs=0))}){
                    change(p.copy(offsetMs=it.roundToInt()))
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                    TextButton({change(p.copy(offsetMs=(p.offsetMs-1).coerceAtLeast(-120)))}){Text("1ms 앞당김")}
                    TextButton({change(p.copy(offsetMs=0))}){Text("원위치")}
                    TextButton({change(p.copy(offsetMs=(p.offsetMs+1).coerceAtMost(120)))}){Text("1ms 늦춤")}
                }
                Level("약한 음 제외",p.sensitivity){change(p.copy(sensitivity=it))}
            }
            StudioOutlinedButton({open=!open},Modifier.fillMaxWidth()){Text("컴프레서 · 에코 · 리버브 "+if(open)"▴" else "▾")}
            if(open) {
                Level("컴프레서",p.compress){change(p.copy(compress=it))}
                Level("에코",p.echo){change(p.copy(echo=it))}
                if(p.echo>0f){
                    Text("에코 간격 · ${(60000*p.echoBeats/bpm.coerceIn(40,240)).roundToInt()} ms")
                    Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){
                        for((f,label) in listOf(.25f to "¼박",.5f to "½박",.75f to "¾박",1f to "1박"))
                            StudioFilterChip(p.echoBeats==f,{change(p.copy(echoBeats=f))},{Text(label)})
                    }
                }
                Level("리버브",p.room){change(p.copy(room=it))}
                TextButton({change(p.copy(compress=0f,echo=0f,room=0f))}){Text("세 효과 끄기")}
            }
        }
    }
}
