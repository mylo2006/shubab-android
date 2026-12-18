package com.shubab.app

import androidx.compose.foundation.layout.*
import kotlinx.coroutines.ensureActive
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.unit.dp

/** The editable settings survive bypass. Playback and export consume the same resolved plan. */
internal data class StudioEffects(
    val enabled: Boolean = false,
    val voice: Boolean = false,
    val post: Boolean = false,
    val eq: Boolean = false,
    val quality: Boolean = false,
    val bass: Boolean = false,
    val beat: Boolean = false,
    val reduceDrums: Boolean = false,
    val reduceBass: Boolean = false,
    val clips: Boolean = false,
) {
    fun selectVoicePreset(fx: Fx, preset: VoiceScene?): Pair<StudioEffects, Fx> =
        if (preset == null) this to fx.copy(bypass=true,scene=null)
        else copy(voice=true) to preset.apply(fx).let { selected ->
            if (selected.voiceLayer?.preset == preset.name) selected.copy(voiceLayer=null) else selected
        }

    fun applyTo(fx: Fx): Fx = fx.copy(
        bypass = fx.bypass || !enabled || !voice,
        post = if (enabled && post) fx.post else PostSettings(),
        vocalFilter = if (enabled && eq) fx.vocalFilter else TrackSettings(),
        backingFilter = if (enabled && eq) fx.backingFilter else TrackSettings(),
        master = (if (enabled && quality) fx.master else MasterSettings())
            .copy(eq = if (enabled && eq) fx.master.eq else TrackSettings()),
        originalBoost = if (enabled) fx.originalBoost else fx.originalBoost.copy(bassOn=false,drumsOn=false),
        clips = if (enabled && clips) fx.clips else emptyList(),
        reduction = fx.reduction.copy(
            drum = if (enabled && reduceDrums) fx.reduction.drum else 0f,
            bass = if (enabled && reduceBass) fx.reduction.bass else 0f,
        ),
        rhythm = fx.rhythm.copy(
            bass = if (enabled && bass) fx.rhythm.bass else fx.rhythm.bass.copy(strength = 0f),
            beat = if (enabled && beat) fx.rhythm.beat else fx.rhythm.beat.copy(strength = 0f),
        ),
    )
}

@Composable
internal fun EffectToggle16(label: String, checked: Boolean, enabled: Boolean = true, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min=48.dp), verticalAlignment=Alignment.CenterVertically) {
        PresetGlyph(null,label,0)
        Spacer(Modifier.width(8.dp))
        StudioLabel(label,Modifier.weight(1f))
        StudioSwitch(checked, change, enabled=enabled)
    }
}

@Composable
internal fun WorkspaceGrid16(tabs: List<WorkTab>, effects: StudioEffects, select: (WorkTab) -> Unit) {
    val labels = screenNames
    val switches = mapOf(WorkTab.VOICE to effects.voice, WorkTab.EQ to effects.eq,
        WorkTab.SPATIAL to effects.post, WorkTab.FX to effects.post,
        WorkTab.SFX to effects.clips, WorkTab.LIBRARY to effects.clips, WorkTab.SOUND to effects.quality, WorkTab.BASS to (effects.bass || effects.reduceBass), WorkTab.BEAT to (effects.beat || effects.reduceDrums))
    Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
        tabs.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                row.forEach { page ->
                    val active = effects.enabled && switches[page] == true
                    val accent = studioAccent(page)
                    ApprovedTile(page.label,labels.getValue(page),Modifier.weight(1f),
                        state=if(page in switches) if(active) "켜짐" else if(switches[page]==true) "우회 중" else "꺼짐" else null,
                        stateColor=if(active) accent else MaterialTheme.colorScheme.onSurfaceVariant,onClick={select(page)}) {
                        StudioGlyph(page,accent)
                    }
                }
                repeat(3-row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
internal fun Mixer16(vocal: AudioData?, backing: AudioData?, vocalName: String?, backingName: String?,
                     fx: Fx, enabled: Boolean, change: (Fx) -> Unit, openVocal: () -> Unit,
                     openBacking: () -> Unit, removeVocal: () -> Unit, removeBacking: () -> Unit,
                     preview: () -> Unit, export: () -> Unit) {
    Card(Modifier.fillMaxWidth(), shape=RoundedCornerShape(16.dp),
        colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            StudioHeading("보컬·반주 음원 합치기")
            Track16("보컬", "Vocal", vocal, vocalName, fx.vocal, fx.stems.vocalMute, fx.stems.vocalSolo,
                enabled, openVocal, removeVocal, { change(fx.copy(vocal=it)) },
                { change(fx.copy(stems=fx.stems.copy(vocalMute=it))) },
                { change(fx.copy(stems=fx.stems.copy(vocalSolo=it))) })
            HorizontalDivider()
            Track16("반주", "Instrumental", backing, backingName, fx.backing, fx.stems.backingMute,
                fx.stems.backingSolo, enabled, openBacking, removeBacking, { change(fx.copy(backing=it)) },
                { change(fx.copy(stems=fx.stems.copy(backingMute=it))) },
                { change(fx.copy(stems=fx.stems.copy(backingSolo=it))) })
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                StudioOutlinedButton(preview,Modifier.weight(1f),enabled=enabled && (vocal != null || backing != null)) { StudioActionLabel("미리 듣기") }
                StudioButton(export,Modifier.weight(1f),enabled=enabled && (vocal != null || backing != null)) { StudioActionLabel("합치기·저장") }
            }
        }
    }
}

