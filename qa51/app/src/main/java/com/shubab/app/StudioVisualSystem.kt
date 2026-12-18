package com.shubab.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val studioFont = FontFamily(
    androidx.compose.ui.text.font.Font(R.font.pretendard_regular, FontWeight.Normal),
    androidx.compose.ui.text.font.Font(R.font.pretendard_medium, FontWeight.Medium),
    androidx.compose.ui.text.font.Font(R.font.pretendard_semibold, FontWeight.SemiBold),
)

private fun studioType(size:Int, weight:FontWeight=FontWeight.Normal) = TextStyle(fontFamily=studioFont,fontSize=size.sp,fontWeight=weight,letterSpacing=0.sp,lineHeight=(size+5).sp)
internal val StudioTypography = Typography(displayLarge=studioType(40,FontWeight.SemiBold),displayMedium=studioType(34,FontWeight.SemiBold),displaySmall=studioType(30,FontWeight.SemiBold),headlineLarge=studioType(28,FontWeight.SemiBold),headlineMedium=studioType(24,FontWeight.SemiBold),headlineSmall=studioType(21,FontWeight.SemiBold),titleLarge=studioType(26,FontWeight.SemiBold),titleMedium=studioType(19,FontWeight.SemiBold),titleSmall=studioType(15,FontWeight.SemiBold),bodyLarge=studioType(16),bodyMedium=studioType(14,FontWeight.Medium),bodySmall=studioType(12),labelLarge=studioType(13,FontWeight.Medium),labelMedium=studioType(12),labelSmall=studioType(11))

