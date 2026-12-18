package com.shubab.app

import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.animation.core.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp

internal fun studioAccent(tab: WorkTab): Color = Color(when(tab) {
    WorkTab.VOICE -> 0xFF24CBA0; WorkTab.EQ -> 0xFF398EFF; WorkTab.SOUND -> 0xFFEBC33B
    WorkTab.BASS -> 0xFF9564EF; WorkTab.BEAT -> 0xFFF05252; WorkTab.MIX -> 0xFF24CBA0
    WorkTab.FX -> 0xFFE34D98; WorkTab.SFX -> 0xFFED903B; WorkTab.LIBRARY -> 0xFF20BBD4
    WorkTab.TIMELINE -> 0xFF398EFF; WorkTab.ANALYSIS -> 0xFFED903B; WorkTab.SPATIAL -> 0xFF9564EF; WorkTab.MIDI -> 0xFF92C83E
})

@Composable internal fun StudioGlyph(tab: WorkTab, ink: Color) {
    Canvas(Modifier.size(26.dp)) {
        fun line(x:Float,y:Float,u:Float,v:Float) = drawLine(ink,Offset(size.width*x,size.height*y),Offset(size.width*u,size.height*v),strokeWidth=2.dp.toPx(),cap=StrokeCap.Round)
        fun ring(x:Float,y:Float,r:Float) = drawCircle(ink,size.width*r,Offset(size.width*x,size.height*y),style=Stroke(2.dp.toPx()))
        fun rect(x:Float,y:Float,u:Float,v:Float) { line(x,y,u,y);line(u,y,u,v);line(u,v,x,v);line(x,v,x,y) }
        when(tab) {
            WorkTab.TIMELINE -> { for(i in 0..2) { val y=.2f+i*.3f; line(.1f,y,.9f,y); rect(.15f+i*.12f,y-.07f,.42f+i*.12f,y+.07f) } }
            WorkTab.ANALYSIS -> { line(.1f,.84f,.9f,.84f);line(.15f,.72f,.36f,.43f);line(.36f,.43f,.54f,.56f);line(.54f,.56f,.85f,.18f) }
            WorkTab.EQ -> { line(.08f,.8f,.92f,.8f);line(.08f,.15f,.08f,.8f);line(.1f,.65f,.35f,.3f);line(.35f,.3f,.6f,.55f);line(.6f,.55f,.9f,.2f);ring(.35f,.3f,.07f) }
            WorkTab.MIX -> for(i in 1..3) { val x=i*.25f; line(x,.12f,x,.88f); val y=if(i==2) .65f else .35f; rect(x-.09f,y-.07f,x+.09f,y+.07f) }
            WorkTab.BEAT -> { ring(.5f,.58f,.32f);ring(.5f,.58f,.19f);line(.15f,.08f,.62f,.42f);line(.85f,.08f,.38f,.42f) }
            WorkTab.MIDI -> { rect(.08f,.2f,.92f,.82f);for(i in 1..4) line(.08f+i*.168f,.2f,.08f+i*.168f,.82f);for(i in listOf(1,2,4)) line(.08f+i*.168f,.2f,.08f+i*.168f,.48f) }
            WorkTab.LIBRARY -> { for(i in 0..2) rect(.12f+i*.24f,.15f,.29f+i*.24f,.85f);line(.17f,.3f,.24f,.3f);line(.41f,.3f,.48f,.3f);line(.65f,.3f,.72f,.3f) }
            WorkTab.FX -> { line(.18f,.82f,.72f,.28f);line(.28f,.92f,.82f,.38f);line(.18f,.82f,.28f,.92f);line(.72f,.28f,.82f,.38f);line(.2f,.1f,.2f,.4f);line(.05f,.25f,.35f,.25f);line(.85f,.65f,.85f,.95f);line(.7f,.8f,1f,.8f) }
            WorkTab.SFX -> { rect(.1f,.35f,.35f,.65f);line(.35f,.35f,.62f,.12f);line(.35f,.65f,.62f,.88f);line(.62f,.12f,.62f,.88f);line(.76f,.35f,.9f,.2f);line(.76f,.5f,.96f,.5f);line(.76f,.65f,.9f,.8f) }
            WorkTab.SOUND -> { for(i in 0..4) { val x=.12f+i*.19f;line(x,.85f,x,.2f+kotlin.math.abs(i-2)*.18f) } }
            WorkTab.BASS -> { ring(.5f,.5f,.4f);ring(.5f,.5f,.24f);ring(.5f,.5f,.08f) }
            WorkTab.SPATIAL -> { ring(.5f,.5f,.12f);ring(.5f,.5f,.27f);ring(.5f,.5f,.43f) }
            WorkTab.VOICE -> { ring(.5f,.32f,.19f);line(.5f,.51f,.5f,.88f);line(.28f,.88f,.72f,.88f);line(.22f,.38f,.22f,.57f);line(.78f,.38f,.78f,.57f);line(.22f,.57f,.5f,.72f);line(.78f,.57f,.5f,.72f) }

        }
    }
}
@Composable internal fun BeatGlyph(pattern: BeatPattern, ink:Color) {
    Canvas(Modifier.fillMaxWidth().height(22.dp)) {
        val steps = if (pattern.triple) 12 else 16
        for(i in 0 until steps) for((row,mask) in listOf(pattern.kick,pattern.snare,pattern.hat).withIndex()) {
            val on=mask and (1 shl i)!=0
            drawCircle(ink.copy(alpha=if(on) 1f else .15f),radius=size.width/42f,center=Offset(size.width*(i+.5f)/steps,size.height*(row+.5f)/3f))
        }
    }
}
internal fun studioEnglish(value:Any?,label:String):String? = when(value) {
    is VoiceScene -> when(value) { VoiceScene.CLASSIC -> "Classic Vocoder"; VoiceScene.SOFT_MELODY_VOCODER -> "Soft Melody Vocoder"; VoiceScene.MELODY_VEIL -> "Melody Veil Synth"; VoiceScene.ROBOT -> "Fixed Robot"; VoiceScene.MELODIC_ROBOT -> "Melodic Robot"; VoiceScene.SOFT -> "Soft Synth"; VoiceScene.HARD -> "Hard Synth"; VoiceScene.ADDITIVE -> "Additive"; VoiceScene.DREAM -> "Dream Vocal"; VoiceScene.ABSTRACT -> "Abstract Synth"; VoiceScene.SPECTRAL -> "Spectral"; VoiceScene.GRANULAR -> "Granular"; VoiceScene.FILTER -> "Filter Bank" }
    is BeatPattern -> when(value) { BeatPattern.STRAIGHT -> "Straight"; BeatPattern.OFFBEAT -> "Offbeat"; BeatPattern.SYNCOPATION -> "Syncopation"; BeatPattern.SHUFFLE -> "Shuffle"; BeatPattern.SWING -> "Swing"; BeatPattern.HALF -> "Half-time"; BeatPattern.DOUBLE -> "Double-time"; BeatPattern.BREAKBEAT -> "Breakbeat"; BeatPattern.FOUR -> "Four on Floor"; BeatPattern.GARAGE -> "UK Garage"; BeatPattern.JERSEY -> "Jersey Club"; BeatPattern.TRAP -> "Trap"; BeatPattern.BALTIMORE -> "Baltimore"; BeatPattern.HIPHOP -> "Hip-Hop"; BeatPattern.HOUSE -> "House"; BeatPattern.BASS_HOUSE -> "Bass House"; BeatPattern.JAZZ -> "Jazz"; BeatPattern.WALTZ -> "Waltz"; BeatPattern.INDIE -> "Indie"; BeatPattern.BALLAD -> "Ballad"; BeatPattern.FUNK -> "Funk"
        BeatPattern.INDIE_POP -> "Indie Pop"
        BeatPattern.INDIE_ROCK -> "Indie Rock"
        BeatPattern.SLOWCORE -> "Slowcore"
        BeatPattern.SHOEGAZE -> "Shoegaze"
        BeatPattern.DREAM_POP -> "Dream Pop"
        BeatPattern.FOLK -> "Folk"
        BeatPattern.BEBOP -> "Bebop"
        BeatPattern.COOL -> "Cool Jazz"
        BeatPattern.JAZZ_WALTZ -> "Jazz Waltz"
        BeatPattern.CLASSICAL -> "Classical"
        BeatPattern.MARCH -> "March"
        BeatPattern.ROCK -> "Rock"
        BeatPattern.ALT -> "Alternative"
        BeatPattern.BRITPOP -> "Britpop"
        BeatPattern.BLUES -> "Blues"
        BeatPattern.SOUL -> "Soul"
        BeatPattern.RNB -> "R&B"
        BeatPattern.DISCO -> "Disco"
        BeatPattern.BOSSA -> "Bossa Nova"
        BeatPattern.SAMBA -> "Samba"
        BeatPattern.TANGO -> "Tango"
        BeatPattern.SALSA -> "Salsa"
        BeatPattern.BOOM_BAP -> "Boom Bap"
        BeatPattern.DRILL -> "Drill"
        BeatPattern.TRIP_HOP -> "Trip Hop"
        BeatPattern.TECHNO -> "Techno" }
    is BassKind -> when(value) { BassKind.B808 -> "808 Bass"; BassKind.SUB -> "Sub Bass"; BassKind.SYNTH -> "Synth Bass"; BassKind.ACID -> "Acid Bass"; BassKind.REESE -> "Reese Bass"; BassKind.SLAP -> "Slap Bass"; BassKind.ACOUSTIC -> "Acoustic Bass"; BassKind.ELECTRIC -> "Electric Bass" }
    is FxTarget -> if (label == "원곡") "Original song" else value.name.lowercase().replaceFirstChar { it.uppercase() }
    is EqTarget -> when(value) { EqTarget.MASTER -> "Master"; EqTarget.VOCAL -> "Vocal"; EqTarget.BACKING -> "Backing" }
    is ExportFormat -> null
    is BassPattern, is ExternalCarrier, is VoiceEngine, is Carrier -> (value as Enum<*>).name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }
    else -> studioLabels[label]
}