@Composable
private fun Track16(title: String, english: String, audio: AudioData?, name: String?, gain: Float,
                    mute: Boolean, solo: Boolean, enabled: Boolean, open: () -> Unit, remove: () -> Unit,
                    gainChange: (Float) -> Unit, muteChange: (Boolean) -> Unit, soloChange: (Boolean) -> Unit) {
    val tint = if (english=="Vocal") Color(0xFFE34D98) else Color(0xFF20BBD4)
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        StudioGlyph(if(english=="Vocal") WorkTab.VOICE else WorkTab.SOUND,tint)
        Column(Modifier.weight(1f)) {
            Text(when(LocalStudioLanguage.current) { StudioLanguage.KO -> title; StudioLanguage.EN -> english; StudioLanguage.BOTH -> "$title · $english" },style=MaterialTheme.typography.labelLarge)
            Text(if(audio==null) "파일 선택" else "${name.orEmpty()} · ${timestamp(audio.frames.toDouble()/audio.sampleRate)}",
                maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.labelSmall)
        }
        TextButton(open,enabled=enabled,contentPadding=PaddingValues(horizontal=4.dp)) {
            Text(LocalStudioLanguage.current.primary(if(audio==null) "열기" else "교체",if(audio==null) "Open" else "Replace"))
        }
        if(audio!=null) TextButton(remove,enabled=enabled,contentPadding=PaddingValues(horizontal=4.dp)) { Text(LocalStudioLanguage.current.primary("제거","Remove")) }
    }
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        StudioSlider(gain,gainChange,Modifier.weight(1f),enabled=enabled && audio!=null)
        Text("${(gain*100).toInt()}%",style=MaterialTheme.typography.labelSmall)
        StemToggle16("M","$title 음소거",mute,enabled && audio!=null) { muteChange(!mute) }
        StemToggle16("S","$title 단독 재생",solo,enabled && audio!=null) { soloChange(!solo) }
    }
}

@Composable
private fun StemToggle16(symbol:String,label:String,selected:Boolean,enabled:Boolean,toggle:()->Unit) {
    StudioFilterChip(selected, toggle, label={ Text(symbol) },enabled=enabled,
        modifier=Modifier.widthIn(min=48.dp).semantics { contentDescription=label })
}

@Composable
internal fun ReductionControl16(label: String, value: Float, range: ClosedFloatingPointRange<Float>,
                               unit: String, update: (Float) -> Unit) {
    val displayed = (value * 100).toInt() / 100f
    Row(verticalAlignment=Alignment.CenterVertically, horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        PresetGlyph(null,label,0)
        StudioLabel(label,Modifier.weight(1f))
        StudioControlValue("$displayed $unit".trim())
    }
    StudioSlider(value, update, valueRange=range)
}

