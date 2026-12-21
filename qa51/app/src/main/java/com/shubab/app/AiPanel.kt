package com.shubab.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlin.math.*
import kotlinx.coroutines.*
import shubab.ai.CommandModel
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalFocusManager

import androidx.compose.foundation.*
import androidx.compose.foundation.text.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import android.graphics.Rect
import android.app.Activity
import android.net.Uri
import android.media.MediaMetadataRetriever
import kotlinx.coroutines.flow.first
import android.os.Build
import android.view.ViewTreeObserver
import androidx.core.view.WindowInsetsCompat
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.focus.onFocusChanged
import androidx.activity.compose.BackHandler

internal data class AiEdit(val fx:Fx,val switches:StudioEffects,val note:String)
private fun fmt(x:Number)="%.1f".format(java.util.Locale.ROOT,x.toDouble())
internal fun proposeAi(model:CommandModel,text:String,initial:Fx,start:StudioEffects,level:AiLevel?,canBoost:Boolean):AiEdit {
    val actions=model.plan(text)
    require(actions.isNotEmpty() && !Regex("지\\s*마|지\\s*말|말고|그대로|빼고|않|안\\s*해|취소|[?？]").containsMatchIn(text)){"명령을 확인해 줘. 예시 버튼을 눌러도 돼."}
    require(actions.size==1 || actions.none{it.intent in listOf("auto_master","analyze")}){"분석과 마스터링은 따로 요청해 줘."}
    require(Regex("[+-]?\\d+(?:\\.\\d+)?").findAll(text.replace("808","베이스")).count()==actions.count{it.value!=null}){"수치와 단위를 확인해 줘."}
    var f=initial
    var e=start.copy(enabled=true)
    val notes=mutableListOf<String>()
    for(a in actions){
        val up=a.intent.endsWith("_up")
        val direction=if(up) 1f else -1f
        val n=a.value?.toFloat()
        require(n==null || n>0){"양수와 방향을 함께 입력해 줘."}
        fun delta(base:Float,default:Float=.1f):Float {
            require(a.unit==null || a.unit=="%"){"이 효과는 %로 조정해 줘."}
            return (base+direction*(n?.div(100)?:default)).coerceIn(0f,1f)
        }
        val m=f.master
        val p=f.post
        fun quality(next:MasterSettings,line:String){
            f=f.copy(master=next)
            e=e.copy(quality=true)
            notes+=line
        }
        when(a.intent){
            "analyze","auto_master"->{
                require(n==null && level!=null){"완성곡을 열고 수치 없이 요청해 줘."}
                val loud=requireNotNull(level.lufs){"측정할 수 있는 구간이 너무 짧거나 조용해."}
                notes+="입력 음량 ${fmt(loud)} LUFS · 추정 피크 ${fmt(level.peak)} dBTP"
                if(a.intent=="analyze") return AiEdit(initial,start,notes.first())
                val db=min(-14-loud,-1.5-level.peak).coerceIn(-18.0,6.0)
                quality(m.copy(output=(.5+db/36).toFloat(),limiter=true),"출력 ${fmt(db)} dB · 리미터 켜기\n원곡 기준 목표 −14 LUFS. 다른 효과와 피크 제한에 따라 결과가 달라져.")
            }
            "bass_up","bass_down","drum_up","drum_down"->{
                require(canBoost){"원곡 강화는 완성곡을 먼저 열어 줘."}
                val bass=a.intent.startsWith("bass")
                val b=f.originalBoost
                val before=if(b.enabled(bass)) b.db(bass) else 0f
                val step=when(a.unit){null->2f;"db"->n!!;"%"->n!!*.12f;else->error("dB 또는 %를 사용해 줘.")}
                val db=(before+direction*step).coerceIn(0f,12f)
                require(db!=before){"원곡 강화 범위는 0~12 dB야. 원음보다 더 줄일 수 없어."}
                f=f.copy(originalBoost=b.change(bass,db>0,db))
                notes+=(if(bass)"베이스" else "드럼")+" 강화 ${fmt(before)} → ${fmt(db)} dB"
            }
            "reverb_up","reverb_down","delay_up","delay_down"->{
                val rev=a.intent.startsWith("reverb")
                val old=if(rev){if(p.reverbOn)p.reverb else 0f}else if(p.delayOn)p.delay else 0f
                val value=delta(old)
                require(value!=old){"이미 조절 한계야."}
                f=f.copy(post=if(rev)p.copy(reverbOn=value>0,reverb=value) else p.copy(delayOn=value>0,delay=value))
                e=e.copy(post=true)
                notes+=(if(rev)"리버브" else "딜레이")+" ${fmt(value*100)}% · 기존 효과 대상 유지"
            }
            "deess_down","deess_up"->{
                require(a.unit==null||a.unit=="%")
                val sign=if(text.contains("디에서")) direction else -direction
                val v=(m.deEss+sign*(n?.div(100)?:.15f)).coerceIn(0f,1f)
                quality(m.copy(deEss=v),"치찰음 억제 ${fmt(v*100)}%")
            }
            "vocal_clear"->{require(n==null);val v=min(1f,m.clarity+.12f);quality(m.copy(clarity=v),"전체 선명도 ${fmt(v*100)}%")}
            "width_up","width_down"->{val v=delta(m.width,.05f);quality(m.copy(width=v),"좌우 폭 ${fmt(v*200)}%")}
            "compression_up","compression_down"->{val v=delta(m.compression);quality(m.copy(compression=v),"압축 ${fmt(v*100)}%")}
            "gain_up","gain_down"->{require(a.unit==null||a.unit=="db");val v=(m.output+direction*(n?:1f)/36).coerceIn(0f,1f);quality(m.copy(output=v),"출력 ${fmt((v-.5)*36)} dB")}
            else->error("아직 연결되지 않은 명령이야. 예시를 선택해 줘.")
        }
    }
    require(f!=initial || e!=start){"현재 설정과 같아."}
    if(e!=start) notes+="관련 효과 그룹을 켜면 기존 설정도 함께 들려."
    return AiEdit(f,e,notes.joinToString("\n"))
}

