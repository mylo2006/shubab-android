package com.shubab.app

import android.app.ActivityManager
import android.app.Activity
import android.content.Intent
import android.os.Build
import android.provider.DocumentsContract
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import androidx.core.view.WindowCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect
import java.util.Locale
import kotlin.math.*

class MainActivity : ComponentActivity() {
    private lateinit var player: AudioPlayer
    @Suppress("DEPRECATION")
    private val releaseTitle by lazy { "SHUBAB " + (packageManager.getPackageInfo(packageName, 0).versionName ?: "") }
    private lateinit var midiPlayer: AudioPlayer
    private val exportStorage by lazy { ExportStorage(this) }
    private var exportFolder by mutableStateOf<Uri?>(null)
    private var savedExport by mutableStateOf<SavedExport?>(null)
    private var importedMidi by mutableStateOf<List<MelodyNote>?>(null)
    private var importedMidiName by mutableStateOf("MIDI")
    private var analysisName by mutableStateOf("Audio")
    private var pendingScore: ScoreExport? = null
    private var savedScoreUri by mutableStateOf<Uri?>(null)
    private var vocal by mutableStateOf<AudioData?>(null)
    private var backing by mutableStateOf<AudioData?>(null)
    private var vocalUri: Uri? = null
    private var backingUri: Uri? = null
    private val soundPreferences by lazy { getSharedPreferences("studio-sound-library", MODE_PRIVATE) }
    private val projects by lazy { getSharedPreferences("studio16-project",MODE_PRIVATE) }
    private var vocalName by mutableStateOf<String?>(null)
    private var backingName by mutableStateOf<String?>(null)
    private var libraryDraft by mutableStateOf<TimelineClip?>(null)
    private var nextClipId = 1L
    private var splitInput by mutableStateOf<SplitInput?>(null)
    private data class SplitInput(val uri: Uri, val name: String, val bytes: Long?, val seconds: Double?)
    private var splitResult by mutableStateOf<SavedStems?>(null)
    private var splitting by mutableStateOf(false)
    private var originalMix by mutableStateOf<AudioData?>(null)
    private var language by mutableStateOf(StudioLanguage.BOTH)
    private var mixTitle = "Audio"
    private val stemStorage by lazy { StemStorage(this) }
    private var savedStems by mutableStateOf<SavedStems?>(null)
    private var stemFolder by mutableStateOf<Uri?>(null)
    private data class PendingExport(val vocal: AudioData, val backing: AudioData?, val fx: Fx,
                                     val spec: ExportSpec, val peak: Float, val gain: Float)
    private data class ExportRequest(val vocal: AudioData, val backing: AudioData?, val fx: Fx,
                                     val spec: ExportSpec, val name: String, val folder: Uri?)
    private data class ExportNotice(val title: String, val stage: String, val reason: String, val solution: String)
    private var pendingExport: PendingExport? = null
    private var exportNotice by mutableStateOf<ExportNotice?>(null)
    private var peakRetry by mutableStateOf<ExportRequest?>(null)
    private fun closeExportNotice() { exportNotice=null; peakRetry=null }

    private fun reportExportFailure(stage: String, reason: String, retry: ExportRequest? = null) {
        val detail = reason.ifBlank { "알 수 없는 저장 오류" }
        val gainPath = "직접 조절: 상단 전문가 → 음질(Audio Quality) → 화면 맨 아래 출력 음량(Output Gain) → 현재 값에서 1~2 dB 낮추기 → 하단 저장.\n출력 음량 바로 위에 과한 음량 제한(Limiter)이 있습니다. 휴대폰 볼륨이 아닙니다."
        val solution = when {
            retry != null -> "안전 보정 후 저장을 누르면 베이스·드럼과 편집 설정은 유지하고, 최종 파일의 출력만 피크 초과를 막는 데 필요한 만큼 낮춥니다.\n\n$gainPath"
            detail.contains("피크") || detail.contains("클리핑") -> gainPath
            detail.contains("분석") || detail.contains("감지") || detail.contains("스템") -> "원곡 분석이 끝날 때까지 기다리거나, 필요한 스템을 불러온 뒤 다시 저장해 주세요."
            detail.contains("MP3") && detail.contains("kHz") -> "하단 저장 → 오디오 내보내기 → 샘플레이트에서 44.1 kHz 또는 48 kHz를 선택해 주세요."
            detail.contains("메모리") -> "다른 앱을 닫고 다시 저장해 주세요. 이전 편집 설정은 그대로 남아 있습니다."
            detail.contains("다른 작업") -> "진행 중인 작업이 끝난 후 다시 저장해 주세요."
            detail.contains("음원 데이터") || detail.contains("곡이 바뀌") -> "현재 곡을 다시 불러온 후 저장해 주세요."
            detail.contains("저장 준비") -> "곡을 다시 선택하거나 현재 프로젝트를 복원하고 저장을 다시 시도해 주세요."
            detail.contains("PCM") -> "현재 음향 효과의 값이 비정상입니다. 최근 추가한 효과를 확인하고 다시 저장해 주세요."
            stage.contains("폴더") || stage.contains("파일") || stage.contains("저장 위치") ||
                detail.contains("권한") || detail.contains("permission",true) || detail.contains("ENOSPC",true) ->
                "하단 파일 → 저장 설정 → 최종 저장 폴더 지정에서 폴더를 다시 선택하세요. 저장 공간과 권한도 확인해 주세요."
            else -> "표시된 원인을 확인한 뒤 다시 저장해 주세요. 실패가 반복되면 이 팝업을 화면 캡처해 주세요."
        }
        peakRetry=retry
        exportNotice=ExportNotice("완성곡 저장 실패",stage,detail,solution)
        status="저장 실패 · $detail"
    }

    private fun reportExportError(stage: String, error: Throwable, retry: ExportRequest? = null) {
        val detail = if (error is OutOfMemoryError) "메모리 부족"
            else error.message ?: error.javaClass.simpleName
        reportExportFailure(stage,detail,retry)
    }
    private var originalComparison by mutableStateOf(false)
    private var result by mutableStateOf<MusicResult?>(null)
    private fun initialSettings() = Fx(bypass=true,backing=1f,sourceManual=emptySet(),
        rhythm=RhythmSettings(bass=BassSettings(strength=.65f),beat=BeatSettings(strength=.65f)),
        reduction=TrackReductionSettings(bass=.65f,drum=.65f))
    private var fx by mutableStateOf(initialSettings())
    private var effects by mutableStateOf(StudioEffects(enabled = true))
    private var bassRef by mutableStateOf<Uri?>(null)
    private var beatRef by mutableStateOf<Uri?>(null)
    private var automatic by mutableStateOf<FollowMap?>(null)
    private data class BoostStem(val parent: AudioData, val audio: AudioData, val uri: Uri? = null)
    private var originalBass by mutableStateOf<BoostStem?>(null)
    private var originalDrums by mutableStateOf<BoostStem?>(null)
    private var originalBassUri by mutableStateOf<Uri?>(null)
    private var originalDrumsUri by mutableStateOf<Uri?>(null)
    private var bassBoostFailed by mutableStateOf(false)
    private var drumBoostFailed by mutableStateOf(false)
    private val boostSource get() = backing ?: originalMix
    private fun boostStem(bass:Boolean) = (if (bass) originalBass else originalDrums)?.takeIf { it.parent === boostSource }
    private fun boostState(bass:Boolean):StemBoostState = when {
        boostSource == null -> StemBoostState.IDLE
        boostStem(bass)?.uri != null -> StemBoostState.IMPORTED
        boostStem(bass) != null -> StemBoostState.ESTIMATED
        (if (bass) bassBoostFailed else drumBoostFailed) || analysisError -> StemBoostState.FAILED
        fx.originalBoost.enabled(bass) && (songGuide==null || SourceMatchSelection.homeManual(fx,bass) ||
            (if(bass) sourceMatch?.bass!=null else sourceMatch?.drums!=null)) -> StemBoostState.ANALYZING
        else -> StemBoostState.IDLE
    }
    private fun resetBoostSources() {
        originalBass=null; originalDrums=null
        originalBassUri=null; originalDrumsUri=null
        bassBoostFailed=false; drumBoostFailed=false
    }
    private fun setBoostStem(bass:Boolean, stem:BoostStem?, failed:Boolean=false) {
        if (bass) { originalBass=stem; bassBoostFailed=failed }
        else { originalDrums=stem; drumBoostFailed=failed }
        player.settings=renderSettings()
    }
    private suspend fun checkBoostStem(source:AudioData, stem:AudioData) =
        withContext(Dispatchers.Default) {
            StemBoostImportGuard.check(source,stem) { ensureActive() }
        }
    private suspend fun loadReference(uri:Uri,bass:Boolean,source:AudioData?):Array<List<Strike>> {
        val name=displayName(this,uri).lowercase()
        val tracks=if(name.endsWith(".mid") || name.endsWith(".midi") || contentResolver.getType(uri)=="audio/midi") {
            withContext(Dispatchers.IO) {
                val velocities=mutableListOf<Int>()
                val notes=requireNotNull(contentResolver.openInputStream(uri)).use{ MidiAudio.readPart(it,!bass,velocities){ensureActive()} }
                guidePart(notes,bass,velocities)
            }
        } else {
            val audio=read(uri)
            withContext(Dispatchers.Default) {
                if (source!=null) FollowReferenceImportGuard.check(source,audio) { ensureActive() }
                if (bass) FollowAnalysis.readBassReference(audio) { ensureActive() }.tracks
                else FollowAnalysis.read(audio, MusicResult(emptyList(),emptyList(),null,null)) { ensureActive() }.tracks
            }
        }
        require(if(bass) tracks[0].isNotEmpty() else (1..3).any{tracks[it].isNotEmpty()}){
            if(bass) "베이스 음표가 없습니다." else "드럼을 찾지 못했습니다. MIDI는 10번 채널을 사용하세요."
        }
        return tracks
    }
    private var guideSource by mutableStateOf<AudioData?>(null)
    private var guideAnalysis by mutableStateOf<MusicResult?>(null)
    private var aiMusicSnapshot by mutableStateOf<AiMusicSnapshot?>(null)
    private var tempoChoice by mutableIntStateOf(0)
    private val activePulse by derivedStateOf {
        guideAnalysis?.rhythmPulse?.let { SourceBeatGrid.adjust(it,tempoChoice) ?: it }
    }
    private val activeGuide by derivedStateOf {
        val raw=songGuide
        val pulse=activePulse
        if(raw==null || pulse==null || tempoChoice==0) raw else
            FollowMap(raw.tracks,pulse.beats.toDoubleArray(),raw.roots,raw.kicks,pulse.downbeatIndex,pulse.beatsPerBar)
    }
    private fun effectiveTiming(analysis:MusicResult?):MusicResult? {
        // Independently imported melody analyses must never inherit another song's grid.
        val pulse=analysis?.rhythmPulse ?: return analysis
        return analysis.copy(rhythmPulse=SourceBeatGrid.adjust(pulse,tempoChoice) ?: pulse)
    }
    private var detected by mutableStateOf<FollowMap?>(null)
    private var analysisError by mutableStateOf(false)
    private val songGuide get()=detected?.takeIf{guideSource === (backing ?: vocal)}
    private var sourceMatch by mutableStateOf<SourceMatch?>(null)
    private fun invalidateSourceAnalysis() {
        guideSource=null; guideAnalysis=null; aiMusicSnapshot=null; detected=null; automatic=null; sourceMatch=null; analysisError=false; tempoChoice=0
    }
    private fun sourceChanged(clearEffects: Boolean = false) {
        bassRef=null; beatRef=null
        resetBoostSources()
        invalidateSourceAnalysis()
        result=null
        val defaults=initialSettings()
        if(clearEffects) {
            originalComparison=false
            player.compareOriginal=false
            importedMidi=null
            pendingExport=null
            closeExportNotice()
            pendingScore=null
            clipUndo.clear(); clipRedo.clear(); clipHistoryVersion++
            updateEffects(StudioEffects())
        }
        val fresh=if(clearEffects) defaults else SourceMatchSelection.newInput(fx,fx,defaults).copy(midiPitch=null)
        change(fresh,recordClips=false,recordManual=false)
    }
    private fun removeBackingTrack() {
        player.stop()
        backing = null
        backingUri = null
        backingName = null
        sourceChanged()
        player.seek(0)
    }
    private fun withSourceRhythm(settings:RhythmSettings):RhythmSettings {
        val guide=activeGuide
        return settings.copy(guide=guide,
            matchSourceBassEnds=SourceMatchSelection.matchingBassEnds(fx,guide,sourceMatch,bassRef!=null))
    }
    private fun renderSettings():Fx {
        val out=effects.applyTo(fx)
        val legacyClock = if (songGuide != null) result?.let {
            SourceAutoMatch.infer(it.copy(rhythmClockAnalyzed=false),null)
        } else null
        return out.copy(wholeMixInput=originalMix!=null,rhythm=withSourceRhythm(out.rhythm),
            originalRhythm=OriginalRhythmInputs(boostStem(true)?.audio,boostStem(false)?.audio),
            originalBoost=if(boostSource==null) out.originalBoost.copy(bassOn=false,drumsOn=false) else out.originalBoost,
            // Vocal chop keeps its legacy clock; only drum/bass source-follow uses the new map.
            sourceBeatBpm=legacyClock?.bpm,
            sourceBeatStartSeconds=legacyClock?.firstBeat)
    }
    private fun followMessage():String = when {
        backing==null && vocal==null -> "먼저 완성곡이나 반주를 열어 주세요."
        analysisError -> "분석 실패 · 다른 곡을 열거나 자유 연주를 사용하세요."
        else -> "원곡에서 베이스와 타격 시점 분석 중…"
    }
    private fun followIssue(r:RhythmSettings):String? {
        for(bass in listOf(true,false)) {
            val mode=if(bass) r.bass.mode else r.beat.mode
            if(mode==FollowMode.FREE || (if(bass) r.bass.strength else r.beat.strength)<=0f) continue
            val map=songGuide ?: return followMessage()
            if(!map.available(mode,bass)) return (if(bass) "베이스" else "비트")+" 감지 부족 · 모드를 바꾸거나 추가를 꺼 주세요."
        }
        return null
    }
    private fun updateEffects(value: StudioEffects) {
        effects = value
        player.settings = renderSettings()
    }