private val studioLabels = mapOf(
    "완성곡 불러오기" to "Full Song", "보컬만 불러오기" to "Vocals Only", "반주만 불러오기" to "Backing Only",
    "보컬 먹먹함" to "Vocal Muffle", "보컬 더블트래킹" to "Vocal Double Tracking",
    "먹먹함 세기" to "Muffle Strength", "겹치는 세기" to "Double Strength",
    "보컬 찹" to "Vocal Chop", "보컬 크러시" to "Vocal Crush",
    "검사 후 저장" to "Check & Export", "신시사이저 질감" to "Synth Texture",
    "보코더·보컬 변환" to "Voice Conversion", "전체 효과" to "Master FX", "새 베이스 추가" to "Added Bass",
    "새 비트 추가" to "Added Beat", "기존 베이스 억제" to "Bass Attenuation", "기존 드럼 억제" to "Drum Attenuation",
    "곡 분석" to "Song Analysis", "후단 효과" to "FX Bus", "삽입 음원" to "SFX Clips", "음질 개선" to "Audio Quality",
    "보컬" to "Vocal", "공간감" to "Stereo Width", "이퀄라이저" to "Equalizer", "음향 효과" to "Audio FX",
    "보코더와 전체 조합 저장" to "Save Vocoder & Mix",
    "전문가 메뉴 배치" to "Expert Workspace",

    "강한 음색 모드" to "Enhanced Texture", "기계적인 느낌" to "Mechanical Tone",
    "목소리 뭉개기" to "Vocal Smear", "배음" to "Harmonics", "부드러운 잔향" to "Soft Reverb",
    "비트 음량" to "Beat Volume", "스네어" to "Snare", "신시사이저 질감" to "Synth Texture",
    "원본 목소리 혼합" to "Dry Vocal Mix", "보컬 변환 비율" to "Vocal Wet Mix",
    "음향 효과" to "Audio Effects", "음표 길이" to "Note Length", "킥" to "Kick",
    "필터" to "Filter", "하이햇·심벌" to "Hi-Hat & Cymbal", "흐림" to "Blur",
    "음높이 고정" to "Fixed Pitch", "원곡 음높이 따라가기 · 실험용" to "Pitch Tracking (Experimental)",
    "처음 화면" to "Home", "작업 취소" to "Cancel Task", "분리 취소" to "Cancel Separation", "분리 시작" to "Start Separation", "닫기" to "Close", "취소" to "Cancel", "분리할 파일 선택" to "Choose Audio", "분리 저장 폴더 선택" to "Stem Folder", "믹서로 불러오기" to "Load into Mixer", "AI 보컬·반주 분리" to "Separate Stems", "목소리 파일 따로 열기" to "Open Vocal", "반주 파일 따로 열기" to "Open Backing", "현재 프로젝트 저장" to "Save Project", "마지막 프로젝트 열기" to "Open Last Project", "최종 저장 폴더 지정" to "Export Folder", "저장할 때 위치 선택" to "Choose on Export", "신시사이저로 미리 듣기" to "Synth Preview", "미리 듣기 정지" to "Stop Preview", "MIDI 제어 해제" to "Clear MIDI Control", "이 트랙 초기화" to "Reset Track", "기존 DSP" to "Legacy DSP", "기본 설정" to "Defaults", "열기" to "Open", "교체" to "Replace", "제거" to "Remove", "초기화" to "Reset", "반복 해제" to "Clear Loop",

    "클립 삭제" to "Delete Clip", "번짐 정도" to "Smear Amount", "겹침 정도" to "Chorus Amount", "울림 정도" to "Reverb Amount", "보컬 볼륨" to "Vocal Volume", "반주 볼륨" to "Backing Volume", "원래 레벨로 합치기" to "Restore Mix Levels", "목소리·코드 분석" to "Analyze Voice & Chords", "악기 파일에서 멜로디 추출" to "Extract Melody", "MIDI 파일 불러오기" to "Import MIDI",
    "원래 목소리" to "Original Voice",
    "보컬·반주 음원 합치기" to "Mix Vocal & Backing",
    "미리 듣기" to "Preview",
    "합치기·저장" to "Merge & Export",
    "음원 열기" to "Import", "AI 분리" to "Separate", "저장" to "Export", "파일 메뉴" to "Files",
    "특수효과 타임라인" to "SFX Timeline", "삽입 음원" to "Audio Clips", "내 효과음 불러오기" to "Import Sound",
    "효과음 미리 듣기" to "Preview Sound", "현재 위치에 삽입" to "Insert at Playhead", "삽입 위치" to "Position",
    "길이" to "Duration", "좌우 위치" to "Pan", "페이드 인" to "Fade In", "페이드 아웃" to "Fade Out",
    "저역 범위" to "Low Frequency", "타격음 억제 세부 설정" to "Transient Reduction",
    "저음 강화" to "Bass Boost",
    "808 베이스 강화" to "808 Bass",
    "킥 타격감" to "Kick Punch",
    "스네어 타격감" to "Snare Punch",
    "하이햇 선명도" to "Hi-Hat Clarity",
    "비트 펀치" to "Beat Punch",
    "보컬 선명도" to "Vocal Clarity",
    "먹먹함 제거" to "De-Mud",
    "고음 강화" to "Treble Boost",
    "보컬" to "Vocal",
    "이퀄라이저" to "Equalizer",
    "음질 개선" to "Sound Enhancement",
    "베이스 추가" to "Bass",
    "비트 추가" to "Beat & Drums",
    "보컬 공간·음향 효과" to "Spatial FX",
    "특수효과" to "Sound Effects",
    "사운드 라이브러리" to "Sound Library",
    "목소리와 반주 섞기" to "Mixer",
    "멜로디와 코드 분석" to "Melody & Chords",
    "보컬 후단 효과" to "Vocal FX",
    "전체 효과" to "All Effects",
    "보코더·보컬 변환" to "Vocoder",
    "새 베이스 추가" to "Add Bass",
    "기존 베이스 억제" to "Reduce Bass",
    "새 비트 추가" to "Add Beat",
    "기존 드럼 억제" to "Reduce Drums",
    "공간감" to "Spatial Width",
    "음량 강화" to "Gain Boost",
    "탁한 소리 줄이기" to "De-Mud",
    "높은 소리 선명도" to "Clarity",
    "큰 소리 눌러주기" to "Compression",
    "좌우로 펼치기" to "Stereo Width",
    "출력 음량" to "Output Gain",
    "과한 음량 제한" to "Limiter",
    "변환 강도" to "Intensity",
    "변환된 소리 비율" to "Wet Mix",
    "강도" to "Intensity",
    "밝기" to "Brightness",
    "포먼트" to "Formant",
    "포먼트 억제" to "Formant Suppression",
    "포먼트 변형" to "Formant Shift",
    "목소리 겹치기" to "Chorus",
    "공간 울림" to "Reverb",
    "소리 번짐" to "Smearing",
    "후단 효과" to "Post FX",
    "베이스 강도" to "Bass Level",
    "베이스 억제 강도" to "Bass Reduction",
    "드럼 억제 강도" to "Drum Reduction",
    "비트 강도" to "Beat Level",
    "비트 선명도" to "Beat Clarity",
    "저음 깊이" to "Bass Depth",
    "타격감" to "Punch",
    "음색 밝기" to "Tone Brightness",
    "스윙 강도" to "Swing",
    "킥 강도" to "Kick Level",
    "스네어 강도" to "Snare Level",
    "하이햇 강도" to "Hi-Hat Level",
    "보컬 볼륨" to "Vocal Volume",
    "반주 볼륨" to "Backing Volume",
    "음량" to "Volume",
    "잔향" to "Reverb",
    "그래뉼러" to "Granular",
    "그레인" to "Grain",
    "스펙트럴 블러" to "Spectral Blur",
    "클린 신스" to "Clean Synth",
    "하모닉 재합성" to "Harmonic Resynthesis",
    "하이브리드" to "Hybrid",
    "부드러움" to "Softness",
    "효과 믹스" to "Wet Mix",
    "음색" to "Tone",
    "신스 질감" to "Synth Texture",
    "디퓨전" to "Diffusion",
    "하모닉 질감" to "Harmonics",
    "반응 시작 시간" to "Attack",
    "잔류 시간" to "Release",
    "합성 소리 높이" to "Carrier Pitch",
    "높은 배음" to "Harmonics",
    "펄스파 섞기" to "Pulse Mix",
    "번짐 정도" to "Smear Amount",
    "겹침 정도" to "Chorus Amount",
    "울림 정도" to "Reverb Amount",
    "목소리 변환 방식" to "Voice Engine",
    "목소리 질감 세부 설정" to "Voice Texture",
    "목소리를 변환한 뒤 더하는 효과" to "Post Processing",
    "AI 음원 분리" to "AI Stem Separation",
    "최종 음원 저장" to "Export Audio",
    "불러오기·AI 분리" to "Import & Separate",
    "프로젝트" to "Project",
    "저장 설정" to "Export Settings",
    "음원 분리 중" to "Separating Audio",
    "재생 중" to "Playing",
    "클립 사용" to "Enable Clip",
    "클립 세부 조절" to "Clip Controls",
    "미리 듣기 정지" to "Stop Preview",
    "반복 재생" to "Loop",
    "저메모리 모드" to "Low Memory Mode"
)