internal class ChatHost(val src:AudioData?,val canBoost:Boolean,val fx:Fx,val e:StudioEffects,val busy:Boolean,
    val playing:Boolean,val original:Boolean,val toggle:()->Unit,val compare:(Boolean)->Unit,val openSong:()->Unit,val open:Boolean,val onClose:()->Unit,val tracks:AiTracks,val song:String,
    val musicStatus:()->AiMusicStatus,val genreUri:Uri?,
    val stopSong:()->Unit,val previewPositionSeconds:()->Double,val openGuideScreen:(String)->Unit,val renderPlan:()->Fx,val apply:(Fx,StudioEffects)->Unit)

@Composable internal fun AiPanel(host:ChatHost){
    if(!host.open)return
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val latest=rememberUpdatedState(host)
    val draft=rememberSaveable(host.song,host.src==null){ mutableStateOf("") }
    val help=rememberSaveable(host.song,host.src==null){ mutableStateOf(false) }
    val chat=remember(host.src,host.song,scope){ChatSession(context,scope,latest,draft,help)}
    DisposableEffect(chat){onDispose{chat.dispose()}}
    LaunchedEffect(chat,host.fx,host.e,host.canBoost){chat.checkSettings()}
    LaunchedEffect(chat,chat.previewGeneration){chat.watchPlayer()}
    BackHandler { chat.close() }
    chat.Screen()
}