    private var status by mutableStateOf("오디오·동영상 파일을 여세요")
    private var localBusy by mutableStateOf(false)
    private val busy get() = localBusy || splitting
    private var operation: Job? = null
    private val scopedPresets by lazy { getSharedPreferences("studio15",MODE_PRIVATE) }
    private val presets by lazy { getSharedPreferences("presets", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AiExitDiagnostics.install(applicationContext)
        WindowCompat.getInsetsController(window,window.decorView).isAppearanceLightStatusBars = false
        player = AudioPlayer(lifecycleScope).also { it.settings = effects.applyTo(fx) }
        midiPlayer = AudioPlayer(lifecycleScope).also { it.settings = Fx(bypass = true) }
        stemFolder = stemStorage.folder
        savedStems = stemStorage.last()
        exportFolder = exportStorage.selectedFolder
        savedExport = exportStorage.last()
        lifecycleScope.launch {
            StemService.progress.collect { event ->
                splitting = event.running
                if(event.message.isNotBlank()) status=event.message
                event.result?.let { savedStems=it; splitResult=it }
            }
        }
        projects.getString("session",null)?.let { snapshot ->
            task("마지막 세션 복원 중") { restoreProject(snapshot); "마지막 세션을 복원했습니다." }
        }
        language=StudioLanguage.entries.find { it.name==scopedPresets.getString("language",null) } ?: StudioLanguage.BOTH
        lifecycleScope.launch {
            try {
                val source = applicationContext.assets
                withContext(Dispatchers.IO) { RecordedKit.prepare { source.open(it) } }
            } catch (e: java.io.IOException) {
                status = "녹음 음원 읽기 실패 · 합성 음원 사용"
            } catch (e: IllegalArgumentException) {
                status = "녹음 음원 형식 오류 · 합성 음원 사용"
            }
            showStudio()
        }
    }

    private fun showStudio() {
        setContent {
            CompositionLocalProvider(LocalStudioLanguage provides language) {
            MaterialTheme(colorScheme=StudioColors, typography=StudioTypography) {
                Surface(Modifier.fillMaxSize()) { Studio() }
            }
            }
        }
    }

    override fun onStop() {
        player.stop()
        midiPlayer.stop()
        if (vocalUri!=null || backingUri!=null) projects.edit().putString("session",projectSnapshot()).apply()
        else if (!busy) projects.edit().remove("session").apply()
        super.onStop()
    }

    private val clipUndo = ArrayDeque<List<TimelineClip>>()
    private val clipRedo = ArrayDeque<List<TimelineClip>>()
    private var clipHistoryVersion by mutableStateOf(0)
    private var dragSnapshot: List<TimelineClip>? = null

    private fun finishClipDrag() {
        val before = dragSnapshot ?: return
        dragSnapshot = null
        if (before != fx.clips) {
            clipUndo.addLast(before)
            if (clipUndo.size > 40) clipUndo.removeFirst()
            clipRedo.clear()
            clipHistoryVersion++
        }
    }

    private fun change(settings: Fx, recordClips: Boolean = true, recordManual:Boolean = true) {
        if (recordClips && dragSnapshot == null && settings.clips != fx.clips) {
            clipUndo.addLast(fx.clips)
            if (clipUndo.size > 40) clipUndo.removeFirst()
            clipRedo.clear()
            clipHistoryVersion++
        }
        fx = if (recordManual) SourceMatchSelection.record(fx,settings) else settings
        player.settings = renderSettings()
    }

    private fun undoClips(redo: Boolean) {
        val from = if (redo) clipRedo else clipUndo
        val to = if (redo) clipUndo else clipRedo
        if (from.isEmpty()) return
        to.addLast(fx.clips)
        change(fx.copy(clips=from.removeLast()), recordClips=false)
        clipHistoryVersion++
    }

    private fun task(label: String, stopPlayback: Boolean = true, onFailure: ((Throwable)->Unit)? = null,
                     work: suspend CoroutineScope.() -> String) {
        if (busy) {
            onFailure?.invoke(IllegalStateException("다른 작업을 처리 중입니다."))
            return
        }
        if (stopPlayback) {
            player.stop()
            midiPlayer.stop()
        }
        status = label
        localBusy = true
        operation = lifecycleScope.launch {
            try {
                status = work()
            } catch (e: CancellationException) {
                status = "취소됨"
            } catch (e: OutOfMemoryError) {
                status = "메모리 부족"
                onFailure?.invoke(e)
            } catch (e: Exception) {
                status = "오류: ${e.message ?: e.javaClass.simpleName}"
                onFailure?.invoke(e)
            } finally {
                localBusy = false
            }
        }
    }

    private suspend fun read(uri: Uri) = withContext(Dispatchers.IO) {
        if (uri.scheme == "shubab-sfx") {
            val id=requireNotNull(uri.schemeSpecificPart)
            if (BuiltinSounds.recordings.any { it.id==id }) {
                assets.open("field/${id.removePrefix("field-")}.wav").use { WavAudio.read(it,cacheDir) { ensureActive() } }
            } else BuiltinSounds.create(id)
        }
        else AudioImport.read(this@MainActivity,uri) { ensureActive() }
    }

    private fun retain(uri: Uri) {
        runCatching { contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    private val backingOnlyTarget = 4

    private fun load(uri: Uri, target: Int) = task("불러오는 중") {
        val audio = read(uri)
        val newSong = when(target) {
            0 -> originalMix!=null || (vocal!=null && vocalUri!=uri) || backing==null
            1 -> (backing!=null && backingUri!=uri) || (vocal==null && backing==null)
            else -> true
        }
        originalComparison=false
        player.compareOriginal=false
        retain(uri)
        val name = displayName(this@MainActivity, uri)
        when (target) {
            0, 3 -> {
                if (target == 3) {
                    backing=null
                    backingUri=null
                    backingName=null
                }
                vocalUri = uri
                vocalName = name
                mixTitle = name.substringBeforeLast('.')
                vocal = audio
                originalMix = null
            }
            1, backingOnlyTarget -> {
                if (target == backingOnlyTarget) {
                    // Commit only after read() succeeds. Mixer imports (1) keep the vocal.
                    vocal = null
                    vocalUri = null
                    vocalName = null
                    originalMix = null
                    mixTitle = name.substringBeforeLast('.')
                }
                backingUri = uri
                backingName = name
                backing = audio
            }
            else -> {
                mixTitle = name.substringBeforeLast('.')
                vocalUri = uri
                vocalName = name
                backingUri = null
                backingName = null
                originalMix = audio
                vocal = audio
                backing = null
            }
        }
        sourceChanged(clearEffects=newSong)
        player.position = 0
        when (target) {
            0 -> "보컬을 열었습니다"
            3 -> "보컬만 열었습니다 · 이전 효과 초기화"
            backingOnlyTarget -> "반주만 열었습니다 · 이전 효과 초기화"
            1 -> if(newSong) "반주를 열었습니다 · 이전 효과 초기화" else "반주를 열었습니다"
            else -> "완성곡을 열었습니다 · 이전 효과 초기화"
        }
    }

    private fun split(forceLowMemory: Boolean) {
        val input = splitInput ?: return
        if (busy) return
        retain(input.uri)
        try {
            startForegroundService(Intent(this,StemService::class.java).setData(input.uri)
                .putExtra("title",input.name.substringBeforeLast('.')).putExtra("folder",stemFolder?.toString())
                .putExtra("low",forceLowMemory))
        } catch(e:Exception) {
            status = "분리 시작 실패 · ${e.localizedMessage}"
        }
    }

    private fun projectSnapshot(): String {
        val rate=vocal?.sampleRate ?: backing?.sampleRate ?: 44100
        return StudioProject.encode(vocalUri?.let { ProjectTrack(it,vocalName.orEmpty()) },
            backingUri?.let { ProjectTrack(it,backingName.orEmpty()) },originalMix!=null,fx,effects,player.position.toDouble()/rate,bassRef,beatRef,originalBassUri,originalDrumsUri)
    }

    private suspend fun restoreProject(serialized:String) {
        val restored=StudioProject.decode(serialized) { uri,name ->
            try {
                read(uri)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw IllegalStateException("‘$name’ 파일을 다시 지정하세요.",e)
            }
        }
        invalidateSourceAnalysis()
        bassRef=restored.bassRef;beatRef=restored.beatRef
        resetBoostSources()
        originalBassUri=restored.originalBassUri; originalDrumsUri=restored.originalDrumsUri
        vocalUri=restored.vocal?.uri
        backingUri=restored.backing?.uri
        vocalName=restored.vocal?.name
        backingName=restored.backing?.name
        vocal=restored.vocalAudio
        backing=restored.backingAudio
        originalMix=if (restored.wholeMix) vocal else null
        mixTitle=vocalName ?: backingName.orEmpty()
        nextClipId=1L+restored.settings.clips.size
        result=null
        importedMidi=null
        clipUndo.clear(); clipRedo.clear(); clipHistoryVersion++
        val restoredFx=restored.settings.let { s ->
            s.copy(sourceManual=s.sourceManual ?: SourceMatchSelection.edits(initialSettings(),s))
        }
        change(SourceMatchSelection.newInput(restoredFx,restoredFx,initialSettings()),
            recordClips=false, recordManual=false)
        updateEffects(restored.switches)
        val sampleRate=vocal?.sampleRate ?: backing?.sampleRate ?: 44100
        player.seek((sampleRate*restored.position).toInt())
    }

    private fun cancelTask() {
        if (splitting) startService(Intent(this,StemService::class.java).setAction(StemService.CANCEL))
        else operation?.cancel()
    }

    private fun loadStems(saved: SavedStems) = task("분리 음원 불러오는 중") {
        val vocals = read(saved.vocal)
        val instrumental = read(saved.backing)
        originalComparison=false
        player.compareOriginal=false
        vocal = vocals
        backing = instrumental
        vocalUri = saved.vocal
        backingUri = saved.backing
        vocalName = displayName(this@MainActivity, saved.vocal)
        backingName = displayName(this@MainActivity, saved.backing)
        mixTitle = vocalName.orEmpty()
        originalMix = null
        player.seek(0)
        sourceChanged(clearEffects=true)
        "분리 음원 두 개를 믹서에 불러왔습니다."
    }


    private fun analyze() {
        val capturedVocal=vocal
        val capturedBacking=backing
        val capturedOriginal=originalMix
        val melody = capturedVocal ?: capturedBacking ?: return
        val harmony = capturedBacking ?: melody
        val hasRhythmSource = capturedBacking != null || capturedOriginal != null
        val name = vocalName ?: backingName ?: mixTitle
        task("음악 분석 중") {
            importedMidi = null
            val analyzed = withContext(Dispatchers.Default) {
                MusicAnalysis.analyzeSource(melody,harmony,hasRhythmSource) { ensureActive() }
            }
            require(capturedVocal===vocal && capturedBacking===backing && capturedOriginal===originalMix) {
                "곡이 바뀌었습니다."
            }
            analysisName = name
            result = analyzed
            aiMusicSnapshot=AiMusicSnapshot(harmony,analyzed)
            "분석 완료"
        }
    }

    private suspend fun saveExport(uri: Uri, folder: Uri?, pending: PendingExport): String {
        try {
            withContext(Dispatchers.IO) {
                requireNotNull(contentResolver.openOutputStream(uri, "wt")).use { stream ->
                    encodeMixWithGain(stream, pending.vocal, pending.backing, pending.fx, pending.spec, pending.gain) { ensureActive() }
                }
            }
        } catch (failure: Throwable) {
            runCatching { DocumentsContract.deleteDocument(contentResolver, uri) }
            throw failure
        }
        val saved = exportStorage.describe(uri, folder, pending.spec.format.mime)
        savedExport = saved
        exportStorage.remember(saved)
        val db = if (pending.peak > 0) "%.1f dBFS".format(20*log10(pending.peak)) else "−∞ dBFS"
        if (pending.gain < 1f) {
            val correction = "%.2f dB".format(20*log10(pending.gain))
            peakRetry=null
            exportNotice=ExportNotice("안전 보정 저장 완료","최종 파일",
                "${saved.path}\n출력 보정: $correction · $db",
                "베이스·드럼 강화 및 모든 프로젝트 편집 설정은 그대로 유지됩니다. 파일 출력에만 보정이 적용되었습니다.")
            return "저장 완료 · ${saved.path} · $db · 출력 보정 $correction"
        }
        return "저장 완료 · ${saved.path} · $db"
    }

    private fun auditionRhythm(part: String) = task("리듬 미리 듣기", stopPlayback=true) {
        val settings=withSourceRhythm(fx.rhythm)
        val direct=(if(part=="베이스") settings.bass.mode else settings.beat.mode)!=FollowMode.FREE
        // player.position is measured on the playback input's frame clock.
        // Use that same sample rate even when analysis used a separate backing.
        val source=vocal ?: backing
        val begin=if(direct && source!=null && player.position<source.frames) player.position else 0
        val audio=withContext(Dispatchers.Default) {
            val rate=if(direct) source?.sampleRate ?: 44100 else 44100
            val beat=settings.beat
            val solo=settings.copy(startSeconds=0.0,
                bass=settings.bass.copy(strength=if(part=="베이스") settings.bass.strength else 0f),
                beat=beat.copy(strength=if(part=="베이스") 0f else beat.strength,
                    kick=if(part=="킥" || part=="비트") beat.kick else 0f,
                    snare=if(part=="스네어" || part=="비트") beat.snare else 0f,
                    hat=if(part=="하이햇" || part=="라이드" || part=="비트") beat.hat else 0f))
            followIssue(solo)?.let { error(it) }
            val synth=RhythmSynth(rate)
            synth.configure(solo)
            val frames=(rate*60.0/settings.bpm*if(part=="베이스") 8.0 else beat.repeatSteps/2.0).roundToInt()
            AudioData(arrayOf(FloatArray(frames) { synth.sample(begin+it,solo) }),rate)
        }
        midiPlayer.seek(0)
        midiPlayer.start(audio,null,null) { status="미리 듣기 실패 · $it" }
        "$part 단독 미리 듣기"
    }

    private fun auditionNaturalKick(includeKick: Boolean) {
        val source=originalMix ?: return
        val guide=songGuide ?: return
        if(backing!=null || fx.rhythm.beat.mode!=FollowMode.SOURCE || !NaturalKickPreview.supports(source)) return
        task("어쿠스틱 킥 미리 듣기 준비 중") {
            val preview=withContext(Dispatchers.Default) {
                NaturalKickPreview.prepare(source,guide,NaturalKickPreview.comparisonStart(source,guide),
                    includeKick,{ assets.open(it) }) { ensureActive() }
            }
            require(originalMix===source && songGuide===guide) { "곡 또는 분석 결과가 바뀌었습니다." }
            // Deliberately play just the reference excerpt and optional added kick.
            // Session and audio export are not edited by pressing either button.
            midiPlayer.settings=Fx(bypass=true)
            midiPlayer.seek(0)
            midiPlayer.start(preview.audio,null,null) { status="미리 듣기 실패 · $it" }
            if(!includeKick) "같은 구간 · 원곡 미리 듣기"
            else "같은 구간 · 원곡 + 어쿠스틱 킥 ${preview.hitCount}타" +
                if(preview.reducedHits>0) " · ${preview.reducedHits}타 과출력 보호" else ""
        }
    }

    @Composable
    private fun MidiTransport(notes: List<MelodyNote>, compact: Boolean) {
        val language = LocalStudioLanguage.current
        var sound by remember(notes) { mutableStateOf<AudioData?>(null) }
        var failure by remember(notes) { mutableStateOf<String?>(null) }
        var frame by remember(notes) { mutableIntStateOf(0) }
        var active by remember(notes) { mutableStateOf(false) }
        var repeatAll by remember(notes) { mutableStateOf(false) }
        var a by remember(notes) { mutableStateOf<Int?>(null) }
        var b by remember(notes) { mutableStateOf<Int?>(null) }
        DisposableEffect(notes) {
            player.stop()
            midiPlayer.stop()
            midiPlayer.seek(0)
            onDispose {
                midiPlayer.stop()
                midiPlayer.loop = null
                midiPlayer.repeat = false
                midiPlayer.seek(0)
            }
        }
        LaunchedEffect(notes) {
            try {
                sound = withContext(Dispatchers.Default) {
                    MidiAudio.synthesize(notes) { ensureActive() }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: OutOfMemoryError) {
                failure = "MIDI 메모리 부족"
            } catch (e: Exception) {
                failure = e.message ?: "MIDI 오류"
            }
        }
        val audio = sound
        if (audio == null) {
            Text(failure ?: language.primary("MIDI 전체 듣기 준비 중", "Rendering MIDI"))
            return
        }
        LaunchedEffect(audio) {
            while (isActive) {
                frame = midiPlayer.position.coerceIn(0,audio.frames)
                active = midiPlayer.playing
                delay(80)
            }
        }
        fun jump(target: Int) {
            frame = target.coerceIn(0,audio.frames)
            midiPlayer.seek(frame)
        }
        FixedTransport(
            if (importedMidi === notes) importedMidiName else language.primary("MIDI 전체 듣기","Full MIDI"),
            audio,frame,audio.frames,audio.sampleRate,active,!busy,repeatAll,a,b,false,compact,
            toggle = {
                if (midiPlayer.playing) midiPlayer.stop() else {
                    player.stop()
                    midiPlayer.settings = Fx(bypass = true)
                    midiPlayer.loop?.let { if (frame !in it.start until it.end) jump(it.start) }
                    midiPlayer.start(audio,null) { status = "MIDI 재생 오류: $it" }
                }
            },
            seek = ::jump,
            toggleRepeat = { repeatAll = !repeatAll; midiPlayer.repeat = repeatAll },
            markStart = { a = frame; b = null; midiPlayer.loop = null },
            markEnd = {
                val start = a
                if (start != null && frame-start >= audio.sampleRate/5) {
                    b = frame
                    midiPlayer.loop = PlaybackLoop(start,frame)
                    jump(start)
                } else status = "B는 A보다 0.2초 이상 뒤에 지정하세요."
            },
            clearLoop = { a = null; b = null; midiPlayer.loop = null },
            compare = null,
            stop = { midiPlayer.stop(); jump(0) })
    }

    @Composable
    private fun Studio() {
        var favoriteSounds by remember { mutableStateOf(soundPreferences.getStringSet("favorites", emptySet())?.toSet() ?: emptySet<String>()) }
        var favoritesOnly by rememberSaveable { mutableStateOf(false) }
        var recentOnly by rememberSaveable { mutableStateOf(false) }
        var recentSounds by remember { mutableStateOf(soundPreferences.getString("recent", "").orEmpty().split(',').filter { it.isNotBlank() }.distinct().take(20)) }
        var expert by rememberSaveable { mutableStateOf(false) }
        var position by remember { mutableIntStateOf(0) }
        var playing by remember { mutableStateOf(false) }
        var repeat by rememberSaveable { mutableStateOf(false) }

        LaunchedEffect(Unit) {
            player.repeat = repeat
            player.compareOriginal = originalComparison
            while (true) {
                position = player.position
                playing = player.playing
                delay(80)
            }
        }

        val openVocal = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { load(it, 0) } }
        val openSoloBacking = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { load(it, backingOnlyTarget) } }
        val openSoloVocal = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { load(it, 3) } }
        val openBacking = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { load(it, 1) } }
        var editingBass by rememberSaveable { mutableStateOf(true) }
        val importGuide=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri->
            val original=songGuide
            val bass=editingBass
            if(uri!=null && original!=null) task("기준 연주 읽는 중") {
                val tracks=loadReference(uri,bass,originalMix ?: backing)
                require(original===songGuide){"곡이 바뀌었습니다."}
                retain(uri)
                detected=original.replacePart(tracks,bass)
                if(bass) bassRef=uri else beatRef=uri
                originalComparison=false;player.compareOriginal=false
                val r=fx.rhythm
                val next=if(bass) r.copy(bass=r.bass.copy(mode=FollowMode.SOURCE)) else r.copy(beat=r.beat.copy(mode=FollowMode.SOURCE))
                updateEffects(if(bass) effects.copy(enabled=true,bass=true) else effects.copy(enabled=true,beat=true))
                change(fx.copy(rhythm=next))
                "기준 연주 적용 · "+displayName(this@MainActivity,uri)
            }
        }
        val saveGuide=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/midi")){uri->
            val map=songGuide
            val bass=editingBass
            val r=fx.rhythm
            val timing=MidiExportTiming.forSource(effectiveTiming(guideAnalysis),r.bpm)
            if(uri!=null && map!=null) task("연주 MIDI 저장 중"){
                withContext(Dispatchers.IO){
                    requireNotNull(contentResolver.openOutputStream(uri,"wt")).use {
                        map.writePart(it,bass,if(bass) r.bass.bus else r.beat.bus,timing)
                    }
                }
                "연주 MIDI 저장 완료 · "+timing.description
            }
        }
        val guidePanel:@Composable (Boolean)->Unit = { bass->
            val ref=if(bass)bassRef else beatRef
            val ready=songGuide!=null && !busy
            Text(if(ref==null) "현재 기준 · 원곡 자동 분석" else "현재 기준 · "+remember(ref){displayName(this@MainActivity,ref)},style=MaterialTheme.typography.bodyMedium)
            Text(if(bass) "같은 시작점의 베이스 단독 음원 또는 단일 베이스 MIDI를 사용하세요." else "같은 시작점의 드럼 단독 음원 또는 드럼 MIDI(10번 채널)를 사용하세요.",style=MaterialTheme.typography.bodySmall)
            StudioButton("기준 음원 · MIDI 열기",ready){
                editingBass=bass;importGuide.launch(arrayOf("audio/*","application/x-midi","application/octet-stream"))
            }
            if(ref!=null) TextButton({
                val current=songGuide
                val sourceMap=automatic
                if(current!=null && sourceMap!=null){
                    if(bass) bassRef=null else beatRef=null
                    detected=current.replacePart(sourceMap.tracks,bass);player.settings=renderSettings()
                }
            },enabled=ready){Text("원곡 자동 분석으로 복귀")}
            StudioButton(if(bass)"베이스 연주 MIDI 저장" else "드럼 연주 MIDI 저장",
                ready && songGuide?.available(FollowMode.SOURCE,bass)==true){
                editingBass=bass;saveGuide.launch(if(bass)"SHUBAB-bass.mid" else "SHUBAB-drums.mid")
            }
        }
        var openingBassStem by rememberSaveable { mutableStateOf(true) }
        val openBoostStem = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            val parent=boostSource
            val bass=openingBassStem
            if (uri!=null && parent!=null) task("원곡 강화 스템 불러오는 중", stopPlayback=false) {
                val stem=read(uri)
                checkBoostStem(parent,stem)
                require(parent===boostSource) { "곡이 바뀌었습니다." }
                retain(uri)
                if (bass) originalBassUri=uri else originalDrumsUri=uri
                setBoostStem(bass,BoostStem(parent,stem,uri))
                originalComparison=false; player.compareOriginal=false
                change(fx.copy(originalBoost=fx.originalBoost.change(bass,true)))
                "원곡 강화용 스템을 불러왔습니다."
            }
        }
        val openMix = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { load(it, 2) } }
        val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
            if (tree != null) runCatching {
                contentResolver.takePersistableUriPermission(tree,Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                stemStorage.folder = tree
                stemFolder = tree
            }.onFailure { status = "폴더 권한 오류: ${it.message}" }
        }
        val exportFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
            if (tree != null) runCatching {
                contentResolver.takePersistableUriPermission(tree,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                exportFolder = tree
                exportStorage.selectedFolder = tree
                status = "최종 저장 폴더 · ${stemStorage.path(tree)}"
            }.onFailure { reportExportError("저장 폴더 선택",it) }
        }
        val saveAudio = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val pending = pendingExport
            pendingExport = null
            val uri = result.data?.data
            if (result.resultCode == Activity.RESULT_OK) {
                if (pending == null || uri == null) {
                    reportExportFailure("저장 위치 선택","저장 준비 정보 또는 저장 위치가 사라졌습니다.")
                } else task("오디오 저장 중", onFailure={ reportExportError("파일 저장",it) }) {
                    saveExport(uri, null, pending)
                }
            } else status="저장 위치 선택이 취소되었습니다."
        }
        var exportChoices by remember { mutableStateOf(false) }
        var guideScreen by rememberSaveable { mutableStateOf<String?>(null) }
        var supportOpen by rememberSaveable { mutableStateOf(false) }

        fun launchAudioExport(request: ExportRequest, repairPeak: Boolean = false) {
            // Never save an old or unintentionally replaced song on a retry.
            val sameSource = if (vocal != null) request.vocal === vocal && request.backing === backing
                else backing != null && request.backing === backing && request.vocal.frames == 0
            if (!sameSource) {
                reportExportFailure("내보내기 전 확인","곡이 바뀌어 저장을 계속할 수 없습니다.")
                return
            }
            var stage = "출력 피크 검사"
            task("클리핑 검사",onFailure={ error ->
                pendingExport=null
                reportExportError(stage,error,if (error is ExportPeakExceeded && !repairPeak) request else null)
            }) {
                val checked = withContext(Dispatchers.Default) {
                    prepareExport(request.vocal,request.backing,request.fx,request.spec,repairPeak) { ensureActive() }
                }
                val pending = PendingExport(request.vocal,request.backing,request.fx,request.spec,checked.peak,checked.gain)
                val folder = request.folder
                if (folder != null) {
                    stage="저장 폴더 및 파일 생성"
                    status="오디오 저장 중"
                    val uri = withContext(Dispatchers.IO) {
                        exportStorage.create(folder,request.spec.format.mime,request.name)
                    }
                    stage="파일 저장"
                    saveExport(uri,folder,pending)
                } else {
                    stage="저장 위치 선택"
                    pendingExport = pending
                    saveAudio.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = request.spec.format.mime
                        putExtra(Intent.EXTRA_TITLE,request.name)
                        stemFolder?.let { putExtra(DocumentsContract.EXTRA_INITIAL_URI,it) }
                    })
                    "저장 위치 선택"
                }
            }
        }
        if (exportChoices) ExportDialog(mixTitle, vocal != null, backing != null,
            songSpeed=songPlaybackSpeed(fx.songSpeed),
            showHelp = { guideScreen = "export" }, close = { exportChoices = false }) { spec, name ->
            exportChoices = false
            val source = vocal ?: backing?.let { AudioData(arrayOf(FloatArray(0)), it.sampleRate) }
            val other = backing
            val settings = renderSettings()
            val folder = exportFolder
            val issue=if(spec.vocalOnly || spec.backingOnly || spec.originalStem) null else
                followIssue(settings.rhythm) ?: listOf(true,false).firstOrNull {
                    settings.originalBoost.extra(it)>0f && boostStem(it)==null
                }?.let { bass ->
                    if (boostState(bass)==StemBoostState.ANALYZING) "원곡 강화 분석 중이에요. 분석이 끝난 뒤 저장해 주세요."
                    else "원곡 강화 스템이 없어요. 스템을 열거나 해당 강화를 끈 뒤 저장해 주세요."
                }
            if (issue != null) reportExportFailure("내보내기 전 확인",issue)
            else if (source == null) reportExportFailure("내보내기 전 확인","저장할 음원 데이터가 없습니다.")
            else launchAudioExport(ExportRequest(source,other,settings,spec,name,folder))
        }
        val openInstrument = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) task("악기 멜로디 분석 중") {
                val audio = read(uri)
                val analyzed = withContext(Dispatchers.Default) { MusicAnalysis.analyze(audio, audio) { ensureActive() } }
                analysisName = displayName(this@MainActivity,uri)
                result = analyzed
                importedMidi = null
                "악기 단선율 분석 완료 · ${analyzed.notes.size}개 음표"
            }
        }
        val openMidi = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) task("MIDI 불러오는 중") {
                val notes = withContext(Dispatchers.IO) {
                    requireNotNull(contentResolver.openInputStream(uri)).use { MidiAudio.read(it) { ensureActive() } }
                }
                require(notes.isNotEmpty()) { "재생할 음표가 없습니다." }
                importedMidiName = displayName(this@MainActivity,uri)
                importedMidi = notes
                "MIDI 불러오기 완료 · ${notes.size}개 음표"
            }
        }
        val midi = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/midi")) { uri ->
            val analysis = result
            if (uri != null && analysis != null) task("MIDI 저장 중") {
                val timing=MidiExportTiming.forSource(effectiveTiming(analysis))
                withContext(Dispatchers.IO) {
                    requireNotNull(contentResolver.openOutputStream(uri, "wt")).use { MusicAnalysis.writeMidi(analysis,it,timing) }
                }
                "MIDI 저장 완료 · "+timing.description
            }
        }

        val saveScorePdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
            val score = pendingScore
            pendingScore = null
            if (uri != null && score != null) task("악보 PDF 저장 중",stopPlayback=false) {
                withContext(Dispatchers.IO) {
                    val temporary = java.io.File.createTempFile("shubab-score-", ".pdf",cacheDir)
                    try {
                        temporary.outputStream().use { ScorePdf.write(score,it) { ensureActive() } }
                        requireNotNull(contentResolver.openOutputStream(uri,"wt")).use { destination ->
                            temporary.inputStream().use { source ->
                                val buffer = ByteArray(32*1024)
                                while (true) {
                                    ensureActive()
                                    val size = source.read(buffer)
                                    if (size < 0) break
                                    destination.write(buffer,0,size)
                                }
                            }
                        }
                    } finally {
                        temporary.delete()
                    }
                }
                savedScoreUri = uri
                "악보와 코드 PDF 저장 완료"
            } else if (uri != null) status = "분석 결과에서 PDF 저장을 다시 눌러주세요."
        }
        fun exportScore(score: ScoreExport) {
            if (busy || !score.hasContent) return
            pendingScore = score
            runCatching { saveScorePdf.launch(scoreFileName(score.name.substringBeforeLast('.'))) }.onFailure {
                pendingScore = null
                status = "PDF 저장 위치를 열 수 없습니다."
            }
        }
        fun openSavedScore(uri: Uri, share: Boolean) {
            val intent = if (share) Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"
                putExtra(Intent.EXTRA_STREAM,uri)
            } else Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/pdf")
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            runCatching { startActivity(if (share) Intent.createChooser(intent,"악보 PDF 공유") else intent) }.onFailure {
                status = "PDF를 열 앱이 없으면 저장한 폴더에서 파일을 확인하세요."
            }
        }

        val current = vocal ?: remember(backing) {
            backing?.let { AudioData(arrayOf(FloatArray(0)), it.sampleRate) }
        }
        val rate = current?.sampleRate ?: 44100
        val length = current?.let { mixFrames(it,backing) } ?: 0
        val canPlay = current != null && (!busy || splitting)
        val canSplit = splitInput != null && !busy && (stemFolder != null || Build.VERSION.SDK_INT >= 29)
        val types = arrayOf("audio/*","video/mp4","application/ogg")
        val contentScroll = rememberScrollState()
        val homeScrollScope = rememberCoroutineScope()
        var tab by rememberSaveable { mutableStateOf<WorkTab?>(null) }
        var gainJumpRequest by remember { mutableIntStateOf(0) }
        var gainJumpHandled by remember { mutableIntStateOf(0) }
        exportNotice?.let { notice ->
            val retry = peakRetry
            val canAdjustGain = notice.title.contains("실패") &&
                (retry != null || notice.reason.contains("피크") || notice.reason.contains("클리핑"))
            AlertDialog(
                onDismissRequest = ::closeExportNotice,
                title = { Text(notice.title, color = if (notice.title.contains("실패")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) },
                text = {
                    Column(Modifier.heightIn(max = 350.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(notice.stage,style=MaterialTheme.typography.labelLarge)
                        Text(if (notice.title.contains("실패")) "실패 원인" else "저장 결과",style=MaterialTheme.typography.titleSmall)
                        Text(notice.reason,style=MaterialTheme.typography.bodyLarge)
                        Text(if (notice.title.contains("실패")) "해결 방법" else "안내",style=MaterialTheme.typography.titleSmall)
                        Text(notice.solution,style=MaterialTheme.typography.bodyMedium)
                        if (canAdjustGain) OutlinedButton(onClick={
                            closeExportNotice()
                            expert=true
                            tab=WorkTab.SOUND
                            gainJumpRequest++
                        },modifier=Modifier.fillMaxWidth()) { Text("출력 음량 직접 조절") }
                    }
                },
                confirmButton = {
                    if (retry != null) Button(onClick={
                        closeExportNotice()
                        launchAudioExport(retry,true)
                    }) { Text("안전 보정 후 저장") }
                    else Button(onClick=::closeExportNotice) { Text("확인") }
                },
                dismissButton = {
                    if (retry != null) TextButton(onClick=::closeExportNotice) { Text("닫기") }
                }
            )
        }
        var splitOpen by rememberSaveable { mutableStateOf(false) }
        var lowMemory by rememberSaveable { mutableStateOf(false) }
        val notificationPermission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            split(lowMemory)
        }
        val openClip = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) task("효과음 불러오는 중", stopPlayback = false) {
                val audio = read(uri)
                retain(uri)
                libraryDraft = TimelineClip(nextClipId++, displayName(this@MainActivity, uri), audio, 0.0, source=uri.toString())
                "효과음이 준비되었습니다."
            }
        }
        val chooseSplit = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null && !busy) task("분리 파일 확인 중", stopPlayback = false) {
                splitInput = withContext(Dispatchers.IO) {
                    val name = displayName(this@MainActivity, uri)
                    val size = contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.SIZE),
                        null, null, null)?.use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null }
                    val seconds = runCatching {
                        val metadata = android.media.MediaMetadataRetriever()
                        try {
                            metadata.setDataSource(this@MainActivity, uri)
                            metadata.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)
                                ?.toLongOrNull()?.div(1000.0)
                        } finally {
                            metadata.release()
                        }
                    }.getOrNull()
                    SplitInput(uri, name, size, seconds)
                }
                "분리할 파일을 선택했습니다."
            }
        }
        LaunchedEffect(vocal, backing, originalMix) {
            val capturedVocal = vocal
            val capturedBacking = backing
            val capturedOriginal = originalMix
            val melody = capturedVocal ?: capturedBacking ?: return@LaunchedEffect
            val harmony = capturedBacking ?: melody
            val hasRhythmSource = capturedBacking != null || capturedOriginal != null
            fun currentInput() = capturedVocal === vocal && capturedBacking === backing && capturedOriginal === originalMix
            val name = vocalName ?: backingName ?: mixTitle
            try {
                val cache = TrackAnalysisCache(java.io.File(filesDir, "track-analysis"))
                val key = withContext(Dispatchers.IO) { cache.key(melody, harmony, hasRhythmSource) { ensureActive() } }
                val entry = withContext(Dispatchers.IO) { cache.get(key) }
                val analysis = entry?.music ?: withContext(Dispatchers.Default) {
                    MusicAnalysis.analyzeSource(melody,harmony,hasRhythmSource) { ensureActive() }
                }
                ensureActive()
                if (!currentInput()) return@LaunchedEffect
                analysisName = name
                result = analysis
                // Publish musical findings immediately; extracting drum/bass
                // events does not need to finish before AI can describe the song.
                aiMusicSnapshot=AiMusicSnapshot(harmony,analysis)
                val map = entry?.map ?: withContext(Dispatchers.Default) {
                    if(hasRhythmSource) FollowAnalysis.read(harmony,analysis) { ensureActive() }
                    else FollowAnalysis.timingOnly(analysis)
                }
                if (entry == null) withContext(Dispatchers.IO) {
                    cache.put(key, TrackAnalysisCache.Entry(analysis, map)) { ensureActive() }
                }
                val fit = SourceAutoMatch.infer(analysis, map)
                ensureActive()
                if(currentInput()) {
                    automatic=map
                    var selected=map
                    for(bass in listOf(true,false)) {
                        val ref=(if(bass) bassRef else beatRef) ?: continue
                        try { selected=selected.replacePart(loadReference(ref,bass,capturedOriginal ?: capturedBacking),bass) }
                        catch(e:CancellationException){throw e}
                        catch(e:Exception){
                            if(!currentInput()) return@LaunchedEffect
                            if(bass) {bassRef=null;updateEffects(effects.copy(bass=false))}
                            else {beatRef=null;updateEffects(effects.copy(beat=false))}
                            status="기준 파일을 다시 열어 주세요. 해당 악기를 껐습니다."
                        }
                    }
                    ensureActive()
                    if(!currentInput()) return@LaunchedEffect
                    guideAnalysis=analysis; guideSource=harmony; detected=selected; sourceMatch=fit
                    var matched=fx
                    for (section in listOf(null,WorkTab.BASS,WorkTab.BEAT,WorkTab.FX)) {
                        val imported=(section==WorkTab.BASS && bassRef!=null) ||
                            (section==WorkTab.BEAT && beatRef!=null)
                        matched=SourceMatchSelection.fitEnabled(matched,effects,section,fit,hasRhythmSource && !imported)
                    }
                    change(matched,recordClips=false,recordManual=false)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if(currentInput()) {
                    analysisError=true
                    status = "곡 분석 실패 · ${e.localizedMessage}"
                }
            }
        }
        val originalGuide=automatic?.takeIf { guideSource === boostSource && boostSource != null }
        val sourceForBoost=boostSource
        // Use the original guide, not independently imported MIDI for generated instruments.
        LaunchedEffect(sourceForBoost,originalGuide,sourceMatch,fx.sourceManual,originalBassUri,originalDrumsUri,
            fx.originalBoost.bassOn,fx.originalBoost.drumsOn) {
            val source=sourceForBoost ?: return@LaunchedEffect
            for (bass in listOf(true,false)) {
                val file=if (bass) originalBassUri else originalDrumsUri
                val existing=boostStem(bass)
                if (file==null && !fx.originalBoost.enabled(bass)) continue
                val laneEvidence=if(bass) sourceMatch?.bass!=null else sourceMatch?.drums!=null
                if (file==null && (!laneEvidence && !SourceMatchSelection.homeManual(fx,bass) || originalGuide==null)) {
                    if (existing!=null) setBoostStem(bass,null)
                    continue
                }
                if (existing!=null && existing.uri==file) continue
                fun stillCurrent() = source===boostSource && (file!=null || originalGuide===automatic) &&
                    file==(if(bass) originalBassUri else originalDrumsUri)
                setBoostStem(bass,null)
                try {
                    val stem=if (file!=null) read(file).also { checkBoostStem(source,it) } else {
                        val guide=requireNotNull(originalGuide)
                        require(if (bass) guide.tracks[0].isNotEmpty() else (1..3).any { guide.tracks[it].isNotEmpty() })
                        withContext(Dispatchers.Default) { OriginalRhythm.extract(source,guide,cacheDir,bass) { ensureActive() } }
                    }
                    ensureActive()
                    if (stillCurrent()) setBoostStem(bass,BoostStem(source,stem,file))
                } catch (e:CancellationException) { throw e }
                catch (_:Exception) { if (stillCurrent()) setBoostStem(bass,null,true) }
                catch (_:OutOfMemoryError) { if (stillCurrent()) setBoostStem(bass,null,true) }
            }
        }
        var vocoderSlot by rememberSaveable { mutableIntStateOf(0) }
        var vocoderOpen by rememberSaveable { mutableStateOf(false) }
        var vocoderPage by rememberSaveable { mutableIntStateOf(0) }
        var postCard by rememberSaveable { mutableIntStateOf(0) }
        var eqTarget by rememberSaveable { mutableStateOf(EqTarget.MASTER) }
        var toolsOpen by rememberSaveable { mutableStateOf(false) }
        var aiChatOpen by rememberSaveable { mutableStateOf(false) }
        DisposableEffect(aiChatOpen) {
            if(!aiChatOpen) return@DisposableEffect onDispose { }
            AiExitDiagnostics.enter()
            @Suppress("DEPRECATION")
            val oldStatusColor=window.statusBarColor
            @Suppress("DEPRECATION")
            val oldNavColor=window.navigationBarColor
            val restoreBars=runCatching {
                val controller=WindowCompat.getInsetsController(window,window.decorView)
                val statusWasLight=controller.isAppearanceLightStatusBars
                val navWasLight=controller.isAppearanceLightNavigationBars
                controller.isAppearanceLightStatusBars=true
                controller.isAppearanceLightNavigationBars=true
                val restore:()->Unit={
                    controller.isAppearanceLightStatusBars=statusWasLight
                    controller.isAppearanceLightNavigationBars=navWasLight
                }
                restore
            }.onFailure{ if(it is RuntimeException) AiExitDiagnostics.recoverableUiError("system bar entry",it) }.getOrNull()
            if(Build.VERSION.SDK_INT<35) {
                @Suppress("DEPRECATION")
                window.statusBarColor=android.graphics.Color.WHITE
                @Suppress("DEPRECATION")
                window.navigationBarColor=android.graphics.Color.WHITE
            }
            onDispose {
                AiExitDiagnostics.leave()
                runCatching { restoreBars?.invoke() }
                if(Build.VERSION.SDK_INT<35) {
                    @Suppress("DEPRECATION")
                    window.statusBarColor=oldStatusColor
                    @Suppress("DEPRECATION")
                    window.navigationBarColor=oldNavColor
                }
            }
        }
        var aiExitReport by remember{mutableStateOf<String?>(null)}
        LaunchedEffect(aiChatOpen){
            if(!aiChatOpen) aiExitReport=withContext(Dispatchers.IO){ AiExitDiagnostics.read(applicationContext) }
        }
        var importChoiceOpen by rememberSaveable { mutableStateOf(false) }
        var loopStart by remember(current,backing) { mutableStateOf<Int?>(null) }
        var loopEnd by remember(current,backing) { mutableStateOf<Int?>(null) }
        var snapLoop by remember(current,backing) { mutableStateOf(false) }
        // Store raw marks so changing the grid or switching snap off is reversible.
        val tentativeA=loopStart?.let { if(snapLoop) SourceBeatGrid.nearestFrame(activeGuide?.beats,it,rate,length) else it }
        val tentativeB=loopEnd?.let { if(snapLoop) SourceBeatGrid.nearestFrame(activeGuide?.beats,it,rate,length) else it }
        val snappedValid=tentativeA!=null && (tentativeB==null || tentativeB-tentativeA>=rate/5)
        val loopA=if(snappedValid) tentativeA else loopStart
        val loopB=if(snappedValid) tentativeB else loopEnd
        var layout by remember { mutableStateOf(WorkspaceLayout.load(scopedPresets)) }
        // Spatial FX was an alias of FX, not a separate processor. Keep the enum for saved workspaces.
        val visibleTabs = (if (expert) layout.visible() else WorkTab.entries)
            .map { if (it == WorkTab.SPATIAL) WorkTab.FX else it }.distinct()
        val selectedTab = if (tab == WorkTab.SPATIAL) WorkTab.FX else tab
        val editingVocoder = selectedTab == WorkTab.VOICE && vocoderOpen
        val fit = sourceMatch.takeIf { songGuide != null }?.let { value ->
            val pulse=activePulse
            if(pulse==null || tempoChoice==0) value else
                value.copy(bpm=pulse.bpm,firstBeat=pulse.beats.firstOrNull(),meter=pulse.beatsPerBar)
        }
        val soloInput = vocal!=null && boostSource==null
        val analyzingInput = current!=null && songGuide==null && !analysisError
        val externalGuide=when(selectedTab) {
            WorkTab.BASS -> bassRef!=null
            WorkTab.BEAT -> beatRef!=null
            else -> false
        }
        val fitAutomatic=!externalGuide && SourceMatchSelection.isAutomatic(fx,selectedTab)
        val fitCanUse=boostSource!=null && !externalGuide
        LaunchedEffect(selectedTab,fit,fitAutomatic,fitCanUse,fx,effects) {
            if (fitAutomatic) {
                val next=SourceMatchSelection.fitEnabled(fx,effects,selectedTab,fit,fitCanUse)
                if (next!=fx) change(next,recordClips=false,recordManual=false)
            }
        }
        LaunchedEffect(selectedTab) { if (selectedTab != WorkTab.VOICE) vocoderOpen = false }
        LaunchedEffect(selectedTab, editingVocoder, vocoderPage, vocoderSlot, gainJumpRequest) {
            if (selectedTab == WorkTab.SOUND && gainJumpRequest != gainJumpHandled) {
                // Let the Quality page recompose and measure before scrolling to Output Gain.
                withFrameNanos { }
                withFrameNanos { }
                contentScroll.scrollTo(contentScroll.maxValue)
                gainJumpHandled=gainJumpRequest
            } else contentScroll.scrollTo(0)
        }
        fun backFromVoice() {
            if (vocoderPage != 0) vocoderPage = 0 else vocoderOpen = false
        }
        BackHandler(enabled = editingVocoder) { backFromVoice() }
        LaunchedEffect(current,backing,loopA,loopB) {
            val start = loopA
            val end = loopB
            player.loop = if (start != null && end != null && end > start) PlaybackLoop(start,end) else null
        }
        fun compare(original: Boolean) {
            originalComparison = original
            player.compareOriginal = original
        }
        fun togglePlay() {
            midiPlayer.stop()
            player.settings=renderSettings()
            if (player.playing) player.stop()
            else current?.let { player.start(it,backing,originalMix) { error -> status = "재생 오류: $error" } }
        }
        fun seek(frame: Int) {
            if (length == 0) return
            val target = frame.coerceIn(0,length-1)
            val start = loopA
            val end = loopB
            if (start != null && end != null && target !in start until end) {
                loopStart = null
                loopEnd = null
                player.loop = null
            }
            player.seek(target)
            position = target
        }
        fun previewClip(draft:TimelineClip) {
            player.stop()
            midiPlayer.stop()
            midiPlayer.seek(0)
            midiPlayer.start(draft.audio,null,null) { status="효과음 재생 오류 · $it" }
        }
        fun insertClip(draft:TimelineClip) {
            val start=position.toDouble()/rate
            if (current==null || position>=length) return
            val soundId=draft.source?.takeIf { it.startsWith("shubab-sfx:") }?.removePrefix("shubab-sfx:")
            if (soundId!=null) {
                recentSounds=(listOf(soundId)+recentSounds.filter { it!=soundId }).take(20)
                soundPreferences.edit().putString("recent",recentSounds.joinToString(",")).apply()
            }
            change(fx.copy(clips=fx.clips+draft.copy(id=nextClipId++,start=start,
                duration=minOf(draft.duration,length.toDouble()/rate-start))))
        }
        fun resetAll() {
            compare(false)
            updateEffects(StudioEffects(enabled = true))
            change(initialSettings(),recordManual=false)
        }
        MaterialTheme(colorScheme=StudioColors, typography=StudioTypography) {
            if (!aiChatOpen) Surface(Modifier.fillMaxSize()) {
                BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
                    val pinVocoder = maxHeight >= 710.dp && androidx.compose.ui.platform.LocalDensity.current.fontScale <= 1.3f
                    val compact = maxHeight < 430.dp
                    Column(Modifier.fillMaxSize().padding(horizontal=16.dp)) {
                        StudioTopBar(expert, { expert=it }, ::resetAll) {
                            if (!expert || editingVocoder) StudioMascot(playing,splitting,result?.bpm ?: fx.rhythm.bpm,idle=current==null,busy=busy,status=status)
                        }
                        val midiNotes = importedMidi ?: result?.notes.orEmpty()
                        var useMidi by remember(tab, midiNotes) { mutableStateOf(true) }
                        if (tab == WorkTab.MIDI && useMidi && midiNotes.isNotEmpty()) {
                            MidiTransport(midiNotes,compact)
                        } else FixedTransport(if (current == null) LocalStudioLanguage.current.primary("아래에서 곡 열기", "Open a song below") else if (vocal == null) backingName.orEmpty() else vocalName ?: mixTitle,originalMix ?: vocal ?: backing,
                            position,length,rate,playing,canPlay,repeat,loopA,loopB,originalComparison,compact,
                            ::togglePlay,::seek,{ repeat=!repeat; player.repeat=repeat },
                            { loopStart=position.coerceIn(0,(length-1).coerceAtLeast(0)); loopEnd=null; player.loop=null },
                            {
                                val start=loopStart
                                if (start != null && position-start >= rate/5) {
                                    loopEnd=position.coerceAtMost(length)
                                } else status="B는 A보다 0.2초 이상 뒤에 지정하세요."
                            },
                            { loopStart=null; loopEnd=null; player.loop=null },
                            { compare(!originalComparison) }, { player.stop(); player.seek(0); position=0 }, mascot=!expert, working=splitting, bpm=fx.rhythm.bpm)
                        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                        val fixedVocoderHeader = editingVocoder && pinVocoder
                        val vocoderPanel: @Composable (Boolean) -> Unit = { headerOnly ->
                            MultiVocoderPanel(fx, vocoderSlot, { vocoderSlot=it }, effects.voice,
                                        effects.enabled, originalComparison, originalMix != null,
                                        toggleVoice = { on ->
                                            compare(false)
                                            if (on && fx.bypass && fx.scene != null) change(fx.copy(bypass=false))
                                            updateEffects(effects.copy(voice=on))
                                        },
                                        edit = { change(it) },
                                        arm = {
                                            compare(false)
                                            effects = effects.copy(voice=true)
                                            change(it)
                                        }, page = vocoderPage, setPage = { vocoderPage = it; homeScrollScope.launch { contentScroll.scrollTo(0) } }, headerOnly = headerOnly)
                        }
                        CompositionLocalProvider(LocalControlAccent provides selectedTab?.let(::studioAccent)) {
                        if (selectedTab != null) StudioPageHeading(selectedTab,effects.enabled,
                            { compare(false); updateEffects(effects.copy(enabled=it)) },
                            nestedTitle = if (editingVocoder) "멀티 보코더" else null) {
                            if (editingVocoder) backFromVoice() else tab=null
                        }
                        if (fixedVocoderHeader) vocoderPanel(true)
                        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(contentScroll).padding(top=4.dp,bottom=8.dp),
                            verticalArrangement=Arrangement.spacedBy(if (editingVocoder) 6.dp else 12.dp)) {
                            val sourceInfo: @Composable () -> Unit = { SourceMatchCard(
                                hasSong=current!=null,analyzing=analyzingInput,soloInput=soloInput,
                                bpm=fit?.bpm,key=fit?.key,
                                rows=sourceMatchGauges(selectedTab,fx,effects,fit,boostState(true),boostState(false),
                                    reference=originalComparison,externalGuide=externalGuide,manualTempo=SourceMatchSelection.tempo in fx.sourceManual.orEmpty(),
                                    lang=LocalStudioLanguage.current,canOriginalRhythm=boostSource!=null,
                                    analyzing=analyzingInput),
                                managed=SourceAutoMatch.supports(selectedTab) && !externalGuide && !soloInput,automatic=fitAutomatic,
                                enabled=effectiveMatchState(selectedTab,fx,effects,originalComparison,boostState(true),boostState(false)),
                                ready=fitCanUse && SourceAutoMatch.canApply(selectedTab,fit) &&
                                    !(SourceMatchSelection.tempo in fx.sourceManual.orEmpty() &&
                                        ((selectedTab==WorkTab.BASS && fit?.bass==null) || (selectedTab==WorkTab.BEAT && fit?.drums==null))),
                                onAutomatic={ enable ->
                                    change(SourceMatchSelection.select(fx,selectedTab,enable),
                                        recordClips=false,recordManual=false)
                                },
                            )
                            }
                            if (selectedTab==null) {
                                ChatEntry(!busy){AiExitDiagnostics.enter();aiChatOpen=true}
                                aiExitReport?.let { report ->
                                    TextButton(onClick={
                                        getSystemService(android.content.ClipboardManager::class.java)
                                            ?.setPrimaryClip(android.content.ClipData.newPlainText("SHUBAB AI 오류 정보",report))
                                        status="AI 오류 정보 복사됨"
                                    }) { Text("AI 오류 정보 복사") }
                                }
                            }
                            if (!editingVocoder) sourceInfo()
                            if (selectedTab != null && !editingVocoder) GuideEntry {
                                guideScreen = guideIdFor(selectedTab)
                            }
                            if (status.isNotBlank() && status!="오디오·동영상 파일을 여세요" && (!editingVocoder || status != "마지막 세션을 복원했습니다.")) Text(status,style=MaterialTheme.typography.bodySmall)
                            if (busy) TextButton(::cancelTask) { StudioActionLabel("작업 취소") }
                            when(selectedTab) {
                                null -> {
                                    FinishedSongPanel(fx.master,fx.post,effects.enabled,effects.quality,effects.post,
                                        reverbTarget = if (originalMix != null && fx.post.target == FxTarget.VOCAL)
                                            LocalStudioLanguage.current.primary("원곡","Original song")
                                        else LocalStudioLanguage.current.primary(fx.post.target.label,studioEnglish(fx.post.target,fx.post.target.label)),
                                        reverbHasTarget = fx.post.target != FxTarget.BACKING || backing != null,
                                        boost=fx.originalBoost,stemAvailable=boostSource!=null,
                                        bassState=boostState(true),drumState=boostState(false),
                                        canImportStem=!busy && boostSource!=null,
                                        bassOverride=originalBassUri!=null,drumOverride=originalDrumsUri!=null,
                                        changeBoost={ next ->
                                            compare(false)
                                            if ((!fx.originalBoost.bassOn && next.bassOn) || (!fx.originalBoost.drumsOn && next.drumsOn))
                                                effects=effects.copy(enabled=true)
                                            change(fx.copy(originalBoost=next))
                                        },
                                        importStem={ bass -> openingBassStem=bass; openBoostStem.launch(arrayOf("audio/*")) },
                                        clearStem={ bass ->
                                            if (bass) originalBassUri=null else originalDrumsUri=null
                                            setBoostStem(bass,null)
                                        },
                                        openGuide = { guideScreen = "finish" },
                                        openFx = { tab=WorkTab.FX },
                                        enableOverall = { compare(false); updateEffects(effects.copy(enabled=true)) },
                                        songSpeed = songPlaybackSpeed(fx.songSpeed),
                                        updateSpeed = { speed -> compare(false); change(fx.copy(songSpeed=speed)) },
                                        updateMaster = { next, arm ->
                                            compare(false)
                                            if (arm) effects = effects.copy(quality=true)
                                            change(fx.copy(master=next))
                                        },
                                        updateReverb = { next, arm ->
                                            compare(false)
                                            if (arm) effects = effects.copy(post=true)
                                            change(fx.copy(post=next))
                                        })
                                    SongControls(SongTempo(songPlaybackSpeed(fx.songSpeed).toDouble(),fx.songKeepPitch,fx.songBpm), result?.bpm, length.toDouble()/rate) { t ->
                                        compare(false); change(fx.copy(songSpeed=t.factor.toFloat(),songKeepPitch=t.keepPitch,songBpm=t.originalBpm))
                                    }
                                    StudioButton("AI 음원 분리", !busy) { splitOpen=true }
                                    EffectToggle16("전체 효과", effects.enabled) {
                                        compare(false)
                                        updateEffects(effects.copy(enabled=it))
                                    }
                                    WorkspaceGrid16(visibleTabs, effects) { tab=it }
                                    if (WorkTab.MIX !in visibleTabs) StudioButton("믹싱",true) { tab=WorkTab.MIX }
                                    TextButton({ supportOpen=true }, Modifier.fillMaxWidth()) {
                                        val lang=LocalStudioLanguage.current
                                        Column(horizontalAlignment=Alignment.CenterHorizontally) {
                                            Text(lang.primary("개발 기부","Support Development"))
                                            lang.secondary("Support Development")?.let { Text(it,style=MaterialTheme.typography.labelSmall) }
                                        }
                                    }
                                }
                                WorkTab.VOICE -> {
                                    if (!editingVocoder) {
                                        VocalMenu(voiceOn = effects.voice, openVocoder = { vocoderPage=0; vocoderOpen=true },
                                            openEq = { eqTarget=EqTarget.VOCAL; tab=WorkTab.EQ },
                                            openFx = { tab=WorkTab.FX }, openQuality = { tab=WorkTab.SOUND },
                                            openMix = { tab=WorkTab.MIX }, openMidi = { tab=WorkTab.MIDI })
                                        VocalTimedShortcuts {
                                            postCard=if(it==VocalTimedFx.MUFFLE) VOCAL_MUFFLE_CARD else VOCAL_DOUBLE_CARD
                                            tab=WorkTab.FX
                                        }
                                    } else {
                                        if (!fixedVocoderHeader) vocoderPanel(true)
                                        vocoderPanel(false)
                                        if (vocoderPage == 4) sourceInfo()
                                        if (vocoderPage == 0) TextButton({ guideScreen = "voice" }) { Text("사용법") }
                                    }
                                    val activeEffects=activeEffectSummary(effects.applyTo(fx))
                                    if ((!editingVocoder || vocoderPage == 4) && activeEffects.isNotEmpty()) Text(activeEffects,color=controlAccent(),
                                        style=MaterialTheme.typography.labelMedium)
                                    if (expert && editingVocoder && vocoderPage == 0 && vocoderSlot == 0) {
                                    ExpertSection("보코더 1 · 목소리 변환 방식", reset = {
                                        val defaults = Fx(bypass = true)
                                        change(fx.withVoicePrimary(enabled=false).copy(conversion = defaults.conversion, scene = null,
                                            vocoder = defaults.vocoder, carrier = defaults.carrier, bands = defaults.bands))
                                    }) {
                                        EnginePanel(fx, { next ->
                                            compare(false)
                                            if (!next.bypass && !effects.voice) effects = effects.copy(voice=true)
                                            change(if (next.conversion.engine != fx.conversion.engine) next.withVoicePrimary(enabled=true) else next)
                                        }) { compare(false) }
                                    }
                                    ExpertSection("보코더 1 · 기존 음색 세부 설정", reset = {
                                        val defaults = Fx()
                                        change(fx.copy(smear=defaults.smear,tone=defaults.tone,space=defaults.space,grain=defaults.grain,
                                            synth=defaults.synth,spectral=defaults.spectral,granular=defaults.granular,formant=defaults.formant,
                                            harmonic=defaults.harmonic,diffusion=defaults.diffusion,clean=defaults.clean,
                                            suppression=defaults.suppression,resynthesis=defaults.resynthesis,hybrid=defaults.hybrid,
                                            softness=defaults.softness))
                                    }) {
                                        if (fx.conversion.engine == VoiceEngine.LEGACY && !fx.bypass) {
                                            TextureControls(fx, ::change)
                                        } else {
                                            Text("기존 질감 설정은 기존 음색 모드에서 작동합니다.")
                                            StudioOutlinedButton({
                                                compare(false)
                                                effects = effects.copy(voice=true)
                                                change(fx.withVoicePrimary(enabled=true).copy(bypass = false, wet = 1f, scene = null,
                                                    conversion = fx.conversion.copy(engine = VoiceEngine.LEGACY)))
                                            }) { Text("기존 음색 모드 켜기") }
                                        }
                                    }
                                    }
                                    if (editingVocoder && originalMix!=null &&
                                        (fx.conversion.dictionVeil || fx.voiceSlots.any { it?.conversion?.dictionVeil==true })) {
                                        Text("멜로디 베일 신스는 분리한 보컬에서만 작동해요.",style=MaterialTheme.typography.bodySmall)
                                    }
                                    if (!editingVocoder) VocoderOutputShortcuts(fx.master, effects.quality, effects.enabled,
                                        updateMaster = { compare(false); change(fx.copy(master=it)) },
                                        setQuality = { compare(false); updateEffects(effects.copy(quality=it)) },
                                        openEq = { eqTarget=EqTarget.MASTER; tab=WorkTab.EQ },
                                        openPost = { index -> postCard=index; tab=WorkTab.FX })
                                }
                                WorkTab.EQ -> StudioSection("이퀄라이저") {
                                    EffectToggle16("이퀄라이저", effects.eq) { updateEffects(effects.copy(eq=it)) }
                                    StudioChoices(EqTarget.entries.map { it to it.label },eqTarget) { eqTarget=it }
                                    val track=when(eqTarget) {
                                        EqTarget.MASTER -> fx.master.eq
                                        EqTarget.VOCAL -> fx.vocalFilter
                                        EqTarget.BACKING -> fx.backingFilter
                                    }
                                    fun update(p: TrackSettings) = change(when(eqTarget) {
                                        EqTarget.MASTER -> fx.copy(master=fx.master.copy(eq=p))
                                        EqTarget.VOCAL -> fx.copy(vocalFilter=p)
                                        EqTarget.BACKING -> fx.copy(backingFilter=p)
                                    })
                                    Row(verticalAlignment=Alignment.CenterVertically) {
                                        Text("대역별 설정",Modifier.weight(1f),style=MaterialTheme.typography.labelMedium)
                                        ResetIcon({ update(TrackSettings()) },"이퀄라이저 초기화")
                                    }
                                    EqGraph(track,rate)
                                    if (expert) {
                                        TrackControls(track,rate,::update)
                                        NamedPreset("eq",scopedPresets,{ encodeTrack(track) }) { update(decodeTrack(it)) }
                                    } else EasyEq(fx,track,::update,::change)
                                }
                                WorkTab.SOUND -> StudioSection("음질 개선",reset={ change(fx.copy(master=MasterSettings(eq=fx.master.eq))) }) {
                                    EffectToggle16("음질 개선", effects.quality) {
                                        compare(false)
                                        updateEffects(effects.copy(quality=it))
                                    }
                                    MasterPanel(fx.master, effects.enabled && effects.quality && !originalComparison) {
                                        compare(false)
                                        change(fx.copy(master=it))
                                    }
                                }
                                WorkTab.BASS -> StudioSection("베이스 추가",reset={
                                    change(fx.copy(rhythm=fx.rhythm.copy(bass=initialSettings().rhythm.bass)))
                                }) {
                                    EffectToggle16("새 베이스 추가", effects.bass) { updateEffects(effects.copy(bass=it)) }
                                    EffectToggle16("기존 베이스 억제", effects.reduceBass) { updateEffects(effects.copy(reduceBass=it)) }
                                    Level("베이스 억제 강도", fx.reduction.bass) { change(fx.copy(reduction=fx.reduction.copy(bass=it))) }
                                    if (expert) ReductionControl16("저역 범위",fx.reduction.bassHz,50f..300f,"Hz") {
                                        change(fx.copy(reduction=fx.reduction.copy(bassHz=it)))
                                    }
                                    if(expert) guidePanel(true)
                                    BassPanel(fx.rhythm,expert,songGuide,followMessage()) { updated ->
                                        if((updated.bass.mode!=fx.rhythm.bass.mode && updated.bass.mode!=FollowMode.FREE) || (updated.bass.bus.boostOn && !fx.rhythm.bass.bus.boostOn)) {
                                            compare(false); updateEffects(effects.copy(enabled=true,bass=true))
                                        }
                                        change(fx.copy(rhythm=updated))
                                    }
                                    StudioButton("베이스 단독 미리 듣기",!busy && fx.rhythm.bass.strength>0f) { auditionRhythm("베이스") }
                                    if (expert) NamedPreset("bass",scopedPresets,{ encodeRhythm(fx.rhythm) }) {
                                        val saved=decodeRhythm(it)
                                        change(fx.copy(rhythm=fx.rhythm.copy(bpm=saved.bpm,bass=saved.bass)))
                                    }
                                }
                                WorkTab.BEAT -> StudioSection("비트 추가",reset={
                                    change(fx.copy(rhythm=fx.rhythm.copy(beat=initialSettings().rhythm.beat)))
                                }) {
                                    EffectToggle16("새 비트 추가", effects.beat) { updateEffects(effects.copy(beat=it)) }
                                    EffectToggle16("기존 드럼 억제", effects.reduceDrums) { updateEffects(effects.copy(reduceDrums=it)) }
                                    Text("타격음을 줄이는 필터입니다. 드럼 스템을 분리하거나 완전히 제거하지는 않습니다.",style=MaterialTheme.typography.bodySmall)
                                    if(fx.rhythm.beat.mode==FollowMode.FREE && songGuide?.available(FollowMode.GRID,false)==true) {
                                        val originalTempo=activePulse?.bpm ?: sourceMatch?.bpm
                                        val varying=if(result?.rhythmPulse?.varying==true) " · 변동 템포" else ""
                                        if(originalTempo!=null) Text("원곡 추정 · $originalTempo BPM$varying / 추가 비트 · ${fx.rhythm.bpm} BPM")
                                        TextButton({
                                            change(fx.copy(rhythm=fx.rhythm.copy(bpm=originalTempo ?: fx.rhythm.bpm,
                                                beat=fx.rhythm.beat.copy(mode=FollowMode.GRID))))
                                        }) { Text("원곡 박자에 맞추기") }
                                    }
                                    Level("드럼 억제 강도",fx.reduction.drum) { change(fx.copy(reduction=fx.reduction.copy(drum=it))) }
                                    if (expert) ExpertSection("타격음 억제 세부 설정") {
                                        val p = fx.reduction
                                        DrumControls16(p) { change(fx.copy(reduction=it)) }
                                    }
                                    if(expert) guidePanel(false)
                                    BeatPanel(fx.rhythm,expert,songGuide,followMessage(),if(playing && rate>0) displayedBeatStep(fx.rhythm,activeGuide,position.toDouble()/rate) else -1) { updated ->
                                        if((updated.beat.mode!=fx.rhythm.beat.mode && updated.beat.mode!=FollowMode.FREE) || (updated.beat.bus.boostOn && !fx.rhythm.beat.bus.boostOn)) {
                                            compare(false); updateEffects(effects.copy(enabled=true,beat=true))
                                        }
                                        change(fx.copy(rhythm=updated))
                                    }
                                    Row(Modifier.fillMaxWidth()) {
                                        for(part in listOf("비트","킥","스네어",if (RecordedKit.active != null && fx.rhythm.beat.pattern.ride) "라이드" else "하이햇")) TextButton({ auditionRhythm(part) },
                                            Modifier.weight(1f),enabled=!busy && fx.rhythm.beat.strength>0f,contentPadding=PaddingValues(0.dp)) { Text("▶ $part") }
                                    }
                                    if(expert && fx.rhythm.beat.mode==FollowMode.SOURCE &&
                                        backing==null && NaturalKickPreview.supports(originalMix) &&
                                        songGuide?.tracks?.getOrNull(1)?.isNotEmpty()==true) {
                                        Text("어쿠스틱 킥 추가 비교 · 첫 킥 주변 최대 8초 · 저장에는 적용되지 않아요.",
                                            style=MaterialTheme.typography.bodySmall)
                                        Row(Modifier.fillMaxWidth()) {
                                            TextButton({ auditionNaturalKick(false) },Modifier.weight(1f),enabled=!busy) { Text("원곡") }
                                            TextButton({ auditionNaturalKick(true) },Modifier.weight(1.4f),enabled=!busy) { Text("원곡 + 킥") }
                                            TextButton({ midiPlayer.stop() },Modifier.weight(1f),enabled=!busy) { Text("정지") }
                                        }
                                    }
                                    if (expert) NamedPreset("beat",scopedPresets,{ encodeRhythm(fx.rhythm) }) {
                                        val saved=decodeRhythm(it)
                                        change(fx.copy(rhythm=fx.rhythm.copy(bpm=saved.bpm,beat=saved.beat)))
                                    }
                                }
                                WorkTab.SPATIAL, WorkTab.FX -> StudioSection("음향 효과",
                                    reset={ compare(false); change(fx.copy(post=PostSettings())) }) {
                                    EffectToggle16("후단 효과",effects.post) {
                                        compare(false)
                                        updateEffects(effects.copy(post=it,enabled=effects.enabled || it))
                                    }
                                    if (originalComparison) Text(LocalStudioLanguage.current.primary(
                                        "원본 듣기 중 · 효과 편집 시 적용음으로 전환합니다.",
                                        "Listening to original · editing switches to processed playback."),
                                        style=MaterialTheme.typography.bodySmall)
                                    PostPanel(fx.post,routeEnabled=effects.enabled && effects.post,
                                        chopTempo=(fx.songBpm ?: fit?.bpm ?: fx.rhythm.bpm).coerceIn(40,240),
                                        canVocalOnlyFx=vocal!=null && originalMix==null,
                                        openIsolatedVocal=if(!busy) ({ openSoloVocal.launch(types) }) else null,
                                        currentVocalSeconds={ player.position.toDouble()/rate },
                                        vocalDuration=vocal?.let { it.frames.toDouble()/it.sampleRate } ?: 0.0,
                                        loopVocalSeconds=loopA?.let { start -> loopB?.let { end ->
                                            start.toDouble()/rate to end.toDouble()/rate
                                        } },
                                        wholeSong=originalMix!=null, hasBacking=backing!=null,
                                        selectedCard=postCard, selectCard={ postCard=it }) {
                                        compare(false)
                                        if ((!fx.post.chopOn && it.chopOn) || (!fx.post.crushOn && it.crushOn) ||
                                            (!fx.post.muffle.enabled && it.muffle.enabled) ||
                                            (!fx.post.doubleTrack.enabled && it.doubleTrack.enabled)) {
                                            effects=effects.copy(enabled=true,post=true)
                                        }
                                        change(fx.copy(post=it))
                                    }
                                    if (expert) PostOrderPanel(fx.post) { compare(false); change(fx.copy(post=it)) }
                                }
                                WorkTab.SFX, WorkTab.TIMELINE, WorkTab.LIBRARY -> StudioSection(
                                    selectedTab.label) {
                                    EffectToggle16("삽입 음원",effects.clips) { updateEffects(effects.copy(clips=it)) }
                                    StudioButton("내 효과음 불러오기", !busy) { openClip.launch(types) }
                                    if (selectedTab != WorkTab.TIMELINE) {
                                        libraryDraft?.let { draft ->
                                            Text(draft.name,style=MaterialTheme.typography.labelLarge)
                                            Row {
                                                TextButton({ previewClip(draft) },enabled=!busy) { Text("▶ 미리 듣기") }
                                                TextButton({ midiPlayer.stop() }) { Text("정지") }
                                                TextButton({ insertClip(draft) },enabled=current!=null && !busy && position<length) { Text("현재 위치에 삽입") }
                                            }
                                        }
                                        Text("합성 효과음 · 현장 녹음 / Synthesized & recorded")
                                        var soundQuery by rememberSaveable { mutableStateOf("") }
                                        OutlinedTextField(value = soundQuery, onValueChange = { soundQuery = it },
                                            label = { Text("효과음 검색 / Search sounds") }, singleLine = true,
                                            modifier = Modifier.fillMaxWidth())
                                        val categories = listOf("전체 / All", "음악 / Music", "자연 / Nature", "사람 / Human", "일상 / Everyday", "공간 / Ambience")
                                        var soundCategory by rememberSaveable { mutableStateOf(0) }
                                        listOf(categories).forEach { pair ->
                                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                pair.forEach { category ->
                                                    val index = categories.indexOf(category)
                                                    TextButton(onClick = { soundCategory = index }) {
                                                        Text(if (soundCategory == index) "✓ $category" else category)
                                                    }
                                                }
                                            }
                                        }
                                        TextButton(onClick = { favoritesOnly = !favoritesOnly }) {
                                            Text(if (favoritesOnly) "★ 즐겨찾기만 / Favorites only" else "☆ 즐겨찾기 / Favorites (${favoriteSounds.size})")
                                        }
                                        TextButton(onClick = { recentOnly = !recentOnly }) {
                                            Text(if (recentOnly) "✓ 최근 사용 / Recent" else "최근 사용 / Recent (${recentSounds.size})")
                                        }
                                        val matches = BuiltinSounds.catalog.filter {
                                            (!favoritesOnly || it.id in favoriteSounds) &&
                                            (!recentOnly || it.id in recentSounds) &&
                                            (soundCategory == 0 || BuiltinSounds.category(it.id) == soundCategory) &&
                                                (it.name.contains(soundQuery.trim(), ignoreCase = true) || it.id.contains(soundQuery.trim(), ignoreCase = true))
                                        }
                                        val orderedMatches = if (recentOnly) matches.sortedBy { recentSounds.indexOf(it.id) } else matches
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text("${matches.size} / ${BuiltinSounds.catalog.size}")
                                            TextButton(onClick = {
                                                soundQuery = ""
                                                soundCategory = 0
                                                favoritesOnly = false
                                                recentOnly = false
                                            }) { Text("필터 초기화 / Clear filters") }
                                        }
                                        if (matches.isEmpty()) Text("검색 결과 없음 / No results")
                                        orderedMatches.chunked(3).forEach { group ->
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                group.forEach { entry ->
                                                    Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally) {
                                                        val selected = libraryDraft?.source == "shubab-sfx:${entry.id}"
                                                        ApprovedTile(entry.name.substringBefore(" / "),entry.name.substringAfter(" / "),
                                                            Modifier.fillMaxWidth(),selected=selected,enabled=!busy,
                                                            state="${entry.seconds}s",onClick={
                                                                task("효과음 준비 중", stopPlayback = false) {
                                                                    val audio = read(Uri.parse("shubab-sfx:${entry.id}"))
                                                                    libraryDraft = TimelineClip(nextClipId++, entry.name, audio, 0.0, source="shubab-sfx:${entry.id}")
                                                                    "효과음이 준비되었습니다."
                                                                }
                                                            }) { SoundLibraryGlyph(entry.id.removePrefix("field-")) }
                                                        if (selected) libraryDraft?.let { draft ->
                                                            Row {
                                                                TextButton({ previewClip(draft) },Modifier.weight(1f),contentPadding=PaddingValues(0.dp)) { Text("듣기") }
                                                                TextButton({ insertClip(draft) },Modifier.weight(1f),enabled=current!=null && position<length,contentPadding=PaddingValues(0.dp)) { Text("삽입") }
                                                            }
                                                        }
                                                        TextButton(onClick = {
                                                            favoriteSounds = if (entry.id in favoriteSounds) favoriteSounds - entry.id else favoriteSounds + entry.id
                                                            soundPreferences.edit().putStringSet("favorites", favoriteSounds.toSet()).apply()
                                                        },contentPadding=PaddingValues(horizontal=2.dp)) {
                                                            Text(if(entry.id in favoriteSounds) "★ 즐겨찾기" else "☆ 즐겨찾기",style=MaterialTheme.typography.labelSmall)
                                                        }
                                                    }
                                                }
                                                repeat(3-group.size) { Spacer(Modifier.weight(1f)) }
                                            }
                                        }
                                    }
                                    if (selectedTab != WorkTab.TIMELINE) {
                                        StudioButton("특수효과 타임라인", true) { tab=WorkTab.TIMELINE }
                                    } else {
                                        StudioButton("사운드 라이브러리", true) { tab=WorkTab.LIBRARY }
                                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                        val historyVersion = clipHistoryVersion
                                        TextButton(onClick={ undoClips(false) }, enabled=historyVersion >= 0 && clipUndo.isNotEmpty()) { Text("실행 취소 / Undo") }
                                        TextButton(onClick={ undoClips(true) }, enabled=historyVersion >= 0 && clipRedo.isNotEmpty()) { Text("다시 실행 / Redo") }
                                    }
                                    ClipList16(fx.clips,vocal,backing,length.toDouble()/rate,position.toDouble()/rate,{ seek((it*rate).toInt()) },fx.stems,{ change(fx.copy(stems=it)) }, { nextClipId++ }, { finishClipDrag(); dragSnapshot = fx.clips }, { finishClipDrag() }) { change(fx.copy(clips=it)) }
                                    }
                                }
                                WorkTab.MIX -> {
                                    Mixer16(vocal, backing, vocalName, backingName, fx, !busy,
                                        change = ::change, openVocal = { openVocal.launch(types) },
                                        openBacking = { openBacking.launch(types) },
                                        removeVocal = {
                                            player.stop(); vocal = null; vocalUri = null; vocalName = null; originalMix = null
                                            sourceChanged(); player.seek(0)
                                        },
                                        removeBacking = ::removeBackingTrack,
                                        preview = { if (!player.playing) togglePlay() },
                                        export = { exportChoices=true })
                                    StudioSection("믹싱 설정", reset = {
                                        change(fx.copy(vocal = 1f, backing = .7f, stems = StemSwitches(),
                                            vocalFilter = TrackSettings(), backingFilter = TrackSettings()))
                                    }) {
                                        var selected by rememberSaveable { mutableIntStateOf(0) }
                                        StudioOutlinedButton({ change(fx.copy(vocal = 1f, backing = 1f, stems = StemSwitches())) }, enabled = backing != null) {
                                            Text("원래 레벨로 합치기")
                                        }
                                        if (expert) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                StudioFilterChip(selected == 0, { selected = 0 }, { Text("보컬") })
                                                StudioFilterChip(selected == 1, { selected = 1 }, { Text("반주") })
                                            }
                                            TrackControls(if (selected == 0) fx.vocalFilter else fx.backingFilter, rate) {
                                                change(if (selected == 0) fx.copy(vocalFilter = it) else fx.copy(backingFilter = it))
                                            }
                                        }
                                    }
                                }
                                WorkTab.ANALYSIS -> StudioSection("곡 분석") {
                                    Text("멜로디 · 코드 · 조성 · 추정 BPM")
                                    guideAnalysis?.rhythmPulse?.let { base ->
                                        val now=activePulse ?: base
                                        Text("원곡 박자 · ${now.bpm} BPM" + if(tempoChoice!=0) " (수동)" else " (자동)")
                                        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                            for ((mode,label) in listOf(-1 to "÷2",0 to "자동",1 to "×2")) {
                                                StudioFilterChip(tempoChoice==mode,
                                                    { if(!busy && SourceBeatGrid.adjust(base,mode)!=null) {
                                                        tempoChoice=mode
                                                        player.settings=renderSettings()
                                                    } }, { Text(label) }, enabled=!busy && SourceBeatGrid.adjust(base,mode)!=null)
                                            }
                                        }
                                        TextButton({ snapLoop=!snapLoop },enabled=activeGuide?.beats?.isNotEmpty()==true) {
                                            Text("A–B 반복 박자 맞춤 · "+if(snapLoop) "켜짐" else "꺼짐")
                                        }
                                        val first=now.downbeatIndex?.let{now.beats.getOrNull(it)}
                                        if(first!=null) Text("첫 마디 추정 · "+java.lang.String.format(java.util.Locale.US,"%.2f초",first))
                                    }
                                    StudioButton("다시 분석", current != null && !busy) { analyze() }
                                    result?.let { analysis ->
                                        val score = analyzedScore(analysisName,requireNotNull(effectiveTiming(analysis)))
                                        StudioButton("악보·코드 PDF 저장",!busy && score.hasContent) { exportScore(score) }
                                        AnalysisPanel(requireNotNull(effectiveTiming(analysis)))
                                    }
                                }
                                WorkTab.MIDI -> {
                                    StudioSection("멜로디와 코드 분석") {
                                        Text("목소리와 악기 분석은 한 번에 한 음인 단선율을 대상으로 합니다.")
                                        StudioButton(::analyze, enabled = current != null && !busy) { StudioActionLabel("목소리·코드 분석") }
                                        StudioOutlinedButton({ openInstrument.launch(types) }, enabled = !busy) { StudioActionLabel("악기 파일에서 멜로디 추출") }
                                        StudioOutlinedButton({ openMidi.launch(arrayOf("audio/midi", "audio/x-midi", "application/octet-stream")) },
                                            enabled = !busy) { Text("MIDI 파일 불러오기") }
                                        val notes = importedMidi ?: result?.notes.orEmpty()
                                        if (notes.isNotEmpty()) {
                                            val lang = LocalStudioLanguage.current
                                            Text(lang.primary("음표 ${notes.size}개 · ${timestamp(notes.maxOf { it.end })}", "${notes.size} notes · ${timestamp(notes.maxOf { it.end })}"))
                                            if (current != null) StudioOutlinedButton({ useMidi = !useMidi }, enabled = !busy) {
                                                StudioActionLabel(if (useMidi) lang.primary("곡 재생으로 전환","Switch to song") else lang.primary("MIDI 전체 듣기","Full MIDI"))
                                            }
                                            val supportsMidi = fx.conversion.engine in listOf(VoiceEngine.CLASSIC, VoiceEngine.EXTERNAL,
                                                VoiceEngine.VOCODER_11)
                                            if (supportsMidi && current != null) {
                                                StudioOutlinedButton({
                                                    runCatching { MidiPitch.from(notes) }
                                                        .onSuccess {
                                                            compare(false)
                                                            change(fx.copy(midiPitch = it, bypass = false))
                                                            status = "MIDI 음정으로 보코더를 제어합니다."
                                                        }
                                                        .onFailure { status = it.message ?: "MIDI 음정 제어 오류" }
                                                }, enabled = !busy) { Text("이 MIDI로 보코더 제어") }
                                            }
                                            if (fx.midiPitch != null) TextButton({
                                                change(fx.copy(midiPitch = null))
                                                status = "MIDI 음정 제어 해제"
                                            }) { Text("MIDI 음정 제어 끄기") }
                                        }
                                        importedMidi?.let { imported ->
                                            StudioButton("불러온 MIDI 악보 PDF 저장",!busy && imported.isNotEmpty()) {
                                                exportScore(importedScore(importedMidiName,imported))
                                            }
                                            Text("MIDI의 음표를 간이 악보로 저장합니다. 코드 진행은 곡 분석 결과에서 저장할 수 있어요.",
                                                style=MaterialTheme.typography.bodySmall)
                                        }
                                        result?.let { analysis ->
                                            if (importedMidi != null) Text("아래는 별도로 분석한 오디오 결과입니다.")
                                            val score = analyzedScore(analysisName,requireNotNull(effectiveTiming(analysis)))
                                            StudioButton("악보·코드 PDF 저장",!busy && score.hasContent) { exportScore(score) }
                                            StudioButton({ midi.launch("Shubab-melody.mid") }, enabled = !busy && analysis.notes.isNotEmpty()) {
                                                Text("추출한 MIDI 저장")
                                            }
                                            AnalysisPanel(requireNotNull(effectiveTiming(analysis)))
                                        }
                                    }
                                }
                            }
                            if (selectedTab == WorkTab.ANALYSIS || selectedTab == WorkTab.MIDI) savedScoreUri?.let { file ->
                                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                    TextButton({ openSavedScore(file,false) }) { Text("저장한 PDF 열기") }
                                    TextButton({ openSavedScore(file,true) }) { Text("PDF 공유") }
                                }
                            }
                            if (editingVocoder && vocoderPage == 3) {
                                NamedPreset("voice",scopedPresets,{ Presets.encode(fx) }) {
                                    val saved=Presets.decode(it)
                                    compare(false)
                                    val restored=Presets.restoreVoice(fx,saved)
                                    if (!restored.bypass) effects = effects.copy(voice=true)
                                    change(restored)
                                }
                                PresetPanel {
                                    compare(false)
                                    effects = effects.copy(voice=true)
                                    change(Presets.classic(fx.withVoicePrimary(enabled=true))
                                        .copy(character=VoiceCharacter(),scene=VoiceScene.CLASSIC.name))
                                    status="클래식 보코더 적용"
                                }
                            }
                        }
                        }
                        StudioBottomBar(selectedTab == null, !busy, current != null && !busy,
                            home={ vocoderOpen=false; tab=null; homeScrollScope.launch { contentScroll.scrollTo(0) } }, importAudio={ importChoiceOpen=true },
                            files={ toolsOpen=true }, export={ exportChoices=true })
                    }
                }
            }
            if (aiChatOpen) AiPanel(ChatHost(originalMix ?: vocal ?: backing,boostSource!=null,fx,effects,busy,playing,originalComparison,
                ::togglePlay,::compare,{openMix.launch(types)},aiChatOpen,{aiChatOpen=false},
                AiTracks(originalMix,vocal.takeIf { originalMix==null },backing,boostStem(true)?.audio,boostStem(false)?.audio),
                listOf(originalMix!=null,vocalUri,backingUri).joinToString("\u0000"),
                musicStatus={
                    val target=backing ?: vocal
                    AiMusicStatus(aiMusicSnapshot?.takeIf{it.source===target}?.music?.let(::effectiveTiming),analysisError)
                },genreUri=if(originalMix!=null) vocalUri else backingUri ?: vocalUri,
                stopSong={player.stop();midiPlayer.stop()},
                previewPositionSeconds={player.position.toDouble()/rate},openGuideScreen={ id ->
                    when{
                        id.startsWith("manual:")->guideScreen=id.substringAfter(':')
                        id=="voice"->{tab=WorkTab.VOICE;vocoderSlot=0;vocoderPage=0;vocoderOpen=true}
                        id=="start"->importChoiceOpen=true
                        id=="split"->{
                            splitInput=originalMix?.let { mix ->
                                vocalUri?.let { uri -> SplitInput(uri,vocalName?:mixTitle,null,mix.frames.toDouble()/mix.sampleRate) }
                            }
                            splitOpen=true
                        }
                        id=="export" && current!=null->exportChoices=true
                        id=="files"->toolsOpen=true
                        id=="finish"||id=="play"->{tab=null;homeScrollScope.launch{contentScroll.scrollTo(0)}}
                        else->{
                            val target=when(id){
                                "eq"->WorkTab.EQ;"sound"->WorkTab.SOUND;"bass"->WorkTab.BASS;"beat"->WorkTab.BEAT
                                "mix"->WorkTab.MIX;"fx"->WorkTab.FX;"sfx"->WorkTab.SFX
                                "library"->WorkTab.LIBRARY;"timeline"->WorkTab.TIMELINE
                                "analysis"->WorkTab.ANALYSIS;"midi"->WorkTab.MIDI;else->null
                            }
                            if(target==null)guideScreen=id else tab=target
                        }
                    }
                },renderPlan=::renderSettings){ next, flags ->
                compare(false); effects=flags; change(next,recordManual=false)
            })
            if (importChoiceOpen) StudioDialog(onDismissRequest={importChoiceOpen=false},
                title={ Text(LocalStudioLanguage.current.primary("어떤 음원을 열까요?","What are you opening?")) },
                text={
                    Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        StudioButton("완성곡 불러오기",!busy) { importChoiceOpen=false; openMix.launch(types) }
                        StudioButton("보컬만 불러오기",!busy) { importChoiceOpen=false; openSoloVocal.launch(types) }
                        StudioButton("반주만 불러오기",!busy) { importChoiceOpen=false; openSoloBacking.launch(types) }
                    }
                },
                confirmButton={ TextButton({importChoiceOpen=false}) { StudioActionLabel("닫기") } })
            if (splitOpen) StudioDialog(onDismissRequest={ splitOpen=false },title={ Text("AI 음원 분리") },
                text={
                    Column(Modifier.heightIn(max=390.dp).verticalScroll(rememberScrollState())) {
                        GuideEntry { guideScreen = "split" }
                        StudioButton("분리할 파일 선택", !busy) { chooseSplit.launch(types) }
                        splitInput?.let { input ->
                            Text(input.name)
                            Text("길이 · " + (input.seconds?.let(::timestamp) ?: "확인할 수 없음"))
                            Text("크기 · " + (input.bytes?.let { "${it / 1024} KB" } ?: "확인할 수 없음"))
                        }
                        EffectToggle16("저메모리 모드", lowMemory, !busy) { lowMemory=it }
                        Text("방식 · Kim Vocal 2 / ONNX")
                        Text("저장 폴더 · ${stemStorage.path(stemFolder)}")
                        StudioButton("분리 저장 폴더 선택", !busy) { folderPicker.launch(stemFolder) }
                        if (splitting) {
                            Text(status)
                            TextButton(::cancelTask) { StudioActionLabel("분리 취소") }
                        }
                        (splitResult ?: savedStems)?.let { saved ->
                            Text("저장된 결과 · ${saved.path}")
                            StudioButton("믹서로 불러오기", !busy) { splitOpen=false; loadStems(saved) }
                        }
                    }
                },
                confirmButton={ StudioButton({
                    if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED &&
                        !scopedPresets.getBoolean("requested-notifications",false)) {
                        scopedPresets.edit().putBoolean("requested-notifications",true).apply()
                        notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                    } else split(lowMemory)
                }, enabled=canSplit) { StudioActionLabel("분리 시작") } },
                dismissButton={ TextButton({ splitOpen=false }) { StudioActionLabel("닫기") } })
            if (toolsOpen) StudioDialog(onDismissRequest={ toolsOpen=false },title={ Text("파일과 작업 설정") },
                text={
                    Column(Modifier.heightIn(max=420.dp).verticalScroll(rememberScrollState())) {
                        GuideEntry { guideScreen = "files" }
                        ExpertSection(LocalStudioLanguage.current.primary("음원 · 글꼴 라이선스", "Audio and font credits")) {
                            val credits=remember { listOf("ESC-10","Pretendard","Sonic").joinToString("\n\n") { name ->
                                assets.open("licenses/$name.txt").bufferedReader().use { it.readText() }
                            } }
                            Text(credits,style=MaterialTheme.typography.bodySmall)
                        }
                        StudioSection(LocalStudioLanguage.current.primary("언어", "Language")) {
                            Column(Modifier.fillMaxWidth(), verticalArrangement=Arrangement.spacedBy(4.dp)) {
                                StudioLanguage.entries.forEach { option ->
                                    StudioFilterChip(selected=language==option,modifier=Modifier.fillMaxWidth(),onClick={
                                        language=option
                                        scopedPresets.edit().putString("language",option.name).apply()
                                    }, label={ StudioActionLabel(if(language==option) "✓ ${option.title}" else option.title) })
                                }
                            }
                        }
                        StudioSection("불러오기·AI 분리") {
                            StudioButton("AI 보컬·반주 분리",!busy) { toolsOpen=false; splitOpen=true }
                            StudioButton("목소리 파일 따로 열기", !busy) { openVocal.launch(types) }
                            StudioButton("반주 파일 따로 열기", !busy) { openBacking.launch(types) }
                            Text("분리 저장 폴더· ${stemStorage.path(stemFolder)}")
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                StudioOutlinedButton({ folderPicker.launch(stemFolder) },enabled = !busy) {
                                    Text("폴더 선택")
                                }
                                if (Build.VERSION.SDK_INT >= 29) StudioOutlinedButton({
                                    stemStorage.folder = null; stemFolder = null
                                },enabled = !busy) { Text("기본 Music/SHUBAB 사용") }
                            }
                            savedStems?.let { saved ->
                                Text("저장 폴더· ${saved.path}")
                                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    StudioOutlinedButton({ runCatching { stemStorage.openFolder(saved) }.onFailure {
                                        status = "폴더 열기 오류"
                                    } }) { Text("폴더 열기") }
                                    StudioOutlinedButton({ runCatching { stemStorage.share(saved) }.onFailure {
                                        status = "공유 오류"
                                    } }) { Text("분리 파일 공유") }
                                }
                            }
                            StudioOutlinedButton(::removeBackingTrack,
                                enabled = backing != null && !busy) { Text("반주 빼기") }
                            }
                        StudioSection("프로젝트") {
                            StudioButton("현재 프로젝트 저장",current != null && !busy) {
                                task("프로젝트 저장 중", stopPlayback=false) {
                                    val serialized=projectSnapshot()
                                    withContext(Dispatchers.IO) { check(projects.edit().putString("last",serialized).commit()) }
                                    "현재 프로젝트를 이 기기에 저장했습니다."
                                }
                            }
                            StudioButton("마지막 프로젝트 열기", projects.contains("last") && !busy) {
                                task("프로젝트 불러오는 중") {
                                    restoreProject(requireNotNull(projects.getString("last",null)))
                                    toolsOpen=false
                                    "프로젝트를 복원했습니다."
                                }
                            }
                        }
                        StudioSection("저장 설정") {
                            TextButton({ exportFolderPicker.launch(exportFolder) }, enabled = !busy) { StudioActionLabel("최종 저장 폴더 지정") }
                            exportFolder?.let { folder ->
                                Text(stemStorage.path(folder))
                                TextButton({ exportFolder = null; exportStorage.selectedFolder = null }) { StudioActionLabel("저장할 때 위치 선택") }
                            }
                            savedExport?.let { saved ->
                                Text("저장 위치 · ${saved.path}")
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    StudioOutlinedButton({
                                        runCatching { exportStorage.openFolder(saved) }
                                            .onFailure { status = it.message ?: "폴더 열기 오류" }
                                    }, enabled = saved.folder != null) { Text("폴더 열기") }
                                    StudioOutlinedButton({
                                        runCatching { exportStorage.share(saved) }
                                            .onFailure { status = it.message ?: "공유 오류" }
                                    }) { Text("파일 공유") }
                                }
                            }
                        }
                        if (expert) WorkspacePanel(layout) {
                            layout=it
                            it.save(scopedPresets)
                        }
                    }
                },confirmButton={ TextButton({ toolsOpen=false }) { StudioActionLabel("닫기") } })
            if (supportOpen) {
                val lang=LocalStudioLanguage.current
                StudioDialog(onDismissRequest={ supportOpen=false },
                    title={ Text(lang.primary("개발 기부","Support Development")) },
                    text={ Text(lang.primary("후원 링크가 아직 준비되지 않았어요. 이 화면에서는 결제하거나 정보를 입력하지 않아요.",
                        "A support link is not available yet. This screen does not take payments or collect details.")) },
                    confirmButton={ TextButton({ supportOpen=false }) { Text(lang.primary("닫기","Close")) } })
            }
            guideScreen?.let { screen -> StudioGuideDialog(screen) { guideScreen = null } }
        }
    }

    @Composable
    private fun PresetPanel(applyClassic: () -> Unit) {
        StudioFilledTonalButton(applyClassic) { Text("클래식 보코더 · 155 Hz") }
        Text("톱니파 · 고정 음높이 · 16대역 · 변환 100% · 후단과 마스터 효과 초기화",
            style = MaterialTheme.typography.bodySmall)
        var name by rememberSaveable { mutableStateOf("") }
        var names by remember { mutableStateOf(presets.all.keys.sorted()) }
        val key = name.trim()
        OutlinedTextField(name, { name = it.take(60) }, label = { Text("이름") }, singleLine = true)
        StudioButton({
            presets.edit().putString(key, Presets.encode(fx)).apply()
            names = presets.all.keys.sorted()
            status = "프리셋 저장: $key"
        }, enabled = key.isNotEmpty()) { Text(if (key in names) "프리셋 덮어쓰기" else "프리셋 저장") }
        for (preset in names) {
            StudioOutlinedButton({
                runCatching { Presets.decode(requireNotNull(presets.getString(preset, null))) }
                    .onSuccess { change(it); status = "프리셋 적용: $preset" }
                    .onFailure { status = "프리셋 오류" }
            }) { Text("불러오기· $preset") }
        }
        TextButton({ change(Fx()); status = "기본 설정 복원" }) { StudioActionLabel("기본 설정") }
    }
}