@Composable
internal fun DrumControls16(value: TrackReductionSettings, update: (TrackReductionSettings) -> Unit) {
    Level("킥",value.kick) { update(value.copy(kick=it)) }
    Level("스네어",value.snare) { update(value.copy(snare=it)) }
    Level("하이햇·심벌",value.hat) { update(value.copy(hat=it)) }
    ReductionControl16("효과 시작",value.attackMs,.5f..20f,"ms") { update(value.copy(attackMs=it)) }
    ReductionControl16("지속 감지",value.sustainMs,25f..140f,"ms") { update(value.copy(sustainMs=it)) }
    ReductionControl16("반응 기준",value.threshold,.005f.. .12f,"") { update(value.copy(threshold=it)) }
    ReductionControl16("억제 비율",value.ratio,1f..8f,":1") { update(value.copy(ratio=it)) }
    ReductionControl16("효과 복귀",value.releaseMs,10f..160f,"ms") { update(value.copy(releaseMs=it)) }
    ReductionControl16("대역 Q",value.bandwidth,.6f..3f,"") { update(value.copy(bandwidth=it)) }
}

@Composable
private fun timelinePeaks(audio:AudioData,duration:Double,count:Int):FloatArray =
    androidx.compose.runtime.produceState(FloatArray(count),audio,duration,count) {
        value=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val span=duration*audio.sampleRate
            FloatArray(count) { bin ->
                ensureActive()
                val from=(span*bin/count).toInt().coerceIn(0,audio.frames)
                val to=(span*(bin+1)/count).toInt().coerceIn(from,audio.frames)
                var peak=0f
                for(channel in audio.samples) for(i in from until to) peak=maxOf(peak,kotlin.math.abs(channel[i]))
                peak.coerceIn(0f,1f)
            }
        }
    }.value