private class ChatSession(
    val context:android.content.Context, val scope:CoroutineScope,
    val latest:State<ChatHost>, draft:MutableState<String>, help:MutableState<Boolean>
){
    var text by draft
    var helpOpen by help
    val src get()=latest.value.src
    val canBoost get()=latest.value.canBoost
    val fx get()=latest.value.fx
    val e get()=latest.value.e
    val busy get()=latest.value.busy
    val playing get()=latest.value.playing
    val original get()=latest.value.original
    val toggle get()=latest.value.toggle
    val compare get()=latest.value.compare
    val openSong get()=latest.value.openSong
    val onClose get()=latest.value.onClose
    val tracks get()=latest.value.tracks
    val song get()=latest.value.song
    val musicStatus get()=latest.value.musicStatus
    val genreUri get()=latest.value.genreUri
    val stopSong get()=latest.value.stopSong
    val previewPositionSeconds get()=latest.value.previewPositionSeconds
    val openGuideScreen get()=latest.value.openGuideScreen
    val renderPlan get()=latest.value.renderPlan
    val apply get()=latest.value.apply

    val currentMusicStatus get()=musicStatus
    val currentFx get()=fx
    val flags get()=e
    val preview=lazy { AudioPlayer(scope) }
    fun dispose(){job?.cancel();stopPreview()}
    suspend fun watchPlayer(){
        val token=previewGeneration
        while(preview.isInitialized() && preview.value.playing)delay(100)
        if(token==previewGeneration)previewPlaying=false
    }
    private var baseline=Triple(fx,e,canBoost)
    fun checkSettings(){
        val now=Triple(fx,e,canBoost)
        if(now!=baseline){
            baseline=now
            proposal=null
            stopPreview()
            trial=null
        }
    }
    val inputForVocoder=vocoderInput(tracks.mix!=null,tracks.voice!=null)
    var previewChoice by mutableStateOf(false)
    var previewPlaying by mutableStateOf(false)
    var previewGeneration by mutableIntStateOf(0)
    var guideTopic by mutableStateOf<String?>(null)
    fun stopPreview(){
        mixPlayback=false
        previewGeneration++
        if(preview.isInitialized())preview.value.stop()
        previewPlaying=false
    }
    var model by mutableStateOf<CommandModel?>(null)
    val store=context.getSharedPreferences("shubab_ai3_history",0)
    val key=java.util.UUID.nameUUIDFromBytes(song.toByteArray()).toString()
    val saved=AiLog.decode(if(src==null)null else store.getString(key,null))
    val history=mutableStateListOf<Pair<Boolean,String>>().also{it.addAll(saved.lines)}
    var previous by mutableStateOf(saved.previous)
    var command by mutableStateOf("")
    var proposal by mutableStateOf<AiEdit?>(null)
    val steps=AiSteps()
    var job by mutableStateOf<Job?>(null)
    var serial by mutableIntStateOf(0)
    var phase by mutableStateOf("음원 분석 중…")
    var level by mutableStateOf<AiLevel?>(null)
    var tones by mutableStateOf<Map<String,ToneRead>?>(null)
    var genreLoaded by mutableStateOf(false)
    var genreTag by mutableStateOf<String?>(null)
    fun say(user:Boolean,line:String){
        history.add(user to line)
        while(history.size>60)history.removeAt(0)
        if(src!=null)store.edit().putString(key,AiLog(history.toList(),previous).encode()).apply()
        serial++
    }
    fun close(){job?.cancel();job=null;proposal=null;stopPreview();onClose()}
    fun accept(){
        val next=proposal?:return
        if(busy || job!=null)return
        if(Triple(fx,e,canBoost)!=baseline){checkSettings();return}
        harsh.appliedFloor=trial?.floor
        stopPreview()
        trial=null
        steps.record(AiStep(AiEdit(fx,e,""),next,command,previous))
        apply(next.fx,next.switches)
        previous=command
        proposal=null
        say(false,"적용 완료 · $command\n ${steps.size}단계까지 되돌릴 수 있어. 파일 저장은 별도야.")
    }
    suspend fun showMusicReport(audio:AudioData) {
        phase="박자·조성·음정 확인 중…"
        if(!genreLoaded) {
            genreTag=withContext(Dispatchers.IO) {
                genreUri?.let { uri ->
                    runCatching {
                        val reader=MediaMetadataRetriever()
                        try {
                            reader.setDataSource(context,uri)
                            cleanGenre(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE))
                        } finally { reader.release() }
                    }.getOrNull()
                }
            }
            genreLoaded=true
        }
        val measured=level ?: withContext(Dispatchers.Default) {
            try { measureAi(audio) } catch(_:IllegalArgumentException){null}
        }.also{level=it}
        val status=withTimeoutOrNull(35_000) {
            snapshotFlow { currentMusicStatus() }.first { it.music!=null || it.failed }
        } ?: currentMusicStatus()
        val label=when{
            tracks.mix!=null->"완성곡"
            tracks.voice!=null && tracks.bed!=null->"보컬·반주 (음량은 보컬)"
            tracks.bed!=null->"반주"
            else->"보컬"
        }
        currentCoroutineContext().ensureActive()
        say(false,aiMusicReport(status,genreTag,measured,label))
    }
    fun startVocoderPreview(){
        if(busy || job!=null || inputForVocoder==VocoderInput.NONE)return
        val source=tracks.mix ?: tracks.voice ?: return
        val bed=tracks.bed
        val from=vocoderExcerptStart(source,previewPositionSeconds())
        previewChoice=false
        stopPreview()
        stopSong()
        phase="보코더 미리듣기 준비 중…"
        job=scope.launch(start=CoroutineStart.LAZY){
            try {
                val pair=withContext(Dispatchers.Default){
                    val excerpt=vocoderExcerpt(source,from)
                    require(excerpt.frames>0){"재생할 음원이 비어 있어."}
                    if(inputForVocoder==VocoderInput.MIX){
                        val model=withContext(Dispatchers.IO){Separation.model(context.cacheDir,{ ensureActive() }) {}}
                        Separation.split(excerpt,model,context.cacheDir,{ ensureActive() },lowMemory=true)
                    }else excerpt to bed?.let{vocoderExcerpt(it,from)}
                }
                ensureActive()
                preview.value.settings=vocoderPreviewSettings()
                preview.value.seek(0)
                val generation=previewGeneration
                preview.value.start(pair.first,pair.second){ error ->
                    scope.launch {
                        if(previewGeneration==generation){
                            previewPlaying=false
                            say(false,"보코더를 재생하지 못했어. $error")
                        }
                    }
                }
                previewPlaying=preview.value.playing
                if(previewPlaying)say(false,"클래식 보코더로 최대 12초 미리듣기야. 작업 설정과 원곡은 바꾸지 않았어.")
            }catch(ex:CancellationException){throw ex}
            catch(_:OutOfMemoryError){say(false,"메모리가 부족해서 미리듣기를 못 만들었어. 보컬 파일만 따로 열어서 다시 해 봐.")}
            catch(_:Exception){say(false,"보코더 미리듣기를 만들지 못했어. 음원 분리 모델이나 네트워크를 확인하거나, 보컬 파일만 따로 열어 줘.")}
            finally{if(job===coroutineContext[Job])job=null}
        }
        job?.start()
    }
    private val harsh=HarshConversation()
    private var trial:HarshTrial?
        get()=harsh.trial
        set(value){harsh.trial=value}
    private var mixPlayback by mutableStateOf(false)
    var listeningBefore by mutableStateOf(false)


    private fun listen(t:HarshTrial){
        if(busy || job!=null || t.source!==tracks.mix)return
        stopPreview()
        stopSong()
        mixPlayback=true
        listeningBefore=t.dry
        val token=previewGeneration
        val player=preview.value
        player.settings=t.plan()
        player.seek(t.anchor)
        player.start(t.source,null,t.source){ error ->
            scope.launch {
                if(token==previewGeneration){
                    stopPreview()
                    say(false,"미리듣기 오류 · $error")
                }
            }
        }
        previewPlaying=player.playing
    }

    private fun handleHarsh(input:String):Boolean {
        val wasActive=trial!=null
        val result=harsh.respond(input,tracks.mix,fx,e,steps,proposal!=null,previewPositionSeconds,renderPlan) ?: return false
        if(!result.keep){
            if(wasActive && result.listen==null)stopPreview()
            proposal=result.edit
            if(result.edit!=null)command="쇳소리 줄이기"
            helpOpen=false
            result.listen?.let(::listen)
        }
        say(false,result.message)
        return true
    }

    fun send(raw:String){
        val src=src
        val fx=fx
        val e=e
        if(busy||job!=null||raw.isBlank())return
        val input=raw.trim()
        say(true,input)
        text=""
        previewChoice=false
        guideTopic=null
        if(handleHarsh(input))return
        if(trial!=null && input !in listOf("적용","적용해","적용해줘","보정 적용","왜","왜?","이유","왜 그래?")){
            if(input in listOf("응","좋아","네")){say(false,"반영하려면 ‘보정 적용’을 눌러 줘.");return}
            stopPreview();trial=null;proposal=null
        }
        if(input in listOf("적용해줘","보정 적용","응","좋아","적용","적용해","네")){
            if(proposal!=null)accept() else say(false,"먼저 조절할 효과를 골라 줘.")
            return
        }
        if(input in listOf("아니","제안 취소") || (input=="취소"&&proposal!=null)){
            proposal=null
            say(false,"제안을 닫았어. 설정은 그대로야.")
            return
        }
        if(input in listOf("왜","왜?","이유","왜 그래?")){
            val note=proposal?.note?:steps.last?.after?.note
            say(false,if(note==null)"효과를 골라 주면 바뀔 수치를 설명할게." else note+"\n"+AiConversation.explain(proposal?.let{command}?:previous.orEmpty()))
            return
        }
        if(!isAiHelpRequest(input))helpOpen=false
        if(isAiHelpRequest(input)){
            helpOpen=true
            say(false,if(src==null)"먼저 곡을 열어 줘. 곡을 연 뒤 지금 쓸 수 있는 기능을 버튼으로 보여줄게."
                else "지금 할 수 있는 일이야. 아래 버튼을 누르면 바로 연결돼. 보정은 적용 버튼을 누르기 전에는 소리를 바꾸지 않아.")
            return
        }
        if(aiGuideIndex(input)){
            proposal=null
            guideTopic="index"
            say(false,"사용설명서를 기능별로 모아 뒀어. ‘드럼 세팅’, ‘미디 재생이 안 돼’처럼 물어봐도 돼.")
            return
        }
        val guide=aiGuideReply(input,AiGuideState(src!=null,tracks.mix!=null,tracks.voice!=null,tracks.bed!=null,original,e))
        if(guide?.open==true && !isMusicReportRequest(input)){
            close();openGuideScreen(guide.topic);return
        }
        when(aiNaturalAction(input)){
            AiNaturalAction.NO_CHANGE -> {proposal=null;stopPreview();say(false,"설정은 바꾸지 않았어.");return}
            AiNaturalAction.EQ_ADVICE -> {
                proposal=null
                guideTopic="eq"
                say(false,"EQ는 들리는 문제부터 하나씩 잡는 게 좋아.\n• 저음이 웅웅하면 125Hz 주변을 1~2dB 내려 봐.\n• 보컬이 답답하면 200~400Hz를 조금 내려 보고,\n• 쨍하거나 아프면 2~5kHz를 조금 내려 봐.\n원곡과 비슷한 음량에서 비교해. 이건 시작점이고, 자동으로 적용하진 않았어.")
                return
            }
            AiNaturalAction.VOCODER_INFO -> {
                proposal=null
                guideTopic="voice"
                say(false,"보코더는 목소리의 모양을 신스 소리에 입히는 효과야. ‘보코더 미리듣기’라고 하면 원곡과 작업 설정은 그대로 두고 짧게 들어볼 수 있어.")
                return
            }
            AiNaturalAction.VOCODER_PREVIEW -> {
                proposal=null
                when(inputForVocoder){
                    VocoderInput.NONE -> say(false,"보코더는 목소리에 쓰는 효과야. 완성곡을 열거나 곡 열기에서 보컬 파일을 따로 열어 줘.")
                    VocoderInput.MIX -> {
                        previewChoice=true
                        say(false,"완성곡에서 최대 12초만 보컬을 분리해 보코더를 입히고, 원래 반주와 합쳐 들어볼 수 있어. 처음에는 무료 분리 모델(약 67MB)을 내려받을 수 있어. 원곡은 그대로야.")
                    }
                    VocoderInput.STEM -> startVocoderPreview()
                }
                return
            }
            null -> Unit
        }
        if(isMusicReportRequest(input)){
            val audio=src
            if(audio==null){say(false,"아래 + 버튼으로 분석할 곡을 먼저 열어 줘.");return}
            phase="박자·조성·음정 확인 중…"
            job=scope.launch(start=CoroutineStart.LAZY){
                try{showMusicReport(audio)}
                catch(ex:CancellationException){throw ex}
                catch(_:Exception){say(false,"곡 정보를 읽지 못했어. 곡을 다시 열어 줘.")}
                finally{if(job===coroutineContext[Job])job=null}
            }
            job?.start()
            return
        }
        if(guide!=null && input !in listOf("원곡","원곡 듣기","보정음","보정음 듣기","비교 청취")){
            proposal=null;guideTopic=guide.topic;say(false,guide.text);return
        }
        proposal=null
        val count=undoCount(input)
        if(count!=null){
            try{
                val prior=steps.rollback(count,fx,e)
                harsh.appliedFloor=null
                apply(prior.before.fx,prior.before.switches)
                previous=prior.prior
                say(false,"AI 조정을 ${count}단계 되돌렸어. 남은 단계 ${steps.size}개.")
            }catch(ex:IllegalArgumentException){say(false,ex.message.orEmpty())}
            return
        }
        if(src==null){say(false,"아래 + 버튼으로 완성곡을 먼저 열어 줘. 원곡 파일은 그대로 두고 설정만 바꿀게.");return}
        if(input in listOf("원곡","원곡 듣기","보정음","보정음 듣기","비교 청취")){
            val a=if(input=="비교 청취")!original else input.startsWith("원곡")
            stopPreview();compare(a);if(!playing)toggle()
            say(false,if(a)"원곡으로 전환했어." else "현재 보정 설정으로 전환했어.")
            return
        }
        phase="음원 분석 중…"
        job=scope.launch(start=CoroutineStart.LAZY){
            try{
                val weak=input.replace(" ","") in listOf("아까보다약하게","좀약하게","조금약하게","약하게","절반만")
                val resolved=if(weak) previous.orEmpty() else if(input in listOf("조금 더","좀 더","더") &&
                    previous?.contains(Regex("먹먹|따로|쨍|풍성|앞으로|튀어|답답|또렷"))==true) previous!! else AiConversation.resolve(input,previous)
                val engine=model?:withContext(Dispatchers.IO){CommandModel(context.assets.open("model.bin"))}.also{model=it}
                val request=masterRequest(resolved)
                val canonical=if(request!=MasterRequest.NONE)"자동 마스터링" else resolved
                val intent=engine.plan(canonical).singleOrNull()?.intent
                if(intent=="analyze" && !weak && !Regex("취소|하지|말고|지마|지 마").containsMatchIn(resolved)){
                    showMusicReport(src)
                    return@launch
                }
                val full=intent=="auto_master" && request!=MasterRequest.LEVEL
                if(intent=="auto_master"){
                    require(!Regex("취소|말고|하지|지마|지 마|않|그대로|빼고|[?？]|\\d").containsMatchIn(resolved)){"최적화 또는 음량만 맞춰줘 중 하나를 입력해 줘."}
                    require(tracks.voice==null||tracks.bed==null){"먼저 두 트랙을 합친 완성곡을 열어 줘."}
                    if(full)require(tracks.mix!=null){"전체 최적화는 + 버튼으로 완성곡을 열어 줘."}
                }
                val readings=tones?:withContext(Dispatchers.Default){
                    tracks.available().associate { (label,a)->label to readTone(a) }
                }.also{tones=it}
                val custom=if(weak) softer(requireNotNull(steps.last){"이 곡에서 보정을 먼저 적용해 줘."},fx,e)
                    else if(intent=="auto_master")null else adaptiveEdit(resolved,fx,e,readings)
                if(custom==null && intent in listOf("auto_master","analyze") && level==null)
                    level=withContext(Dispatchers.Default){measureAi(src)}
                val edit=if(full && custom==null){
                    val input=fx.copy(originalRhythm=OriginalRhythmInputs(tracks.bass,tracks.drums))
                    val meter=requireNotNull(level)
                    withContext(Dispatchers.Default){fullMaster(src,fx,e,meter,input){phase=it}}
                }else{
                    val base=custom?:proposeAi(engine,canonical,fx,e,level,canBoost)
                    if(custom!=null||intent=="analyze"||intent=="auto_master"){
                        val label=tracks.available().firstOrNull()?.first.orEmpty()
                        base.copy(note=(if(custom==null)"$label 기준 · " else "")+base.note+"\n"+toneSummary(readings))
                    }else base
                }
                ensureActive()
                require(fx==currentFx&&e==flags){"설정이 바뀌었어. 다시 요청해 줘."}
                command=resolved
                proposal=edit.takeIf{it.fx!=fx||it.switches!=e}
                say(false,edit.note+if(proposal!=null && custom==null && !full)"\n"+AiConversation.explain(resolved) else "")
            }catch(ex:CancellationException){throw ex}
            catch(ex:Exception){
                val message=ex.message
                if(message==null || message.contains("명령을 확인") || message.contains("아직 연결되지 않은")){
                    helpOpen=true
                    say(false,"이 말로 어떤 작업을 할지 아직 모르겠어. 지금 이 곡에 쓸 수 있는 기능을 아래에 열었어.")
                }else say(false,message)
            }
            finally{if(job===coroutineContext[Job])job=null}
        }
        job?.start()
    }

    @Composable fun Screen(){
        val hasSong=src!=null
        val hasMix=tracks.mix!=null
        val canLevel=tracks.voice==null||tracks.bed==null
        val canVocode=inputForVocoder!=VocoderInput.NONE
        val trackLabels=tracks.available().joinToString(" · "){it.first}
        val working=job!=null
        val hasProposal=proposal!=null
        val hasPrevious=previous!=null
        val stepCount=steps.size
        val close=::close
        val original=if(mixPlayback || trial!=null)listeningBefore else this.original
        val density=LocalDensity.current
        val focus=LocalFocusManager.current
        val scroll=rememberScrollState()
        var fieldFocused by remember { mutableStateOf(false) }
        val visibleOverlap=chatWindowBottomOverlap()
        val imeBottom=WindowInsets.ime.getBottom(density)
        val typing=imeBottom>0 || (fieldFocused && visibleOverlap>with(density){48.dp.roundToPx()})
        // adjustResize may already account for the IME; pad only actual overlap.
        val extraBottom=with(density){visibleOverlap.toDp()}
        LaunchedEffect(serial,scroll.maxValue,typing){scroll.scrollTo(scroll.maxValue)}
        fun submit(){if(text.isNotBlank()){focus.clearFocus();send(text)}}
        fun loadSong(){focus.clearFocus();stopPreview();proposal=null;trial=null;helpOpen=false;openSong()}
        BoxWithConstraints(Modifier.fillMaxSize().background(Color.White).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).padding(bottom=extraBottom)){
            val small=maxHeight<430.dp || typing
            val tiny=maxHeight<255.dp
            val ready=hasSong && !busy
            Column(Modifier.fillMaxSize().padding(horizontal=16.dp),horizontalAlignment=Alignment.CenterHorizontally){
                if(!tiny)Row(Modifier.fillMaxWidth().padding(vertical=if(small)2.dp else 12.dp),verticalAlignment=Alignment.CenterVertically){
                    Robot(if(small)36 else 46)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)){
                        Text("SHUBAB AI 3.1",color=ink,fontSize=18.sp,fontWeight=FontWeight.Bold)
                        if(!small)Row(verticalAlignment=Alignment.CenterVertically){
                            Box(Modifier.size(7.dp).background(Color(0xFF0BA882),CircleShape))
                            Text(if(!hasSong)"  기기 내 분석 · 곡별 대화 저장" else "  "+trackLabels,color=slate,fontSize=12.sp,maxLines=1)
                        }
                    }
                    IconButton(onClick={close()},modifier=Modifier.semantics{contentDescription="닫기"}){
                        Glyph("close",slate)
                    }
                }
                if(!small && hasSong)Row(Modifier.fillMaxWidth().background(Color(0xFFF3F5F7),RoundedCornerShape(22.dp)).padding(5.dp),verticalAlignment=Alignment.CenterVertically){
                    for(a in listOf(true,false)) TextButton(onClick={if(trial!=null)send(if(a)"보정 전" else "보정 후") else {stopPreview();compare(a)}},Modifier.weight(1f),enabled=ready,
                        colors=ButtonDefaults.textButtonColors(containerColor=if(original==a) Color(0xFFE9F4FA) else Color.Transparent)){
                        Text(if(a && trial!=null)"보정 전" else if(a)"원곡" else "보정음",color=if(original==a)blue else slate,fontWeight=FontWeight.SemiBold)
                    }
                    Spacer(Modifier.width(5.dp))
                    Button({if(previewPlaying)stopPreview() else trial?.let{listen(it)} ?: toggle()},enabled=ready&&!working,colors=ButtonDefaults.buttonColors(containerColor=blue),contentPadding=PaddingValues(horizontal=17.dp)){
                        Glyph(if(playing||previewPlaying)"stop" else "play",Color.White,16)
                        Text(if(playing||previewPlaying)"  정지" else "  재생",color=Color.White)
                    }
                }
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(vertical=if(small)6.dp else 12.dp)
                    .semantics{contentDescription="음악 대화"},verticalArrangement=Arrangement.spacedBy(if(small)8.dp else 12.dp)){
                    if(!small || history.isEmpty()){
                        ChatBubble(false,if(!hasSong)"안녕! 어떤 음악을 다듬어 볼까?\n완성곡을 열면 소리를 분석하고 원하는 효과를 제안할게." else "어떤 소리로 바꾸고 싶어?\n전체 최적화를 누르면 음량, EQ, 타격감과 공간감을 함께 점검해.")
                        if(!hasSong)Button({loadSong()},Modifier.padding(start=38.dp),enabled=!busy,colors=ButtonDefaults.buttonColors(containerColor=blue)){
                            Glyph("plus",Color.White,18)
                            Text("  완성곡 열기",color=Color.White)
                        }
                    }
                    for((user,line) in history)ChatBubble(user,line)
                    if(working||busy){
                        Text(if(busy)"곡 불러오는 중…" else phase,color=blue,fontSize=12.sp)
                        LinearProgressIndicator(Modifier.fillMaxWidth(),color=blue)
                    }
                    guideTopic?.let{id->
                        if(id=="index")ChatChip("전체 사용설명서 열기"){close();openGuideScreen("index")}
                        else Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(7.dp)){
                            ChatChip("설정 화면 열기"){close();openGuideScreen(id)}
                            ChatChip("자세한 사용법"){close();openGuideScreen("manual:"+id)}
                        }
                    }
                    if(helpOpen)ChatChip("전체 사용설명서"){send("사용설명서")}
                    if(previewChoice)Button({startVocoderPreview()},enabled=!busy&&!working){Text("보컬 분리하고 미리듣기")}
                    if(previewPlaying && (small || !mixPlayback))ChatChip(if(mixPlayback)"미리듣기 정지" else "보코더 미리듣기 정지"){stopPreview()}
                    if(helpOpen) AiAvailableActions(
                        groups=aiHelpGroups(hasSong,hasMix,canBoost,hasProposal,stepCount>0,
                            canLevel=canLevel,canVocode=canVocode),
                        enabled=!busy&&!working,onDismiss={helpOpen=false}
                    ){ action->
                        if(action.command=="완성곡 열기") loadSong()
                        else { focus.clearFocus();send(action.command) }
                    }
                    if(hasProposal)Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                        if(small && trial!=null)ChatChip("비교"){send("비교")}
                        Button({accept()},enabled=!busy&&!working&&text.isBlank(),colors=ButtonDefaults.buttonColors(containerColor=blue)){Text("보정 적용",color=Color.White)}
                        ChatChip("이유 보기"){send("왜?")}
                        ChatChip("취소"){send("제안 취소")}
                    }
                }
                if(!typing && this@BoxWithConstraints.maxHeight>=116.dp){
                    val options=listOfNotNull("전체 최적화","음량만 맞춰줘",if(hasPrevious)"조금 더" else null,if(stepCount>0)"아까보다 약하게" else null,if(stepCount>0)"방금 효과 취소해" else null,if(stepCount>=3)"세 단계 전으로" else null,"음원 분석","도움말","보컬이 먹먹해","베이스가 따로 놀아","소리가 쨍해","풍성하게","보컬을 앞으로","목소리가 튀어","자동 마스터링","베이스 2dB 올려","리버브 10% 올려","치찰음 줄여","보컬 선명하게","드럼 2dB 올려")
                    Row(Modifier.fillMaxWidth().semantics{contentDescription="명령어 예시"}
                        .horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(7.dp)){
                        for(s in options)ChatChip(s){if(!working&&!busy){if(isAiHelpRequest(s)){focus.clearFocus();send(s)} else if(!hasSong)setDraft(s) else if(text.isNotBlank())setDraft((text.trimEnd()+" "+s).take(160)) else {focus.clearFocus();send(s)}}}
                    }
                }
                val enabled=!busy&&!working&&text.isNotBlank()
                Row(Modifier.fillMaxWidth().padding(top=if(small)2.dp else 7.dp,bottom=if(small)3.dp else 10.dp)
                    .background(Color.White,RoundedCornerShape(29.dp))
                    .border(1.dp,if(typing)Color(0xFFA1D1E7) else Color(0xFFE0E4E8),RoundedCornerShape(29.dp)).padding(5.dp),verticalAlignment=Alignment.CenterVertically){
                    IconButton({loadSong()},enabled=!busy&&!working,modifier=Modifier.semantics{contentDescription="완성곡 열기"}){Glyph("plus",blue)}
                    BasicTextField(value=text,onValueChange={setDraft(it.take(160))},modifier=Modifier.weight(1f).padding(horizontal=3.dp)
                        .onFocusChanged{fieldFocused=it.isFocused}.semantics{contentDescription="음악 요청 입력"},
                        enabled=!working,maxLines=if(tiny)2 else 3,textStyle=TextStyle(color=ink,fontSize=16.sp,lineHeight=22.sp),cursorBrush=SolidColor(blue),
                        keyboardOptions=KeyboardOptions(imeAction=ImeAction.Send),keyboardActions=KeyboardActions(onSend={submit()}),
                        decorationBox={field->Box(Modifier.fillMaxWidth().heightIn(min=44.dp),contentAlignment=Alignment.CenterStart){
                            if(text.isEmpty())Text(if(working)"분석 중…" else "원하는 소리를 말해 줘",color=slate,fontSize=14.sp,maxLines=1)
                            field()
                        }})
                    IconButton({submit()},enabled=enabled,modifier=Modifier.background(if(enabled)blue else Color(0xFFEDF2F5),CircleShape).semantics{contentDescription="보내기"}){
                        Glyph("send",if(enabled)Color.White else blue)
                    }
                }
            }
        }
    }

    private fun setDraft(value:String){ text=value }
}