internal fun timestamp(seconds: Double): String {
    val value = seconds.toInt().coerceAtLeast(0)
    return String.format(Locale.ROOT, "%d:%02d", value / 60, value % 60)
}

@Composable
internal fun Level(label: String, value: Float, enabled: Boolean = true, reset: (() -> Unit)? = null,
                   update: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        StudioLabel(label,Modifier.weight(1f))
        StudioControlValue("${(value * 100).roundToInt()}%")
        effectDescription(label)?.let { HelpButton(label, it) }
        if (reset != null) ResetIcon(reset,"$label 초기화")
    }
    StudioSlider(value, update, enabled = enabled, modifier = Modifier.fillMaxWidth().height(44.dp))
}

@Composable
private fun TextureControls(p: Fx, update: (Fx) -> Unit) {
    Level("포먼트 억제", p.suppression, reset = { update(p.copy(suppression = Fx().suppression)) }) { update(p.copy(suppression = it)) }
    Level("하모닉 재합성", p.resynthesis, reset = { update(p.copy(resynthesis = Fx().resynthesis)) }) { update(p.copy(resynthesis = it)) }
    Level("하이브리드", p.hybrid, reset = { update(p.copy(hybrid = Fx().hybrid)) }) { update(p.copy(hybrid = it)) }
    Level("부드러움", p.softness, reset = { update(p.copy(softness = Fx().softness)) }) { update(p.copy(softness = it)) }
    Level("효과 믹스", p.wet, reset = { update(p.copy(wet = Fx().wet)) }) { update(p.copy(wet = it)) }
    var legacy by rememberSaveable { mutableStateOf(false) }
    StudioFilledTonalButton({ legacy = !legacy }) { StudioActionLabel("기존 DSP") }
    if (legacy) {
        Level("흐림", p.smear, reset = { update(p.copy(smear = Fx().smear)) }) { update(p.copy(smear = it)) }
        Level("음색", p.tone, reset = { update(p.copy(tone = Fx().tone)) }) { update(p.copy(tone = it)) }
        Level("그레인", p.grain, reset = { update(p.copy(grain = Fx().grain)) }) { update(p.copy(grain = it)) }
        Level("신스 질감", p.synth, reset = { update(p.copy(synth = Fx().synth)) }) { update(p.copy(synth = it)) }
        Level("스펙트럴 블러", p.spectral, reset = { update(p.copy(spectral = Fx().spectral)) }) { update(p.copy(spectral = it)) }
        Level("그래뉼러", p.granular, reset = { update(p.copy(granular = Fx().granular)) }) { update(p.copy(granular = it)) }
        Level("포먼트 변형", p.formant, reset = { update(p.copy(formant = Fx().formant)) }) { update(p.copy(formant = it)) }
        Level("하모닉 질감", p.harmonic, reset = { update(p.copy(harmonic = Fx().harmonic)) }) { update(p.copy(harmonic = it)) }
        Level("디퓨전", p.diffusion, reset = { update(p.copy(diffusion = Fx().diffusion)) }) { update(p.copy(diffusion = it)) }
        Level("잔향", p.space, reset = { update(p.copy(space = Fx().space)) }) { update(p.copy(space = it)) }
        Level("클린 신스", p.clean, reset = { update(p.copy(clean = Fx().clean)) }) { update(p.copy(clean = it)) }
    }
}