@Composable internal fun StudioLabel(label:String, modifier:Modifier=Modifier) {
    Column(modifier) {
        val english=label.substringAfter(" / ", "").ifBlank { studioEnglish(null,label).orEmpty() }
        DualName(label.substringBefore(" / "),english,style=MaterialTheme.typography.bodyMedium,
            align=TextAlign.Start,lines=2,englishLines=2)
    }
}
internal fun detailTab(label:String):WorkTab = when {
    label.contains("베이스") || label.contains("저음") -> WorkTab.BASS
    listOf("킥","스네어","하이햇","비트","드럼").any { label.contains(it) } -> WorkTab.BEAT
    label.contains("라이브러리") -> WorkTab.LIBRARY
    label.contains("특수") -> WorkTab.SFX
    label.contains("음질") || label.contains("고음") -> WorkTab.SOUND
    label.contains("EQ") || label.contains("이퀄") || label.contains("먹먹") -> WorkTab.EQ
    label.contains("공간") || label.contains("효과") -> WorkTab.FX
    label.contains("반주") || label.contains("믹싱") -> WorkTab.MIX
    label.contains("코드") -> WorkTab.MIDI
    else -> WorkTab.VOICE
}
@Composable internal fun DetailGlyph(label:String,index:Int=0) {
    val colors=listOf(0xFF9564EF,0xFF398EFF,0xFFF05252,0xFFED903B,0xFFEBC33B,0xFF24CBA0,0xFFE34D98,0xFF20BBD4,0xFF92C83E)
    val tab=detailTab(label)
    StudioGlyph(tab,studioAccent(tab))
}