@Composable
private fun chatWindowBottomOverlap():Int {
    val view=LocalView.current
    var overlap by remember(view){mutableIntStateOf(0)}
    DisposableEffect(view) {
        val frame=Rect()
        val xy=IntArray(2)
        fun measure() {
            if(view.height<=0)return
            view.getLocationOnScreen(xy)
            view.getWindowVisibleDisplayFrame(frame)
            val contentBottom=xy[1]+view.height
            var safeBottom=if(frame.height()>0)frame.bottom else contentBottom
            if(Build.VERSION.SDK_INT>=30) {
                val activity=view.context as? Activity
                val native=view.rootWindowInsets
                if(activity!=null && native!=null) {
                    val metrics=activity.windowManager.currentWindowMetrics.bounds
                    val compat=WindowInsetsCompat.toWindowInsetsCompat(native,view)
                    val bottom=compat.getInsets(WindowInsetsCompat.Type.navigationBars() or WindowInsetsCompat.Type.ime()).bottom
                    safeBottom=minOf(safeBottom,metrics.bottom-bottom)
                }
            }
            overlap=(contentBottom-safeBottom).coerceIn(0,view.height)
        }
        fun safeMeasure() {
            try { measure() }
            catch(e:IllegalStateException){AiExitDiagnostics.recoverableUiError("insets snapshot",e)}
            catch(e:IllegalArgumentException){AiExitDiagnostics.recoverableUiError("insets snapshot",e)}
        }
        val listener=ViewTreeObserver.OnGlobalLayoutListener{safeMeasure()}
        val tree=view.viewTreeObserver
        if(tree.isAlive)tree.addOnGlobalLayoutListener(listener)
        safeMeasure()
        onDispose{
            if(tree.isAlive)tree.removeOnGlobalLayoutListener(listener)
            else view.viewTreeObserver.takeIf{it.isAlive}?.removeOnGlobalLayoutListener(listener)
        }
    }
    return overlap
}