@Composable
private fun TrackControls(track: TrackSettings, rate: Int, update: (TrackSettings) -> Unit) {
    val limit = min(20000f, rate * 0.48f)
    HelpButton("이퀄라이저", "각 주파수의 크기를 따로 조절합니다. 0 dB는 변경 없음이며, 낮은 숫자는 저음, 높은 숫자는 고음입니다.")
    Row {
        HelpButton("낮은 소리 자르기", requireNotNull(effectDescription("낮은 소리 자르기")))
        HelpButton("높은 소리 자르기", requireNotNull(effectDescription("높은 소리 자르기")))
        TextButton({ update(TrackSettings()) }) { StudioActionLabel("이 트랙 초기화") }
    }
    Text("하이패스· ${if (track.highPass == 0f) "꺼짐" else "${track.highPass.toInt()} Hz"}")
    StudioSlider(track.highPass.coerceIn(0f, 2000f), { update(track.copy(highPass = if (it < 20) 0f else it)) }, valueRange = 0f..2000f)
    Text("로우패스· ${if (track.lowPass == 0f) "꺼짐" else "${min(track.lowPass, limit).toInt()} Hz"}")
    StudioSlider(if (track.lowPass == 0f) limit else min(track.lowPass, limit), {
        update(track.copy(lowPass = if (it >= limit - 20) 0f else it))
    }, valueRange = 150f..limit)
    for ((index, hz) in eqFrequencies.withIndex()) {
        Text("$hz Hz · ${String.format(Locale.ROOT, "%+.1f", track.eq[index])} dB" +
            if (hz >= rate / 2) " · 범위 밖" else "")
        StudioSlider(track.eq[index], { value ->
            val gains = track.eq.toMutableList()
            gains[index] = value
            update(track.copy(eq = gains))
        }, valueRange = -12f..12f, steps = 23, enabled = hz < rate / 2)
    }
}