private enum class MascotPose(val label:String,val period:Int) {
    REST("대기 중 · LP 회전",1800), LOAD("LP 로딩",750), PLAY("재생 중",500),
    PAUSE("일시정지",1900), MIX("분리 중",360), DONE("완료",320), SAVE("저장 중",600), ERROR("오류",750)
}

@Composable internal fun StudioMascot(playing:Boolean, working:Boolean, bpm:Int, idle:Boolean, busy:Boolean, status:String) {
    val pose=when {
        working -> MascotPose.MIX
        busy && status.contains("저장") -> MascotPose.SAVE
        busy -> MascotPose.LOAD
        playing -> MascotPose.PLAY
        status.contains("오류") || status.contains("실패") -> MascotPose.ERROR
        status.contains("완료") -> MascotPose.DONE
        idle -> MascotPose.REST
        else -> MascotPose.PAUSE
    }
    val period=if(pose==MascotPose.PLAY && bpm>0) (30000/bpm).coerceIn(100,1200) else pose.period
    val motion=rememberInfiniteTransition(label="mascot").animateFloat(0f,1f,
        infiniteRepeatable(tween(period,easing=LinearEasing),RepeatMode.Reverse),label="gesture")
    Box(Modifier.size(44.dp)) {
        androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(R.drawable.shubab_mascot),pose.label,
            Modifier.fillMaxSize().graphicsLayer {
                val p=motion.value-.5f
                rotationZ=when(pose) {MascotPose.DONE -> 24*p; MascotPose.PLAY,MascotPose.MIX -> 9*p; else -> 0f}
                translationY=if(pose==MascotPose.DONE) -kotlin.math.abs(p)*5.dp.toPx() else 0f
            })
        Canvas(Modifier.fillMaxSize()) {
            val p=motion.value
            val u=size.width
            fun pt(x:Float,y:Float)=Offset(x*u,y*u)
            val mint=Color(0xff5af3da)
            when(pose) {
                MascotPose.REST -> {
                    // The approved waiting mascot held a slowly rotating LP.
                    val c=pt(.64f,.76f)
                    drawCircle(Color(0xff101e2b),u*.19f,c)
                    drawCircle(Color(0xffe2eaf0),u*.14f,c,style=Stroke(u*.012f))
                    drawCircle(Color(0xff24cba0),u*.065f,c)
                    rotate(360*p,c) {
                        drawLine(Color(0xffe2eaf0),c+Offset(u*.09f,0f),c+Offset(u*.16f,0f),u*.025f,StrokeCap.Round)
                    }
                }
                MascotPose.LOAD,MascotPose.SAVE -> {
                    val c=pt(.78f,.76f)
                    drawCircle(Color(0xff131622),u*.18f,c)
                    drawCircle(mint,u*.14f,c,style=Stroke(u*.015f))
                    rotate(360*p,c) {drawLine(Color.White,c,pt(.90f,.76f),u*.026f)}
                    drawCircle(Color(0xffe45b87),u*.043f,c)
                }
                MascotPose.MIX -> {
                    drawRoundRect(Color(0xff111924),pt(.42f,.72f),androidx.compose.ui.geometry.Size(.53f*u,.25f*u))
                    for(i in 0..2) {
                        val x=.51f+i*.16f
                        drawLine(Color.LightGray,pt(x,.75f),pt(x,.93f),u*.022f)
                        val y=.77f+.14f*(if(i==1) p else 1f-p)
                        drawLine(mint,pt(x-.042f,y),pt(x+.042f,y),u*.048f)
                    }
                }
                MascotPose.ERROR -> {
                    drawLine(Color.LightGray,pt(.58f,.94f),pt(.85f,.67f),u*.075f,StrokeCap.Round)
                    drawArc(Color.LightGray,15f,250f,false,pt(.77f,.56f),
                        androidx.compose.ui.geometry.Size(.17f*u,.17f*u),style=Stroke(.05f*u))
                }
                MascotPose.PAUSE -> if(p>.96f) {
                    for((x,y) in listOf(.58f to .46f,.77f to .42f)) {
                        drawOval(Color(0xff16151a),pt(x-.085f,y-.06f),androidx.compose.ui.geometry.Size(.17f*u,.115f*u))
                        drawLine(mint,pt(x-.051f,y),pt(x+.051f,y-.014f),u*.015f,StrokeCap.Round)
                    }
                }
                else -> Unit
            }
        }
    }
}