@Composable
private fun ClipTimeline16(clips: List<TimelineClip>, selectedId: Long?, select: (Long) -> Unit, vocal: AudioData?, backing: AudioData?, duration: Double, playhead: Double, seek: (Double) -> Unit, stems: StemSwitches, changeStems: (StemSwitches) -> Unit, update: (List<TimelineClip>) -> Unit, beginDrag: () -> Unit, endDrag: () -> Unit) {
    val latest = rememberUpdatedState(clips)
    val latestUpdate = rememberUpdatedState(update)
    val latestBegin = rememberUpdatedState(beginDrag)
    val latestEnd = rememberUpdatedState(endDrag)
    val latestSeek = rememberUpdatedState(seek)
    val latestSelect = rememberUpdatedState(select)
    if (!duration.isFinite() || duration <= 0.0) return
    val zoom = remember { mutableStateOf(1) }
    val scroll = rememberScrollState()
    Column(verticalArrangement=Arrangement.spacedBy(5.dp)) {
        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            for (factor in listOf(1,2,4,8)) StudioFilterChip(selected=zoom.value==factor, onClick={ zoom.value=factor }, label={ Text("${factor}×") })
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
          val labelWidth = 92.dp
          val trackWidthDp = (maxWidth-labelWidth-8.dp).coerceAtLeast(80.dp)*zoom.value
          Column(Modifier.horizontalScroll(scroll).width(labelWidth+8.dp+trackWidthDp), verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Text("타임라인 / Timeline · ${timestamp(playhead.coerceIn(0.0, duration))}", style=MaterialTheme.typography.labelSmall)
        val divisions = 4 * zoom.value
        val tickColor = MaterialTheme.colorScheme.onSurfaceVariant
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
        Spacer(Modifier.width(labelWidth))
        BoxWithConstraints(Modifier.width(trackWidthDp).height(32.dp).pointerInput(duration) {
            detectTapGestures { latestSeek.value((it.x / size.width.coerceAtLeast(1)).coerceIn(0f,1f)*duration) }
        }) {
            Canvas(Modifier.fillMaxWidth().height(10.dp)) {
                for (i in 0..divisions) {
                    val x = (size.width * i / divisions).coerceIn(0f, (size.width-1f).coerceAtLeast(0f))
                    drawLine(tickColor, androidx.compose.ui.geometry.Offset(x, 0f), androidx.compose.ui.geometry.Offset(x, size.height), strokeWidth=1f)
                }
            }
            for (i in 0 until divisions) {
                Text(timestamp(duration*i/divisions), Modifier.offset(x=maxWidth*i/divisions, y=11.dp).width(maxWidth/divisions), style=MaterialTheme.typography.labelSmall, maxLines=1, overflow=TextOverflow.Clip)
            }
        }
        }
        Text("시간 눈금 터치: 재생 위치 이동 / Tap ruler to seek", style=MaterialTheme.typography.labelSmall)
        Text("클립 이동 · 오른쪽 끝으로 길이 조절 / Drag clip or right edge", style=MaterialTheme.typography.labelSmall)
        for ((label, audio) in listOf("보컬 / Vocal" to vocal, "반주 / Backing" to backing)) {
            if (audio == null || audio.frames == 0) continue
            val peaks = timelinePeaks(audio,duration,2048)
            val isVocal = label.startsWith("보컬")
            val muted = if (isVocal) stems.vocalMute else stems.backingMute
            val solo = if (isVocal) stems.vocalSolo else stems.backingSolo
            val audible = !muted && (solo || !(if (isVocal) stems.backingSolo else stems.vocalSolo))
            Row(verticalAlignment=Alignment.CenterVertically, horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                Text(label, Modifier.weight(1f), style=MaterialTheme.typography.labelSmall)
                StemToggle16("M", "$label 음소거", muted, true) {
                    changeStems(if (isVocal) stems.copy(vocalMute=!muted) else stems.copy(backingMute=!muted))
                }
                StemToggle16("S", "$label 단독 재생", solo, true) {
                    changeStems(if (isVocal) stems.copy(vocalSolo=!solo) else stems.copy(backingSolo=!solo))
                }
            }
            val trackColor = if (label.startsWith("보컬")) Color(0xFF24CBA0) else Color(0xFF398EFF)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
            Spacer(Modifier.width(labelWidth))
            Canvas(Modifier.width(trackWidthDp).height(42.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(5.dp)).pointerInput(duration) {
                detectTapGestures { latestSeek.value((it.x / size.width.coerceAtLeast(1)).coerceIn(0f,1f)*duration) }
            }) {
                for (i in peaks.indices) {
                    val x = i.toFloat()/peaks.size*size.width
                    val h = peaks[i]*size.height*.46f
                    drawLine(trackColor.copy(alpha=if (audible) 1f else .25f), androidx.compose.ui.geometry.Offset(x,size.height/2-h), androidx.compose.ui.geometry.Offset(x,size.height/2+h), strokeWidth=1f)
                }
                val x = (playhead/duration).coerceIn(0.0,1.0).toFloat()*size.width
                drawLine(Color.White, androidx.compose.ui.geometry.Offset(x,0f), androidx.compose.ui.geometry.Offset(x,size.height), strokeWidth=2f)
            }
        }
        }
        for (clip in clips) androidx.compose.runtime.key(clip.id) {
            val peaks = timelinePeaks(clip.audio,clip.audio.frames.toDouble()/clip.audio.sampleRate,256)
            val start = (clip.start / duration).coerceIn(0.0, 1.0).toFloat()
            val length = (clip.duration / duration).coerceIn(0.0, (1f-start).toDouble()).toFloat()
            val soundId = clip.source?.removePrefix("shubab-sfx:")?.removePrefix("field-").orEmpty()
            val accent = soundAccent(soundId)
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Row(Modifier.width(labelWidth),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                    if(clip.source?.startsWith("shubab-sfx:")==true) SoundLibraryGlyph(soundId)
                    else StudioGlyph(WorkTab.SFX,accent)
                    Column(Modifier.weight(1f)) {
                        Text(clip.name.substringBefore(" / ").removePrefix("합성 "),style=MaterialTheme.typography.labelMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
                        Text(clip.name.substringAfter(" / ","").removePrefix("Synth "),style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant,maxLines=2,overflow=TextOverflow.Ellipsis)
                    }
                }
                BoxWithConstraints(Modifier.width(trackWidthDp).height(32.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(5.dp))) {
                val trackWidth = constraints.maxWidth.coerceAtLeast(1)
                if (length > 0f) Box(Modifier.offset(x=maxWidth*start).width(maxWidth*length).fillMaxHeight()
                    .pointerInput(clip.id, duration, trackWidth) {
                        var position = 0.0
                        var trim = false
                        var trimLeft = false
                        var initialOffset = 0.0
                        var initialStart = 0.0
                        var initialSpan = 0.0
                        var dragSeconds = 0.0
                        var span = 0.0
                        detectHorizontalDragGestures(onDragEnd = { latestEnd.value() }, onDragCancel = { latestEnd.value() }, onDragStart = {
                            latestBegin.value()
                            latestSelect.value(clip.id)
                            val current = latest.value.firstOrNull { it.id == clip.id }
                            position = current?.start ?: 0.0
                            span = current?.duration ?: 0.0
                            trim = it.x >= size.width * .75f
                            trimLeft = it.x <= size.width * .25f
                            initialOffset = current?.sourceOffset ?: 0.0
                            initialStart = position
                            initialSpan = span
                            dragSeconds = 0.0
                        }) { change, delta ->
                            change.consume()
                            val current = latest.value.firstOrNull { it.id == clip.id }
                            if (current != null) {
                                if (trimLeft) {
                                    dragSeconds += delta.toDouble()/trackWidth*duration
                                    val lower = -minOf(initialStart, initialOffset/current.speed)
                                    val upper = (initialSpan-.01).coerceAtLeast(0.0)
                                    val shift = (kotlin.math.round(dragSeconds*10)/10).coerceIn(lower,upper)
                                    latestUpdate.value(latest.value.map { if (it.id == clip.id) it.copy(start=initialStart+shift, duration=initialSpan-shift, sourceOffset=initialOffset+shift*current.speed) else it })
                                } else if (trim) {
                                    val maxSpan = (duration-current.start).coerceAtLeast(0.0)
                                    val sourceSpan = current.audio.frames.toDouble()/current.audio.sampleRate
                                    val limit = if (current.loop) maxSpan else minOf(maxSpan, ((sourceSpan-current.sourceOffset)/current.speed).coerceAtLeast(0.0))
                                    span = (span + delta.toDouble()/trackWidth*duration).coerceIn(minOf(.01,limit),limit)
                                    latestUpdate.value(latest.value.map { if (it.id == clip.id) it.copy(duration=(kotlin.math.round(span*10)/10).coerceIn(minOf(.01,limit),limit)) else it })
                                } else {
                                position = (position + delta.toDouble() / trackWidth * duration)
                                    .coerceIn(0.0, (duration-current.duration).coerceAtLeast(0.0))
                                latestUpdate.value(latest.value.map { if (it.id == clip.id) it.copy(start=(kotlin.math.round(position*10)/10).coerceIn(0.0,(duration-current.duration).coerceAtLeast(0.0))) else it })
                                }
                            }
                        }
                    }
                    .background(accent.copy(alpha=if (clip.enabled) .85f else .25f), RoundedCornerShape(5.dp))
                    .border(if (selectedId == clip.id) 2.dp else 0.dp, if (selectedId == clip.id) Color.White else Color.Transparent, RoundedCornerShape(5.dp))
                    .clickable { select(clip.id) }) {
                    Canvas(Modifier.fillMaxSize()) {
                        val sourceSeconds = clip.audio.frames.toDouble()/clip.audio.sampleRate
                        if (sourceSeconds > 0 && size.width > 0) {
                            val bars = size.width.toInt().coerceIn(1,1024)
                            for (i in 0 until bars) {
                                val t = i.toDouble()/bars*clip.duration
                                val fraction = if (clip.loop) ((t*clip.speed+clip.sourceOffset) % sourceSeconds)/sourceSeconds else (t*clip.speed+clip.sourceOffset)/sourceSeconds
                                val peak = peaks[(fraction*255).toInt().coerceIn(0,255)]
                                val x = i.toFloat()/bars*size.width
                                val h = peak*size.height*.44f
                                drawLine(Color.White.copy(alpha=.7f), androidx.compose.ui.geometry.Offset(x,size.height/2-h), androidx.compose.ui.geometry.Offset(x,size.height/2+h), strokeWidth=1f)
                            }
                        }
                    }
                    Box(Modifier.align(Alignment.CenterStart).fillMaxHeight().width(3.dp).background(Color.White.copy(alpha=.8f)))
                    Box(Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(3.dp).background(Color.White.copy(alpha=.8f)))
                }
                Box(Modifier.offset(x=maxWidth*(playhead/duration).coerceIn(0.0, .995).toFloat()).width(2.dp).fillMaxHeight().background(Color.White))
            }
            }
        }
          }
        }
    }
}