private val blue=Color(0xFF0076AE)
private val ink=Color(0xFF20252B)
private val slate=Color(0xFF59636D)
@Composable private fun Glyph(kind:String,tint:Color,side:Int=22){
    Canvas(Modifier.size(side.dp)){
        val u=size.width/24f
        fun line(x:Int,y:Int,a:Int,b:Int)=drawLine(tint,Offset(x*u,y*u),Offset(a*u,b*u),2.2f*u,StrokeCap.Round)
        when(kind){
            "plus"->{line(4,12,20,12);line(12,4,12,20)}
            "close"->{line(5,5,19,19);line(19,5,5,19)}
            "send"->{line(12,4,12,20);line(5,11,12,4);line(12,4,19,11)}
            "stop"->drawRoundRect(tint,Offset(4*u,4*u),Size(16*u,16*u),CornerRadius(2*u))
            "play"->drawPath(Path().apply{moveTo(6*u,3*u);lineTo(21*u,12*u);lineTo(6*u,21*u);close()},tint)
            else->{line(9,5,16,12);line(16,12,9,19)}
        }
    }
}
@Composable private fun Robot(side:Int){
    Canvas(Modifier.size(side.dp)){
        val u=size.width/48f
        drawCircle(Brush.linearGradient(listOf(Color(0xFF65AEFF),Color(0xFF3845DC))))
        drawLine(Color.White,Offset(24*u,10*u),Offset(24*u,17*u),2*u)
        drawCircle(Color(0xFFA6FFF4),2.5f*u,Offset(24*u,10*u))
        drawRoundRect(Color.White,Offset(8*u,15*u),Size(32*u,22*u),CornerRadius(10*u))
        drawRoundRect(ink,Offset(12*u,19*u),Size(24*u,13*u),CornerRadius(7*u))
        for(i in listOf(19,29))drawLine(Color(0xFF79F2E6),Offset(i*u,24*u),Offset(i*u,27*u),2.8f*u,StrokeCap.Round)
    }
}
@Composable private fun ChatBubble(user:Boolean,line:String){
    Row(Modifier.fillMaxWidth(),horizontalArrangement=if(user)Arrangement.End else Arrangement.Start){
        Box(Modifier.fillMaxWidth(if(user).83f else .90f),contentAlignment=if(user)Alignment.TopEnd else Alignment.TopStart){
            Surface(color=if(user)blue else Color(0xFFF0F2F4),shape=RoundedCornerShape(22.dp)){
                Text(line,Modifier.padding(horizontal=15.dp,vertical=11.dp),color=if(user)Color.White else ink,fontSize=15.sp,lineHeight=22.sp)
            }
        }
    }
}
@Composable private fun ChatChip(label:String,action:()->Unit){
    OutlinedButton(onClick=action,border=BorderStroke(1.dp,Color(0xFFE5E9ED)),colors=ButtonDefaults.outlinedButtonColors(containerColor=Color(0xFFF7F9FA)),contentPadding=PaddingValues(horizontal=14.dp,vertical=6.dp)){
        Text(label,color=blue,fontSize=13.sp)
    }
}
@Composable internal fun ChatEntry(enabled:Boolean,open:()->Unit){
    Row(Modifier.fillMaxWidth().background(Brush.horizontalGradient(listOf(Color(0xFF203E77),Color(0xFF252D55))),RoundedCornerShape(18.dp))
        .clickable(enabled=enabled,onClick=open).padding(13.dp),verticalAlignment=Alignment.CenterVertically){
        Robot(40)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)){
            Text("SHUBAB AI 3.1",fontWeight=FontWeight.Bold,color=Color.White,fontSize=16.sp)
            Text("전체 최적화 · 대화로 음향 조절",color=Color(0xFFC8DEFF),fontSize=13.sp)
        }
        Glyph("more",Color.White)
    }
}

@Composable
private fun AiAvailableActions(groups:List<AiHelpGroup>,enabled:Boolean,onDismiss:()->Unit,
    run:(AiHelpAction)->Unit) {
    Surface(shape=RoundedCornerShape(20.dp),color=Color(0xFFF4F7F9),modifier=Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal=12.dp,vertical=6.dp)) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text("지금 할 수 있는 것",Modifier.weight(1f),color=ink,fontWeight=FontWeight.SemiBold)
                TextButton(onDismiss){Text("목록 닫기",color=blue)}
            }
            for(group in groups) {
                Text(group.title,color=slate,fontSize=12.sp,fontWeight=FontWeight.Medium)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    for(action in group.actions){
                        OutlinedButton(onClick={run(action)},enabled=enabled,
                            contentPadding=PaddingValues(horizontal=10.dp,vertical=6.dp)){
                            Text(action.label,color=if(enabled)blue else slate,fontSize=12.sp,maxLines=1)
                        }
                    }
                }
            }
        }
    }
}