@Composable internal fun StudioActionLabel(label:String, compact:Boolean=false) {
    if(compact) {
        Column(horizontalAlignment=Alignment.CenterHorizontally) {
            StudioActionGlyph(label)
            Text(label,style=MaterialTheme.typography.labelSmall,maxLines=1)
            studioEnglish(null,label)?.let { Text(it,style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant,maxLines=1) }
        }
    } else {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
            StudioActionGlyph(label)
            StudioLabel(label)
        }
    }
}

internal fun soundAccent(id:String): Color = Color(when(id) {
    "bird" -> 0xFF24CBA0; "rain" -> 0xFF398EFF; "bell" -> 0xFFEBC33B
    "thunder" -> 0xFF9564EF; "wind" -> 0xFF20BBD4; "waves" -> 0xFF398EFF
    "stream" -> 0xFF20BBD4; "fire" -> 0xFFED903B; "crickets" -> 0xFFEBC33B; "forest" -> 0xFF92C83E
    "scratch", "laugh", "tapestop" -> 0xFFE34D98
    "impact", "heartbeat", "door" -> 0xFFF05252
    "riser", "steps", "train" -> 0xFFED903B
    "downlifter", "breath", "ambience" -> 0xFF9564EF
    "reverse", "car", "radio" -> 0xFF398EFF
    "whistle", "clap", "clock" -> 0xFFEBC33B
    "ringtone", "crowd", "environment" -> 0xFF20BBD4
    else -> 0xFFED903B
})