@Composable
internal fun ClipList16(clips: List<TimelineClip>, vocal: AudioData?, backing: AudioData?, duration: Double, playhead: Double, seek: (Double) -> Unit, stems: StemSwitches, changeStems: (StemSwitches) -> Unit, allocateId: () -> Long, beginDrag: () -> Unit, endDrag: () -> Unit, update: (List<TimelineClip>) -> Unit) {
    StudioLabel("삽입된 효과음 ${clips.size}개 / ${clips.size} inserted clips")
    if (clips.isEmpty()) StudioLabel("효과음을 선택해 현재 위치에 삽입하세요 / Select a sound and insert at playhead")
    val selection = remember { mutableStateOf<Long?>(null) }
    val selectedId = selection.value?.takeIf { id -> clips.any { it.id == id } }
    val active=clips.firstOrNull { it.id==selectedId }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        TextButton({ selection.value=null },Modifier.weight(1f),contentPadding=PaddingValues(0.dp)) { Text("선택 해제") }
        TextButton({
            active?.let { clip ->
                val (left,right)=clip.splitAt(playhead-clip.start,allocateId())
                update(clips.flatMap { if(it.id==clip.id) listOf(left,right) else listOf(it) })
                selection.value=right.id
            }
        },Modifier.weight(1f),enabled=active!=null && active.canSplitAt(playhead-active.start),contentPadding=PaddingValues(0.dp)) { Text("분할") }
        TextButton({
            active?.let { clip ->
                val copy=clip.copy(id=allocateId(),start=minOf(clip.start+clip.duration,(duration-clip.duration).coerceAtLeast(0.0)))
                update(clips+copy); selection.value=copy.id
            }
        },Modifier.weight(1f),enabled=active!=null && active.duration in .001..duration,contentPadding=PaddingValues(0.dp)) { Text("복제") }
        TextButton({ update(clips.filterNot { it.id==selectedId }); selection.value=null },
            Modifier.weight(1f),enabled=active!=null,contentPadding=PaddingValues(0.dp)) { Text("삭제") }
    }
    ClipTimeline16(clips, selectedId, { selection.value = it }, vocal, backing, duration, playhead, seek, stems, changeStems, update, beginDrag, endDrag)

    for (clip in clips.filter { it.id == selectedId }) androidx.compose.runtime.key(clip.id) {
        fun edit(value: TimelineClip) = update(clips.map { if (it.id == value.id) value else it })
        Card(colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surfaceContainerHigh),
            shape=RoundedCornerShape(14.dp), modifier=Modifier.fillMaxWidth()) {
          Column(Modifier.padding(12.dp), verticalArrangement=Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically, horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                StudioGlyph(WorkTab.SFX,studioAccent(WorkTab.SFX))
                Column(Modifier.weight(1f)) {
                    Text(clip.name,style=MaterialTheme.typography.titleSmall)
                    Text("${timestamp(clip.start)} · ${timestamp(clip.duration)}",style=MaterialTheme.typography.labelSmall)
                }
                StudioSwitch(clip.enabled,{ edit(clip.copy(enabled=it)) })
            }
            if (selectedId == clip.id) Text("선택됨 / Selected", color=studioAccent(WorkTab.SFX), style=MaterialTheme.typography.labelSmall)
            @Composable fun Details() {
            val end = duration.toFloat().coerceAtLeast(.01f)
            val remaining = (duration - clip.start).toFloat().coerceAtLeast(0f)
            ReductionControl16("삽입 위치",clip.start.toFloat().coerceIn(0f,end),0f..end,"초") {
                edit(clip.copy(start=it.toDouble(), duration=clip.duration.coerceAtMost((duration-it).coerceAtLeast(0.0))))
            }
            ReductionControl16("길이",clip.duration.toFloat().coerceIn(0f,remaining),0f..remaining.coerceAtLeast(.001f),"초") {
                edit(clip.copy(duration=it.coerceAtMost(remaining).toDouble()))
            }
            Level("음량",clip.gain) { edit(clip.copy(gain=it)) }
            ReductionControl16("좌우 위치",clip.pan,-1f..1f,"") { edit(clip.copy(pan=it)) }
            ReductionControl16("페이드 인",clip.fadeIn.toFloat(),0f..5f,"초") { edit(clip.copy(fadeIn=it.toDouble())) }
            ReductionControl16("페이드 아웃",clip.fadeOut.toFloat(),0f..5f,"초") { edit(clip.copy(fadeOut=it.toDouble())) }
            ReductionControl16("속도 / Speed",clip.speed.toFloat(),.5f..2f,"×") { edit(clip.copy(speed=it.toDouble())) }
            ReductionControl16("음높이 / Pitch",clip.semitones.toFloat(),-12f..12f,"st") { edit(clip.copy(semitones=it.toDouble())) }
            EffectToggle16("반복 재생",clip.loop) { edit(clip.copy(loop=it)) }
            }
            Details()

          }
        }
    }
}
