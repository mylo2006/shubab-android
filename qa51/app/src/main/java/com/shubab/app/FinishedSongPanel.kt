package com.shubab.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

private val deckBlue = Color(0xFF183A59)
private val deckBlueLine = Color(0xFF6CAFFF)
private val deckIdle = Color(0xFF192B39)
private val deckIdleLine = Color(0xFF344B5D)
private val deckMuted = Color(0xFFB2C1CF)
private val deckAmber = Color(0xFFFFCC8C)

internal enum class StemBoostState(val ready: Boolean = false) {
    IDLE, ANALYZING, FAILED, ESTIMATED(true), IMPORTED(true)
}

internal enum class FinishControl(
    val title: GuideLine, val hint: GuideLine, val glyph: String,
    val initial: Float, val stemLane: Boolean? = null,
) {
    BASS(GuideLine("베이스 높이기","Bass Boost"),
        GuideLine("원곡의 베이스만 키워요. 새 음표를 넣지 않아요.","Turns up the original bass without adding new notes."),
        "저음 강화",8f,true),
    BEAT(GuideLine("비트 높이기","Beat Punch"),
        GuideLine("원곡의 드럼만 키워요. 새 타격음을 넣지 않아요.","Turns up the original drums without adding new hits."),
        "비트 펀치",7f,false),
    REVERB(GuideLine("리버브","Reverb"),
        GuideLine("소리가 끝난 뒤 공간에 울림을 남겨요.","Adds a room-like tail after the sound."),
        "리버브",.16f),
    ESS(GuideLine("치찰음 줄이기","De-Esser"),
        GuideLine("‘ㅅ·ㅆ’처럼 순간적으로 따가운 고음을 눌러요.","Softens sharp highs like s sounds."),
        "하이햇 선명도",.35f),
    HARSH(GuideLine("쇳소리 줄이기","De-Harsh"),
        GuideLine("금속처럼 찡하게 들리는 중고음을 눌러요.","Softens the sharp upper mids that can sound metallic."),
        "킥 타격감",.35f),
    WIDTH(GuideLine("좌우 넓히기","Stereo Width"),
        GuideLine("소리를 옆으로 펼쳐요. 100%가 원래 폭이고, 모노는 넓어지지 않아요.","Broadens stereo. 100% is original width; mono cannot be widened."),
        "공간감",.55f),
    MUD(GuideLine("먹먹함 걷기","De-Mud"),
        GuideLine("답답하게 들리는 낮은 중간음을 덜어내요.","Reduces low mids when the mix sounds muffled."),
        "먹먹함 제거",.25f),
    PEAK(GuideLine("튀는 음량 줄이기","Peak Tamer"),
        GuideLine("갑자기 커지는 부분을 눌러요. 힘이 빠지면 세기를 낮춰요.","Tames loud passages. Back off if the song loses energy."),
        "큰 소리 눌러주기",.2f);

    val accent: Color get() = when(this) {
        BASS -> Color(0xFFB392FF)
        BEAT -> Color(0xFF57E1BE)
        REVERB -> Color(0xFFA58CFF)
        ESS -> Color(0xFFFFD867)
        HARSH -> Color(0xFFFF8F96)
        WIDTH -> Color(0xFFFFD86B)
        MUD -> Color(0xFF66DAE7)
        PEAK -> Color(0xFFFFB36E)
    }

    fun active(master: MasterSettings, post: PostSettings, boost: OriginalBoostSettings): Boolean = when (this) {
        BASS, BEAT -> boost.enabled(requireNotNull(stemLane))
        ESS -> master.deEss > 0f
        HARSH -> master.deHarsh > 0f
        MUD -> master.mud > 0f
        PEAK -> master.compression > 0f
        WIDTH -> master.width != .5f
        REVERB -> post.reverbOn
    }

    fun value(master: MasterSettings, post: PostSettings, boost: OriginalBoostSettings): Float = when (this) {
        BASS, BEAT -> boost.db(requireNotNull(stemLane))
        ESS -> master.deEss
        HARSH -> master.deHarsh
        MUD -> master.mud
        PEAK -> master.compression
        WIDTH -> master.width
        REVERB -> post.reverb
    }

    fun shown(value: Float): String = when {
        stemLane != null -> {
            val tenth = (value * 10f).roundToInt()
            if (tenth % 10 == 0) "+${tenth/10} dB" else "+${tenth/10}.${tenth%10} dB"
        }
        this == WIDTH -> "${(value*200f).roundToInt()}%"
        else -> "${(value*100f).roundToInt()}%"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FinishedSongPanel(
    master: MasterSettings, post: PostSettings,
    overallOn: Boolean, qualityOn: Boolean, postOn: Boolean,
    reverbTarget: String, reverbHasTarget: Boolean,
    boost: OriginalBoostSettings, stemAvailable: Boolean, bassState: StemBoostState, drumState: StemBoostState,
    canImportStem: Boolean, bassOverride: Boolean, drumOverride: Boolean,
    changeBoost: (OriginalBoostSettings) -> Unit,
    importStem: (Boolean) -> Unit, clearStem: (Boolean) -> Unit,
    openGuide: () -> Unit, openFx: () -> Unit, enableOverall: () -> Unit,
    songSpeed: Float, updateSpeed: (Float) -> Unit,
    updateMaster: (MasterSettings, Boolean) -> Unit,
    updateReverb: (PostSettings, Boolean) -> Unit,
) {
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val lang = LocalStudioLanguage.current
    fun l(line: GuideLine) = lang.primary(line.ko,line.en)
    fun stemState(bass: Boolean) = if (bass) bassState else drumState
    fun isLive(control: FinishControl): Boolean =
        control.active(master,post,boost) && overallOn && when {
            control == FinishControl.REVERB -> postOn && reverbHasTarget && post.wet > 0f && post.reverb > 0f
            control.stemLane != null -> stemState(control.stemLane).ready && boost.db(control.stemLane) > 0f
            else -> qualityOn
        }

    Column(Modifier.fillMaxWidth().padding(vertical=4.dp),verticalArrangement=Arrangement.spacedBy(7.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(lang.primary("완성곡 다듬기","Polish a Song"),style=MaterialTheme.typography.titleMedium)
                lang.secondary("Polish a Song")?.let { Text(it,style=MaterialTheme.typography.labelSmall,color=deckMuted) }
            }
            if (!overallOn) TextButton(enableOverall) { Text(lang.primary("전체 켜기","Enable effects"),color=deckAmber) }
            else {
                val count = FinishControl.entries.count(::isLive)
                if (count > 0) Text(lang.primary("${count}개 적용","${count} active"),color=deckBlueLine,
                    style=MaterialTheme.typography.labelMedium)
            }
        }

        FinishControl.entries.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(7.dp)) {
                row.forEach { control ->
                    val configured = control.active(master,post,boost)
                    val live = isLive(control)
                    val state = when {
                        control.stemLane!=null && !stemAvailable -> lang.primary("원곡 필요","Source needed")
                        live -> lang.primary("적용 중","Active")
                        configured && control.stemLane != null && stemState(control.stemLane)==StemBoostState.ANALYZING ->
                            lang.primary("분석 중","Analyzing")
                        configured -> lang.primary("미적용","Inactive")
                        else -> lang.primary("꺼짐","Off")
                    }
                    DeckCard(Modifier.weight(1f),control.title,control.glyph,state,live,
                        configured && !live,accent=control.accent) {
                        selected = control.name
                    }
                }
                if (row.size < 3) DeckCard(Modifier.weight(1f),GuideLine("사용법","Guide"),"도움말",null,false,false,click=openGuide)
            }
        }

        Surface(color=deckIdle,shape=RoundedCornerShape(13.dp)) {
            Column(Modifier.padding(horizontal=8.dp,vertical=4.dp)) {
                Text(lang.primary("곡 재생 속도","Song Speed"),
                    Modifier.padding(start=5.dp,top=2.dp),style=MaterialTheme.typography.labelMedium,color=deckMuted)
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                    listOf(.85f to GuideLine("느리게","Slower"),1f to GuideLine("원래 속도","Original"),1.15f to GuideLine("빠르게","Faster"))
                        .forEach { (speed,title) ->
                            val chosen=kotlin.math.abs(songSpeed-speed)<.001f
                            StudioFilterChip(selected=chosen,onClick={ updateSpeed(speed) },modifier=Modifier.weight(1f),
                                colors=FilterChipDefaults.filterChipColors(selectedContainerColor=deckBlue,selectedLabelColor=Color.White),
                                label={
                                    Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally) {
                                        Text(l(title),maxLines=1,style=MaterialTheme.typography.labelMedium)
                                        Text("${speed}×",style=MaterialTheme.typography.labelSmall,color=if(chosen) deckBlueLine else deckMuted)
                                    }
                                })
                        }
                }
            }
        }
    }

    FinishControl.entries.firstOrNull { it.name == selected }?.let { control ->
        val configured=control.active(master,post,boost)
        val lane=control.stemLane
        val gate=when {
            lane != null -> true
            control==FinishControl.REVERB -> postOn
            else -> qualityOn
        }
        val value=control.value(master,post,boost)
        fun set(value: Float, arm: Boolean) {
            when(control) {
                FinishControl.BASS, FinishControl.BEAT -> changeBoost(boost.change(requireNotNull(lane),arm,value))
                FinishControl.ESS -> updateMaster(master.copy(deEss=value),arm)
                FinishControl.HARSH -> updateMaster(master.copy(deHarsh=value),arm)
                FinishControl.MUD -> updateMaster(master.copy(mud=value),arm)
                FinishControl.PEAK -> updateMaster(master.copy(compression=value),arm)
                FinishControl.WIDTH -> updateMaster(master.copy(width=value),arm)
                FinishControl.REVERB -> updateReverb(post.copy(reverb=value,reverbOn=arm),arm)
            }
        }
        ModalBottomSheet(onDismissRequest={ selected=null },sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true),
            containerColor=Color(0xFF182C3D)) {
            androidx.compose.runtime.CompositionLocalProvider(LocalControlAccent provides control.accent) {
            Column(Modifier.fillMaxWidth().heightIn(max=374.dp).verticalScroll(rememberScrollState())
                .padding(start=22.dp,end=22.dp,bottom=22.dp),verticalArrangement=Arrangement.spacedBy(9.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    PresetGlyph(null,control.glyph,control.ordinal)
                    Column(Modifier.weight(1f)) {
                        Text(l(control.title),style=MaterialTheme.typography.titleMedium)
                        lang.secondary(control.title.en)?.let { Text(it,style=MaterialTheme.typography.labelSmall,color=deckMuted) }
                    }
                    StudioSwitch(configured && gate && (lane==null || stemAvailable),{ on ->
                        if (lane != null) {
                            changeBoost(boost.change(lane,on))
                        } else if (on) {
                            set(if(configured) value else control.initial,true)
                        } else {
                            set(when(control) { FinishControl.WIDTH -> .5f; FinishControl.REVERB -> value; else -> 0f },false)
                        }
                    },enabled=lane==null || stemAvailable)
                }
                Text(l(control.hint),style=MaterialTheme.typography.bodySmall,color=deckMuted)
                if (!overallOn) Text(lang.primary("전체 효과가 꺼져 있어요. 값만 바뀌어요.","Master is off. Changes are saved but not heard."),
                    color=deckAmber,style=MaterialTheme.typography.bodySmall)
                if (lane != null) {
                    val state = stemState(lane)
                    val note = when {
                        !stemAvailable -> GuideLine("완성곡이나 반주를 먼저 열어 주세요.","Open a complete song or backing track first.")
                        state == StemBoostState.IMPORTED -> GuideLine("직접 불러온 스템을 사용 중이에요.","Using your imported stem.")
                        state == StemBoostState.ESTIMATED -> GuideLine("원곡에서 추정한 스템이에요. 다른 악기 소리가 조금 섞일 수 있어요.","An estimated stem; other instruments may bleed through.")
                        state == StemBoostState.ANALYZING -> GuideLine("원곡에서 해당 악기를 분석 중이에요.","Analyzing this instrument in the original.")
                        state == StemBoostState.FAILED -> GuideLine("원곡에서 분리하지 못했어요. 개별 스템을 불러올 수 있어요.","Couldn't isolate this part. You can import its stem.")
                        else -> GuideLine("켜면 원곡에서 해당 악기를 추정해요.","Turn on to estimate this instrument from the original.")
                    }
                    Text(l(note),style=MaterialTheme.typography.bodySmall,color=deckMuted)
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        TextButton({ importStem(lane) },enabled=canImportStem) { Text(lang.primary("스템 열기","Open stem")) }
                        if (if (lane) bassOverride else drumOverride) TextButton({ clearStem(lane) },enabled=canImportStem) {
                            Text(lang.primary("자동 분석","Use auto analysis"))
                        }
                    }
                    Text(lang.primary("직접 열 땐 원곡과 시작점·길이가 같은 파일을 골라 주세요.",
                        "Imported stems must have the same start and duration as the song."),style=MaterialTheme.typography.labelSmall,color=deckMuted)
                }
                if (control == FinishControl.REVERB) {
                    Text(lang.primary("적용 대상","Target")+" · "+reverbTarget,style=MaterialTheme.typography.bodySmall)
                    if (!reverbHasTarget || post.wet == 0f) TextButton({ selected=null; openFx() }) {
                        Text(lang.primary("음향 효과에서 대상·비율 확인","Check FX target and mix"))
                    }
                }
                val display = if (control==FinishControl.REVERB && !configured) 0f else value
                val range = when {
                    lane != null -> 0f..12f
                    control==FinishControl.WIDTH -> 0.5f..0.8f
                    else -> 0f..1f
                }
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Text(lang.primary("세기","Amount"),Modifier.weight(1f),style=MaterialTheme.typography.labelMedium)
                    StudioControlValue(if(lane!=null && !stemAvailable) "—" else control.shown(display))
                }
                StudioSlider(display,{ amount ->
                    set(amount,if(lane != null) configured else if(control==FinishControl.WIDTH) amount>.5f else amount>0f)
                },enabled=lane==null || stemAvailable,valueRange=range)
                TextButton({ selected=null },Modifier.align(Alignment.End)) { Text(lang.primary("닫기","Done")) }
            }
            }
        }
    }
}

@Composable
private fun DeckCard(
    modifier: Modifier,title: GuideLine,glyph: String,state: String?,
    live: Boolean,bypassed: Boolean,accent:Color=deckBlueLine,click: () -> Unit,
) {
    ApprovedTile(title.ko,title.en,modifier,selected=live,state=state,
        stateColor=when { live -> accent; bypassed -> deckAmber; else -> deckMuted },
        onClick=click,highlight=accent,tintStrength=if(live) .22f else .075f) {
        if (glyph=="도움말") {
            Surface(modifier=Modifier.size(32.dp),shape=StudioControlShape,color=deckBlue) {
                Box(contentAlignment=Alignment.Center) {
                    Text("?",style=MaterialTheme.typography.titleMedium,color=deckBlueLine)
                }
            }
        } else PresetGlyph(null,glyph,0)
    }
}