@Composable internal fun SoundLibraryGlyph(id: String) {
    val ink = soundAccent(id)
    Canvas(Modifier.size(30.dp)) {
        fun l(x:Float,y:Float,u:Float,v:Float) = drawLine(ink,Offset(size.width*x,size.height*y),Offset(size.width*u,size.height*v),2.dp.toPx(),StrokeCap.Round)
        fun r(x:Float,y:Float,d:Float) = drawCircle(ink,size.width*d,Offset(size.width*x,size.height*y),style=Stroke(2.dp.toPx()))
        fun b(x:Float,y:Float,u:Float,v:Float) { l(x,y,u,y);l(u,y,u,v);l(u,v,x,v);l(x,v,x,y) }
        fun wave(y:Float) { for(i in 0..7) l(.1f+i*.1f,y+if(i%2==0) .06f else -.06f,.2f+i*.1f,y+if(i%2==0) -.06f else .06f) }
        when(id) {
            "bell" -> { l(.2f,.7f,.32f,.3f);l(.32f,.3f,.68f,.3f);l(.68f,.3f,.8f,.7f);l(.15f,.7f,.85f,.7f);r(.5f,.83f,.06f) }
            "whistle" -> { r(.65f,.55f,.22f);b(.12f,.35f,.48f,.55f);l(.65f,.12f,.65f,.23f) }
            "riser", "downlifter" -> { val up=id=="riser";val y=if(up) .2f else .8f;l(.15f,1-y,.85f,y);l(.55f,y,.85f,y);l(.85f,y,.85f,if(up) .5f else .5f) }
            "impact" -> { for(i in 0..7) { val a=i*Math.PI/4; l(.5f,.5f,.5f+.4f*kotlin.math.cos(a).toFloat(),.5f+.4f*kotlin.math.sin(a).toFloat()) } }
            "rain" -> { for(i in 0..2) { val x=.25f+i*.25f;l(x,.2f,x-.1f,.45f);l(x,.58f,x-.1f,.83f) } }
            "wind" -> { l(.1f,.3f,.8f,.3f);l(.2f,.5f,.95f,.5f);l(.1f,.7f,.65f,.7f) }
            "scratch" -> { r(.5f,.5f,.38f);r(.5f,.5f,.12f);l(.7f,.15f,.9f,.05f);l(.7f,.15f,.58f,.45f) }
            "reverse" -> { l(.8f,.3f,.2f,.3f);l(.2f,.3f,.4f,.1f);l(.2f,.3f,.4f,.5f);l(.8f,.3f,.8f,.75f);l(.8f,.75f,.35f,.75f) }
            "tapestop" -> { b(.12f,.22f,.88f,.78f);r(.33f,.5f,.12f);r(.67f,.5f,.12f) }
            "radio" -> { b(.12f,.32f,.88f,.85f);l(.2f,.32f,.75f,.08f);r(.68f,.58f,.14f);l(.23f,.48f,.43f,.48f);l(.23f,.65f,.43f,.65f) }
            "thunder" -> { l(.58f,.08f,.22f,.55f);l(.22f,.55f,.55f,.55f);l(.55f,.55f,.4f,.92f);l(.4f,.92f,.8f,.4f);l(.8f,.4f,.48f,.4f) }
            "waves", "stream" -> { wave(.35f);wave(.65f);if(id=="stream") wave(.85f) }
            "bird" -> { l(.1f,.35f,.5f,.65f);l(.5f,.65f,.9f,.35f);l(.1f,.35f,.35f,.4f);l(.9f,.35f,.65f,.4f) }
            "heartbeat" -> { l(.08f,.55f,.3f,.55f);l(.3f,.55f,.42f,.2f);l(.42f,.2f,.58f,.8f);l(.58f,.8f,.7f,.55f);l(.7f,.55f,.92f,.55f) }
            "clock" -> { r(.5f,.5f,.4f);l(.5f,.5f,.5f,.23f);l(.5f,.5f,.72f,.58f) }
            "ringtone" -> { b(.3f,.12f,.7f,.88f);l(.42f,.75f,.58f,.75f);l(.12f,.3f,.12f,.6f);l(.88f,.3f,.88f,.6f) }
            "clap" -> { for(i in 0..3) l(.25f+i*.15f,.15f,.4f+i*.1f,.5f);l(.4f,.5f,.35f,.8f);l(.35f,.8f,.7f,.85f);l(.7f,.85f,.85f,.45f) }
            "fire" -> { l(.5f,.08f,.2f,.55f);l(.2f,.55f,.3f,.85f);l(.3f,.85f,.7f,.85f);l(.7f,.85f,.8f,.55f);l(.8f,.55f,.5f,.08f);l(.5f,.5f,.4f,.75f);l(.4f,.75f,.6f,.75f) }
            "crickets" -> { r(.5f,.45f,.18f);l(.35f,.32f,.15f,.1f);l(.65f,.32f,.85f,.1f);l(.35f,.55f,.1f,.8f);l(.65f,.55f,.9f,.8f) }
            "forest" -> { for(x in listOf(.28f,.72f)) { l(x,.12f,x-.22f,.65f);l(x-.22f,.65f,x+.22f,.65f);l(x+.22f,.65f,x,.12f);l(x,.65f,x,.9f) } }
            "steps" -> { r(.32f,.3f,.15f);r(.68f,.7f,.15f);l(.32f,.48f,.32f,.57f);l(.68f,.88f,.68f,.95f) }
            "breath" -> { wave(.5f);l(.15f,.25f,.45f,.25f);l(.55f,.75f,.85f,.75f) }
            "train" -> { b(.25f,.12f,.75f,.75f);b(.34f,.22f,.66f,.45f);r(.36f,.61f,.05f);r(.64f,.61f,.05f);l(.35f,.75f,.15f,.95f);l(.65f,.75f,.85f,.95f) }
            "car" -> { b(.1f,.45f,.9f,.72f);l(.2f,.45f,.35f,.22f);l(.35f,.22f,.65f,.22f);l(.65f,.22f,.8f,.45f);r(.28f,.76f,.1f);r(.72f,.76f,.1f) }
            "door" -> { b(.22f,.1f,.78f,.9f);r(.65f,.52f,.04f) }
            "ambience" -> { r(.5f,.5f,.12f);r(.5f,.5f,.27f);r(.5f,.5f,.42f) }
            "laugh" -> { r(.5f,.5f,.4f);r(.35f,.38f,.04f);r(.65f,.38f,.04f);l(.3f,.58f,.5f,.72f);l(.5f,.72f,.7f,.58f) }
            "crowd" -> { for(x in listOf(.2f,.5f,.8f)) { r(x,.35f,.1f);l(x,.45f,x,.8f);l(x-.1f,.65f,x+.1f,.65f) } }
            "environment" -> { for(i in 0..6) { val x=.14f+i*.12f;l(x,.8f,x,.2f+(i%3)*.18f) } }
            else -> wave(.5f)
        }
    }
}