@Composable internal fun StudioHeading(label:String, modifier:Modifier=Modifier) {
    Column(modifier) {
        val english=studioEnglish(null,label) ?: label.substringAfter(" / ","")
        Text(LocalStudioLanguage.current.primary(label.substringBefore(" / "),english),style=MaterialTheme.typography.titleMedium)
        LocalStudioLanguage.current.secondary(english)?.let { Text(it,style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable internal fun StudioSwitch(checked:Boolean, onCheckedChange:(Boolean)->Unit, enabled:Boolean=true) {
    val accent=controlAccent()
    val muted=MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.heightIn(min=48.dp).toggleable(value=checked,enabled=enabled,role=Role.Switch,onValueChange=onCheckedChange).padding(horizontal=4.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        Text(if(checked) "ON" else "OFF",modifier=Modifier.width(27.dp),color=if(checked) accent else muted,style=MaterialTheme.typography.labelSmall)
        Box(Modifier.size(38.dp,22.dp).background(if(checked) accent.copy(alpha=.28f) else muted.copy(alpha=.18f),RoundedCornerShape(12.dp)),contentAlignment=if(checked) Alignment.CenterEnd else Alignment.CenterStart) {
            Box(Modifier.padding(3.dp).size(16.dp).background(if(checked) accent else muted,RoundedCornerShape(9.dp)))
        }
    }
}

// Native Slider owns interaction and accessibility; our canvas owns the appearance.
@Composable internal fun StudioSlider(value:Float,onValueChange:(Float)->Unit,modifier:Modifier=Modifier,enabled:Boolean=true,valueRange:ClosedFloatingPointRange<Float> = 0f..1f,steps:Int=0) {
    val c=MaterialTheme.colorScheme
    val fraction=((value-valueRange.start)/(valueRange.endInclusive-valueRange.start).coerceAtLeast(.0001f)).coerceIn(0f,1f)
    val ink=controlAccent().copy(alpha=if(enabled) 1f else .32f)
    Box(modifier=modifier.heightIn(min=44.dp),contentAlignment=Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val inset=12.dp.toPx().coerceAtMost(size.width*.5f)
            val y=size.height*.5f
            val end=size.width-inset
            val x=inset+(end-inset)*fraction
            drawLine(c.onSurfaceVariant.copy(alpha=.20f),Offset(inset,y),Offset(end,y),4.dp.toPx(),StrokeCap.Round)
            if(fraction>0f) drawLine(ink,Offset(inset,y),Offset(x,y),4.dp.toPx(),StrokeCap.Round)
            drawCircle(c.surface,8.dp.toPx(),Offset(x,y))
            drawCircle(ink,6.dp.toPx(),Offset(x,y))
        }
        Slider(value=value.coerceIn(valueRange),onValueChange=onValueChange,modifier=Modifier.fillMaxWidth().height(48.dp),enabled=enabled,valueRange=valueRange,steps=steps,
            colors=SliderDefaults.colors(thumbColor=Color.Transparent,activeTrackColor=Color.Transparent,inactiveTrackColor=Color.Transparent,activeTickColor=Color.Transparent,inactiveTickColor=Color.Transparent,disabledThumbColor=Color.Transparent,disabledActiveTrackColor=Color.Transparent,disabledInactiveTrackColor=Color.Transparent,disabledActiveTickColor=Color.Transparent,disabledInactiveTickColor=Color.Transparent))
    }
}

@Composable internal fun PresetGlyph(value:Any?,label:String,index:Int,glyphSize:Dp=32.dp) {
    val palette=listOf(0xFF9564EF,0xFF398EFF,0xFFF05252,0xFFED903B,0xFFEBC33B,0xFF24CBA0,0xFFE34D98,0xFF20BBD4,0xFF92C83E)
    val fxIndex=listOf("리버브","코러스","트레몰로","딜레이","디스토션","플랜저","페이저","글리치","피치 시프트","그래뉼러","스펙트럴 프리즈","보컬 찹","보컬 크러시","보컬 먹먹함","보컬 더블트래킹").indexOfFirst { label.startsWith(it) }
    // Explicit approved per-effect colors; do not tint entire preset families.
    val fxColors=listOf(0,1,2,3,4,5,6,7,8,0,1,5,3,5,0)
    val qualityColors=mapOf("저음 강화" to 0,"808 베이스 강화" to 1,"킥 타격감" to 2,"스네어 타격감" to 3,"하이햇 선명도" to 4,"비트 펀치" to 5,"보컬 선명도" to 6,"먹먹함 제거" to 7,"고음 강화" to 8,"원래 목소리" to 8)
    val colorIndex=when {
        value is VoiceScene -> when(value) {
            VoiceScene.CLASSIC -> 1; VoiceScene.SOFT_MELODY_VOCODER -> 7; VoiceScene.ROBOT -> 5; VoiceScene.MELODIC_ROBOT -> 3
            VoiceScene.SOFT -> 7; VoiceScene.HARD -> 2; VoiceScene.ADDITIVE -> 4
            VoiceScene.DREAM -> 0; VoiceScene.ABSTRACT -> 6; VoiceScene.SPECTRAL -> 1
            VoiceScene.GRANULAR -> 6; VoiceScene.FILTER -> 8; VoiceScene.MELODY_VEIL -> 7
        }
        value is BassKind -> when(value) { BassKind.B808 -> 3; BassKind.SUB -> 7; BassKind.SYNTH -> 0; BassKind.ACID -> 4; BassKind.REESE -> 1; BassKind.SLAP -> 6; BassKind.ACOUSTIC -> 3; BassKind.ELECTRIC -> 5 }
        label in qualityColors -> qualityColors.getValue(label)
        fxIndex>=0 -> fxColors[fxIndex]
        value is BeatPattern -> (value.ordinal+2)%palette.size
        value is BassPattern -> (value.ordinal+3)%palette.size
        value is VoiceEngine -> (value.ordinal+1)%palette.size
        value is ExternalCarrier || value is Carrier -> 7
        value is EqTarget -> 1
        value is ExportFormat -> 4
        else -> (label.hashCode() and Int.MAX_VALUE)%palette.size
    }
    val ink=Color(palette[colorIndex])
    val kind=when(value) {
        is BeatPattern -> 10+value.ordinal
        is BassPattern -> 30+value.ordinal
        is BassKind -> 40+value.ordinal
        is VoiceScene -> if (value == VoiceScene.MELODY_VEIL || value == VoiceScene.SOFT_MELODY_VOCODER) 54 else 50+value.ordinal
        is VoiceEngine -> 80+value.ordinal
        is ExternalCarrier -> 90+value.ordinal
        is Carrier -> 100+value.ordinal
        is EqTarget -> 110+value.ordinal
        is ExportFormat -> 120+value.ordinal
        else -> if(fxIndex>=0) 180+fxIndex else when(label) { "보컬 볼륨"->170; "반주 볼륨"->171; "포먼트 변형"->172; "공간 울림", "잔향", "울림 정도"->173; "목소리 겹치기"->174; "소리 번짐", "번짐 정도"->175; "Attack"->138; "Release"->139; "신스 질감"->157; "비트 강도"->158; "겹침 정도"->131; "음색"->165; "하모닉 재합성"->166; "하이브리드"->167; "변환 강도"->168; "포먼트 억제"->169; "베이스 억제 강도"->159; "드럼 억제 강도"->160; "베이스 강도"->161; "비트 선명도"->162; "클린 신스"->163; "스펙트럴 블러"->164; "킥 강도"->2; "스네어 강도"->3; "하이햇 강도"->4; "타격감"->5; "음색 밝기"->140; "높은 소리 선명도"->8; "탁한 소리 줄이기"->7; "음높이 고정"->154; "원곡 음높이 따라가기 · 실험용"->155; "삽입 위치"->156; "신시사이저 질감"->157; "비트 음량"->158; "저음 깊이"->150; "페이드 인"->151; "디퓨전"->152; "부드러움"->153; "펄스파 섞기"->91; "높은 배음", "하모닉 질감"->58; "큰 소리 눌러주기"->144; "스윙 강도"->145; "좌우 위치"->146; "페이드 아웃"->147; "저역 범위"->148; "변환된 소리 비율", "효과 믹스"->149; "반응 시작 시간"->138; "잔류 시간"->139; "밝기"->140; "좌우로 펼치기"->133; "합성 소리 높이"->141; "과한 음량 제한"->142; "강한 음색 모드"->143; "출력 음량"->134; "저음 강화"->0; "808 베이스 강화"->1; "킥 타격감"->2; "스네어 타격감"->3; "하이햇 선명도"->4; "비트 펀치"->5; "보컬 선명도"->6; "먹먹함 제거"->7; "고음 강화"->8; "킥"->2; "스네어"->3; "하이햇·심벌"->4; "필터"->60; "음표 길이"->136; "배음"->58; "흐림"->137; "기계적인 느낌"->51; "원본 목소리 혼합"->131; "목소리 뭉개기"->137; else->when { label.contains("잔향") || label.contains("울림") -> 130; label.contains("겹치") -> 131; label.contains("번짐") -> 137; label.contains("그레인") || label.contains("그래뉼러") -> 59; label.contains("포먼트") -> 132; label.contains("공간") || label.contains("좌우") -> 133; label.contains("음량") || label.contains("강도") -> 134; label.contains("페이드") -> 135; label.contains("길이") || label.contains("위치") -> 136; label.contains("원래") -> 6; label.contains("고정") -> 51; label.contains("따라가기") -> 52; else -> 200 } }
    }
    val surfaceInk=MaterialTheme.colorScheme.surface
    Canvas(Modifier.size(glyphSize)) {
        val w=size.width; val h=size.height; val sw=1.8.dp.toPx()
        fun l(x:Float,y:Float,a:Float,b:Float)=drawLine(ink,Offset(x*w,y*h),Offset(a*w,b*h),sw,StrokeCap.Round)
        fun ring(x:Float,y:Float,r:Float)=drawCircle(ink,r*w,Offset(x*w,y*h),style=Stroke(sw))
        fun wave(points:List<Float>) { for(i in 1 until points.size) l((i-1f)/(points.size-1),points[i-1],i.toFloat()/(points.size-1),points[i]) }
        when {
            value is BeatPattern -> { for(i in 0..15) { val bit=1 shl i; val x=(i+.5f)/16f; if(value.kick and bit !=0) l(x,.2f,x,.42f); if(value.snare and bit !=0) l(x,.48f,x,.68f); if(value.hat and bit !=0) ring(x,.83f,.018f) } }
            value is BassPattern -> { for(i in 0..15) if(value.mask and (1 shl i) !=0) l(.06f+i*.058f,.25f,.06f+i*.058f,.8f) }
            kind==0 -> { for(i in 0..3) l(.17f+i*.22f,.85f,.17f+i*.22f,.18f+i*.15f) }
            kind==1 || kind==40 -> {ring(.5f,.5f,.37f);ring(.5f,.5f,.23f);ring(.5f,.5f,.07f)}
            kind==5 -> {l(.55f,.08f,.22f,.53f);l(.22f,.53f,.57f,.53f);l(.57f,.53f,.42f,.92f);l(.42f,.92f,.82f,.39f);l(.82f,.39f,.48f,.39f);l(.48f,.39f,.55f,.08f)}
            kind==41 -> {wave(listOf(.5f,.22f,.12f,.22f,.5f,.78f,.88f,.78f,.5f));l(.1f,.94f,.9f,.94f)}
            kind==42 -> {wave(listOf(.8f,.15f,.8f,.15f,.8f,.15f,.8f))}
            kind==54 -> {for(i in 0..2){val x=.12f+i*.28f;l(x,.8f,x+.23f,.18f);l(x+.23f,.18f,x+.23f,.8f)}}
            kind==43 -> {wave(listOf(.8f,.8f,.25f,.25f,.65f,.65f,.1f,.1f));ring(.83f,.82f,.07f)}
            kind==44 || kind==131 -> {wave(listOf(.5f,.2f,.8f,.2f,.8f,.5f));l(.1f,.15f,.9f,.15f);l(.1f,.85f,.9f,.85f)}
            kind==45 -> {l(.25f,.85f,.72f,.15f);l(.4f,.85f,.87f,.15f);ring(.25f,.25f,.12f);ring(.75f,.75f,.12f)}
            kind==50 || kind==80 -> {for(i in 0..3){val x=.17f+i*.22f;l(x,.12f,x,.88f);ring(x,.3f+(i%2)*.4f,.06f)}}
            kind==53 -> wave(listOf(.5f,.25f,.5f,.75f,.5f,.25f,.5f,.75f,.5f))
            kind==94 -> wave(listOf(.8f,.5f,.2f,.5f,.8f,.5f,.2f,.5f,.8f))
            kind==55 -> {for(i in 0..4) l(.1f+i*.19f,.85f,.1f+i*.19f,.12f+i*.13f)}
            kind==56 -> {ring(.43f,.48f,.32f);drawCircle(surfaceInk,.25f*w,Offset(.58f*w,.36f*h));ring(.81f,.2f,.06f)}
            kind==57 -> {l(.1f,.7f,.35f,.15f);l(.35f,.15f,.85f,.55f);l(.85f,.55f,.2f,.85f);l(.2f,.85f,.1f,.7f);ring(.5f,.5f,.12f)}
            kind==58 -> {for(i in 0..5) l(.1f+i*.16f,.85f,.1f+i*.16f,.15f+(i%3)*.19f)}
            kind==59 -> {for(i in 0..8) ring(.18f+(i%3)*.32f,.18f+(i/3)*.32f,.055f)}
            kind==60 -> {l(.12f,.15f,.88f,.15f);l(.12f,.15f,.43f,.55f);l(.88f,.15f,.57f,.55f);l(.43f,.55f,.43f,.88f);l(.57f,.55f,.57f,.88f)}
            kind==90 || kind==102 -> {for(i in 0..2){val x=.08f+i*.3f;l(x,.8f,x+.26f,.2f);l(x+.26f,.2f,x+.26f,.8f)}}
            kind==93 || kind==100 -> wave(List(17){i->.5f+.33f*kotlin.math.sin(i*Math.PI/8).toFloat()})
            kind==112 -> { ring(.5f,.5f,.37f); ring(.5f,.5f,.11f); l(.5f,.13f,.5f,.39f); l(.87f,.5f,.61f,.5f) }
            kind==110 || kind==133 -> {ring(.3f,.5f,.2f);ring(.7f,.5f,.2f);l(.08f,.5f,.92f,.5f)}
            kind==111 -> {ring(.5f,.32f,.18f);l(.5f,.5f,.5f,.88f);l(.25f,.88f,.75f,.88f)}
            kind in 120..127 -> {
                l(.2f,.1f,.62f,.1f);l(.62f,.1f,.82f,.3f);l(.82f,.3f,.82f,.9f);l(.82f,.9f,.2f,.9f);l(.2f,.9f,.2f,.1f)
                l(.62f,.1f,.62f,.3f);l(.62f,.3f,.82f,.3f)
                when(kind) {
                    in 120..122 -> { for(i in 0..(kind-119)) { val x=.32f+i*.11f; l(x,.72f,x,.45f+(i%2)*.12f) } }
                    in 123..124 -> { l(.32f,.48f,.69f,.48f);l(.32f,.7f,.69f,.7f);l(.32f,.48f,.43f,.37f);l(.69f,.7f,.58f,.81f);if(kind==124) l(.5f,.48f,.5f,.7f) }
                    else -> {ring(.42f,.7f,.075f);l(.49f,.7f,.49f,.43f);l(.49f,.43f,.69f,.48f);for(i in 0..(kind-125)) l(.6f+i*.055f,.59f,.6f+i*.055f,.74f)}
                }
            }
            kind==130 -> {for(i in 1..3) ring(.5f,.5f,i*.13f)}
            kind==132 -> {ring(.5f,.5f,.32f);l(.2f,.5f,.8f,.5f);l(.5f,.2f,.5f,.8f)}
            kind==134 -> {l(.15f,.85f,.15f,.55f);l(.5f,.85f,.5f,.35f);l(.85f,.85f,.85f,.15f)}
            kind==135 -> {l(.1f,.85f,.9f,.85f);l(.1f,.85f,.9f,.15f)}
            kind==137 -> { for(i in 0..4) { val x=.12f+i*.19f; l(x,.2f+i*.10f,x,.8f-i*.10f) } }
            kind==138 -> {l(.08f,.85f,.32f,.85f);l(.32f,.85f,.48f,.15f);l(.48f,.15f,.92f,.15f)}
            kind==139 -> {l(.08f,.15f,.3f,.15f);l(.3f,.15f,.65f,.85f);l(.65f,.85f,.92f,.85f)}
            kind==140 -> {ring(.5f,.5f,.2f);for(i in 0..7){val a=i*Math.PI/4;val x=kotlin.math.cos(a).toFloat();val y=kotlin.math.sin(a).toFloat();l(.5f+x*.29f,.5f+y*.29f,.5f+x*.43f,.5f+y*.43f)}}
            kind==141 -> {wave(listOf(.75f,.55f,.75f,.4f,.6f,.2f,.4f));l(.65f,.12f,.92f,.12f);l(.92f,.12f,.92f,.39f)}
            kind==142 -> {l(.1f,.25f,.9f,.25f);wave(listOf(.8f,.25f,.25f,.8f,.25f,.25f,.8f))}
            kind==143 -> {wave(listOf(.5f,.1f,.9f,.1f,.9f,.5f));l(.1f,.95f,.9f,.95f)}
            kind==144 -> {l(.1f,.85f,.9f,.85f);l(.1f,.85f,.1f,.1f);l(.1f,.85f,.5f,.45f);l(.5f,.45f,.9f,.28f)}
            kind==145 -> {for(i in 0..3){val x=listOf(.12f,.42f,.58f,.88f)[i];l(x,.25f,x,.75f)};l(.12f,.12f,.88f,.12f)}
            kind==146 -> {l(.1f,.5f,.9f,.5f);ring(.35f,.5f,.12f);l(.1f,.35f,.1f,.65f);l(.9f,.35f,.9f,.65f)}
            kind==147 -> {l(.1f,.15f,.9f,.85f);l(.1f,.85f,.9f,.85f)}
            kind==148 -> {l(.1f,.2f,.4f,.2f);l(.4f,.2f,.7f,.8f);l(.7f,.8f,.9f,.8f)}
            kind==150 -> {wave(listOf(.5f,.2f,.5f,.8f,.5f));l(.1f,.92f,.9f,.92f)}
            kind==151 -> {l(.1f,.85f,.9f,.15f);l(.1f,.85f,.9f,.85f)}
            kind==152 -> {ring(.5f,.5f,.09f);ring(.5f,.5f,.25f);ring(.5f,.5f,.42f)}
            kind==153 -> {wave(listOf(.65f,.48f,.35f,.32f,.35f,.48f,.65f))}
            kind==154 -> {ring(.5f,.38f,.18f);l(.5f,.56f,.5f,.88f);l(.28f,.88f,.72f,.88f);l(.12f,.12f,.88f,.12f)}
            kind==155 -> {wave(listOf(.75f,.75f,.5f,.5f,.22f,.22f,.4f));ring(.83f,.18f,.07f)}
            kind==156 -> {l(.12f,.78f,.88f,.78f);l(.5f,.12f,.5f,.9f);l(.32f,.12f,.68f,.12f);l(.32f,.12f,.5f,.32f);l(.68f,.12f,.5f,.32f)}
            kind==157 -> {wave(listOf(.5f,.15f,.85f,.15f,.85f,.5f));l(.12f,.92f,.88f,.92f)}
            kind==158 -> {for(i in 0..3){val x=.14f+i*.23f;l(x,.85f,x,.85f-(i+1)*.17f)};l(.12f,.95f,.88f,.95f)}
            kind==159 -> {wave(listOf(.5f,.2f,.5f,.8f,.5f));l(.68f,.16f,.92f,.16f)}
            kind==160 -> {ring(.38f,.55f,.29f);ring(.38f,.55f,.10f);l(.68f,.16f,.92f,.16f)}
            kind==161 -> {wave(listOf(.5f,.15f,.5f,.85f,.5f));l(.76f,.18f,.94f,.18f);l(.85f,.09f,.85f,.27f)}
            kind==162 -> {l(.12f,.8f,.3f,.8f);l(.3f,.8f,.4f,.12f);l(.4f,.12f,.52f,.8f);l(.52f,.8f,.88f,.8f)}
            kind==163 -> wave(List(17){i->.5f+.32f*kotlin.math.sin(i*Math.PI/4).toFloat()})
            kind==164 -> {for(i in 0..4){val x=.15f+i*.17f;ring(x,.5f,.05f+i*.018f)}}
            kind==165 -> {wave(listOf(.5f,.2f,.65f,.3f,.8f,.5f));l(.1f,.9f,.9f,.9f)}
            kind==166 -> {for(i in 0..4){val x=.16f+i*.17f;l(x,.85f,x,.18f+i*.12f)}}
            kind==167 -> {ring(.35f,.5f,.27f);ring(.65f,.5f,.27f);l(.5f,.35f,.5f,.65f)}
            kind==168 -> {l(.15f,.8f,.85f,.8f);for(i in 0..3){val x=.2f+i*.2f;l(x,.75f,x,.65f-i*.15f)}}
            kind==170 -> {ring(.36f,.27f,.15f);l(.2f,.45f,.2f,.62f);l(.2f,.62f,.36f,.76f);l(.36f,.76f,.52f,.62f);l(.52f,.62f,.52f,.45f);l(.36f,.76f,.36f,.9f);l(.7f,.65f,.7f,.35f);l(.85f,.8f,.85f,.2f)}
            kind==171 -> {ring(.28f,.72f,.12f);l(.4f,.72f,.4f,.2f);l(.4f,.2f,.65f,.32f);l(.72f,.6f,.72f,.4f);l(.87f,.8f,.87f,.2f)}
            kind==172 -> {wave(listOf(.75f,.65f,.2f,.65f,.75f,.5f,.3f,.65f));l(.2f,.1f,.8f,.1f);l(.65f,.02f,.8f,.1f);l(.65f,.18f,.8f,.1f)}
            kind==173 -> {for(i in 1..3) ring(.5f,.5f,i*.13f);ring(.5f,.5f,.04f)}
            kind==174 -> {wave(listOf(.35f,.12f,.58f,.12f,.35f));wave(listOf(.7f,.47f,.93f,.47f,.7f))}
            kind==180 -> {for(i in 1..3) ring(.5f,.5f,i*.13f)}
            kind==181 -> {wave(listOf(.5f,.2f,.8f,.2f,.8f,.5f));l(.1f,.15f,.9f,.15f)}
            kind==182 -> wave(List(17){i->.5f+.35f*kotlin.math.sin(i*Math.PI/4).toFloat()})
            kind==183 -> {for(i in 0..3) l(.15f+i*.22f,.85f,.15f+i*.22f,.15f+i*.17f)}
            kind==184 -> wave(listOf(.8f,.8f,.2f,.2f,.8f,.8f,.2f,.2f))
            kind==185 -> {wave(listOf(.5f,.15f,.85f,.15f,.85f,.5f));l(.1f,.5f,.9f,.5f)}
            kind==186 -> {ring(.35f,.5f,.25f);ring(.65f,.5f,.25f)}
            kind==187 -> wave(listOf(.5f,.1f,.1f,.8f,.8f,.3f,.3f,.9f,.5f))
            kind==188 -> {l(.5f,.1f,.5f,.9f);l(.5f,.1f,.25f,.35f);l(.5f,.1f,.75f,.35f);l(.5f,.9f,.25f,.65f);l(.5f,.9f,.75f,.65f)}
            kind==189 -> {for(i in 0..8) ring(.18f+(i%3)*.32f,.18f+(i/3)*.32f,.055f)}
            kind==190 -> {for(i in 0..2){val a=i*Math.PI/3;val x=.38f*kotlin.math.cos(a).toFloat();val y=.38f*kotlin.math.sin(a).toFloat();l(.5f-x,.5f-y,.5f+x,.5f+y)}}
            kind==191 -> { for(i in 0..2) { val x=.1f+i*.30f; l(x,.72f,x,.27f); l(x,.27f,x+.17f,.27f); l(x+.17f,.27f,x+.17f,.72f) }; l(.08f,.82f,.92f,.82f) }
            kind==192 -> { l(.1f,.77f,.25f,.77f); l(.25f,.77f,.25f,.59f); l(.25f,.59f,.47f,.59f); l(.47f,.59f,.47f,.35f); l(.47f,.35f,.70f,.35f);l(.70f,.35f,.70f,.15f);l(.70f,.15f,.9f,.15f) }
            kind==193 -> {
                l(.12f,.76f,.89f,.76f)
                l(.14f,.32f,.42f,.32f)
                l(.42f,.32f,.56f,.39f)
                l(.56f,.39f,.68f,.53f)
                l(.68f,.53f,.85f,.66f)
            }
            kind==194 -> {
                l(.08f,.68f,.28f,.32f); l(.28f,.32f,.46f,.62f); l(.46f,.62f,.66f,.28f)
                l(.33f,.78f,.51f,.42f); l(.51f,.42f,.69f,.73f); l(.69f,.73f,.9f,.37f)
            }
            kind==175 -> {for(i in 0..4){val x=.15f+i*.17f;l(x,.25f+i*.05f,x,.75f-i*.05f);ring(x,.5f,.035f)}}
            kind==169 -> {wave(listOf(.65f,.25f,.65f,.25f,.65f));l(.15f,.85f,.85f,.15f)}
            kind==149 -> {ring(.38f,.5f,.28f);ring(.62f,.5f,.28f)}
            kind==136 -> {ring(.5f,.5f,.38f);l(.5f,.5f,.5f,.22f);l(.5f,.5f,.73f,.6f)}
            kind==2 -> {ring(.5f,.5f,.36f);ring(.5f,.5f,.12f);l(.5f,.5f,.85f,.12f)}
            kind==3 -> {l(.12f,.35f,.88f,.35f);l(.12f,.65f,.88f,.65f);l(.12f,.35f,.12f,.65f);l(.88f,.35f,.88f,.65f);l(.15f,.12f,.65f,.35f);l(.85f,.12f,.35f,.35f)}
            kind==4 -> {l(.08f,.38f,.92f,.38f);l(.15f,.48f,.85f,.48f);l(.5f,.1f,.5f,.9f);l(.28f,.9f,.72f,.9f)}
            kind==6 -> {ring(.5f,.32f,.18f);l(.23f,.4f,.23f,.57f);l(.77f,.4f,.77f,.57f);l(.23f,.57f,.5f,.73f);l(.77f,.57f,.5f,.73f);l(.5f,.73f,.5f,.9f)}
            kind==7 -> {l(.1f,.25f,.9f,.25f);l(.25f,.5f,.75f,.5f);l(.4f,.75f,.6f,.75f)}
            kind==8 -> {l(.12f,.8f,.88f,.2f);l(.55f,.2f,.88f,.2f);l(.88f,.2f,.88f,.53f)}
            kind==51 || kind==52 -> {l(.2f,.25f,.8f,.25f);l(.2f,.75f,.8f,.75f);l(.2f,.25f,.2f,.75f);l(.8f,.25f,.8f,.75f);ring(.37f,.44f,.06f);ring(.63f,.44f,.06f);l(.36f,.62f,.64f,.62f);l(.5f,.25f,.5f,.08f);if(kind==52) { l(.12f,.94f,.32f,.94f); l(.32f,.94f,.32f,.85f); l(.32f,.85f,.58f,.85f); l(.58f,.85f,.58f,.78f); l(.58f,.78f,.88f,.78f) }}
            kind==91 -> {wave(listOf(.8f,.15f,.15f,.8f,.8f,.15f,.15f,.8f))}
            kind==101 -> wave(listOf(.8f,.5f,.2f,.5f,.8f,.5f,.2f,.5f,.8f))
            kind==92 -> {for(i in 0..4){val x=.12f+i*.19f;l(x,.88f,x,.18f+i*.14f)}}
            kind==83 -> {for(i in 0..3){val x=.12f+i*.22f;l(x,.85f,x,.2f);l(x,.2f,x+.13f,.2f);l(x+.13f,.2f,x+.13f,.85f)}}
            kind==84 -> {for(i in 0..5){val x=.12f+i*.15f;l(x,.85f,x,.2f+(i%3)*.18f)}}
            kind==85 -> {for(i in 0..8) ring(.18f+(i%3)*.32f,.18f+(i/3)*.32f,.035f+(i%3)*.018f)}
            kind==86 -> {for(i in 0..3){val x=.18f+i*.21f;l(x,.85f,x,.15f);ring(x,.28f+(i%2)*.4f,.065f)}}
            kind==81 -> { ring(.5f,.48f,.34f); ring(.37f,.43f,.05f); ring(.63f,.43f,.05f); l(.36f,.65f,.64f,.65f); l(.5f,.14f,.5f,.04f) }
            kind==82 -> { wave(listOf(.5f,.15f,.85f,.15f,.85f,.5f)); ring(.5f,.5f,.42f) }
            else -> { // Neutral adjustment symbol for controls without a dedicated glyph.
                for(i in 0..2) { val x=.22f+i*.28f; val y=.3f+(i%2)*.4f; l(x,.12f,x,y-.09f); l(x,y+.09f,x,.88f); ring(x,y,.09f) }
            }
        }
    }
}

/** One shared card for the approved home, preset, FX and library grids. */
@Composable internal fun ApprovedTile(
    title:String, english:String?, modifier:Modifier=Modifier, selected:Boolean=false,
    enabled:Boolean=true, state:String?=null, stateColor:Color=Color(0xFFA2AEB9),
    onClick:()->Unit, highlight:Color?=null, tintStrength:Float=.14f, selectionRole:Role?=null, glyph:@Composable ()->Unit
) {
    val shape=StudioControlShape
    val language=LocalStudioLanguage.current
    val colors=MaterialTheme.colorScheme
    Column(modifier.height(if(language == StudioLanguage.BOTH) 124.dp else 104.dp).clip(shape)
        .studioFinish(enabled)
        .then(if(selected) Modifier.drawWithContent {
            drawContent()
            val cx=size.width-11.dp.toPx()
            val cy=11.dp.toPx()
            val u=1.dp.toPx()
            drawCircle(highlight ?: colors.primary,7*u,Offset(cx,cy))
            drawLine(colors.surface,Offset(cx-3*u,cy),Offset(cx-u,cy+2*u),1.6f*u,StrokeCap.Round)
            drawLine(colors.surface,Offset(cx-u,cy+2*u),Offset(cx+3*u,cy-2*u),1.6f*u,StrokeCap.Round)
        } else Modifier)
        .background((highlight ?: controlAccent()).copy(alpha=if(selected) .20f else if(highlight!=null) tintStrength.coerceAtMost(.08f) else 0f).compositeOver(colors.surfaceContainerHigh))
        .border(if(selected) 2.dp else 1.dp,if(selected) highlight ?: controlAccent() else Color(0xFF35495B),shape)
        .then(if(selectionRole==null) Modifier.clickable(enabled=enabled,role=Role.Button,onClick=onClick)
            else Modifier.selectable(selected,enabled=enabled,role=selectionRole,onClick=onClick))
        .padding(horizontal=5.dp,vertical=6.dp),
        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
        glyph()
        Spacer(Modifier.height(4.dp))
        DualName(title,english,Modifier.fillMaxWidth(),MaterialTheme.typography.bodyMedium,
            colors.onSurface,lines=2,englishLines=2)
        if(state!=null) FitStudioText(state,color=stateColor,style=MaterialTheme.typography.labelSmall,align=TextAlign.Center)

    }
}
