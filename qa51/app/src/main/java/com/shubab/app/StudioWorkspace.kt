package com.shubab.app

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
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight

/** Shared navigation shell. Only the work area scrolls; audio actions are passed in by the session. */
@Composable
internal fun StudioTopBar(expert: Boolean, setExpert: (Boolean) -> Unit, reset: () -> Unit, mascot: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically) {
        mascot()
        Text("SHUBAB",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium,maxLines=1)
        Row(Modifier.clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(3.dp)) {
            for (mode in listOf(false,true)) {
                val selected=mode==expert
                Box(Modifier.clip(RoundedCornerShape(9.dp)).background(if(selected) MaterialTheme.colorScheme.primary else Color.Transparent)
                    .selectable(selected=selected,role=Role.RadioButton,onClick={setExpert(mode)})
                    .heightIn(min=42.dp).padding(horizontal=12.dp),contentAlignment=Alignment.Center) {
                    Text(LocalStudioLanguage.current.primary(if(mode) "전문가" else "일반",if(mode) "Pro" else "Easy"),color=if(selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,style=MaterialTheme.typography.labelLarge)
                }
            }
        }
        var resetOpen by remember { mutableStateOf(false) }
        ResetIcon({resetOpen=true},"모든 효과 초기화")
        if(resetOpen) StudioDialog(onDismissRequest={resetOpen=false},title={Text("모든 효과 초기화")},
            text={Text("효과 설정과 타임라인 삽입 클립을 초기화합니다. 원본 음원 파일은 유지됩니다.")},
            confirmButton={TextButton({resetOpen=false;reset()}){Text("초기화")}},
            dismissButton={TextButton({resetOpen=false}){Text("취소")}})
    }
}

@Composable
internal fun StudioPageHeading(page: WorkTab, masterOn:Boolean, setMaster:(Boolean)->Unit, nestedTitle:String?=null, back: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top=8.dp,bottom=4.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        val lang = LocalStudioLanguage.current
        val nested = nestedTitle != null
        val backLabel = if (nested) lang.primary("보컬로 돌아가기","Back to Voice") else lang.primary("홈으로 돌아가기","Back to Home")
        StudioButton(onClick=back,modifier=Modifier.sizeIn(minWidth=80.dp,minHeight=52.dp).semantics { contentDescription=backLabel },
            shape=RoundedCornerShape(12.dp),contentPadding=PaddingValues(horizontal=9.dp,vertical=4.dp),
            colors=ButtonDefaults.buttonColors(containerColor=Color(0xFF165CAB),contentColor=Color.White)) {
            Text(if(nested) lang.primary("← 보컬","← Voice") else lang.primary("← 홈","← Home"),
                fontSize=18.sp,lineHeight=23.sp,fontWeight=FontWeight.Bold)
        }
        if (!nested) StudioGlyph(page,studioAccent(page))
        DualName(nestedTitle ?: page.label,if(nested) "Multi Vocoder" else screenNames[page],
            Modifier.weight(1f),MaterialTheme.typography.titleMedium,align=TextAlign.Start)
        Text(LocalStudioLanguage.current.primary(if(nested) "전체 FX" else "전체","Master"),style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        StudioSwitch(masterOn,setMaster)
    }
}

@Composable
internal fun StudioBottomBar(atHome:Boolean, importEnabled:Boolean, exportEnabled:Boolean,
                             home:()->Unit, importAudio:()->Unit, files:()->Unit, export:()->Unit) {
    HorizontalDivider(color=MaterialTheme.colorScheme.outline.copy(alpha=.25f))
    Row(Modifier.fillMaxWidth().padding(top=4.dp,bottom=4.dp),horizontalArrangement=Arrangement.SpaceEvenly) {
        StudioNavItem(if(atHome) "홈" else "홈으로","Home","처음 화면",atHome,true,home,isHome=true)
        StudioNavItem("곡 열기","Open song","음원 열기",false,importEnabled,importAudio)
        StudioNavItem("파일","Files","파일 메뉴",false,true,files)
        StudioNavItem("저장","Export","저장",false,exportEnabled,export)
    }
}

@Composable
private fun RowScope.StudioNavItem(title:String,english:String,glyph:String,active:Boolean,enabled:Boolean,action:()->Unit,isHome:Boolean=false) {
    val lang=LocalStudioLanguage.current
    val label=lang.primary("홈으로 돌아가기","Back to Home")
    val bg=if(isHome) Color(0xFF165CAB) else Color.Transparent
    val ink=when {
        isHome -> Color.White
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha=.5f)
        else -> MaterialTheme.colorScheme.onSurface
    }
    Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(bg)
        .semantics { if(isHome) { contentDescription=label; selected=active } }
        .clickable(enabled=enabled,role=Role.Button,onClick=action).heightIn(min=64.dp).padding(3.dp),
        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
        StudioActionGlyph(glyph)
        DualName(title,english,Modifier.fillMaxWidth(),
            MaterialTheme.typography.titleSmall.copy(fontSize=if(isHome) 18.sp else 16.sp,
                fontWeight=if(isHome) FontWeight.Bold else FontWeight.Medium),ink)

    }
}

@Composable
internal fun StudioCompactTransport(title:String,source:AudioData?,position:Int,length:Int,rate:Int,playing:Boolean,
    enabled:Boolean,repeat:Boolean,loopStart:Int?,loopEnd:Int?,original:Boolean,compact:Boolean,
    toggle:()->Unit,seek:(Int)->Unit,toggleRepeat:()->Unit,markStart:()->Unit,markEnd:()->Unit,
    clearLoop:()->Unit,compare:(()->Unit)?,stop:()->Unit,mascot:Boolean,working:Boolean,bpm:Int) {
    val c=MaterialTheme.colorScheme
    val lang=LocalStudioLanguage.current
    var showExtras by rememberSaveable { mutableStateOf(false) }
    Surface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(15.dp),color=c.surfaceContainerHigh) {
        val timeline: @Composable ColumnScope.() -> Unit = {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                if (compact) {
                    Column(Modifier.weight(1f)) {
                        Text(title,style=MaterialTheme.typography.labelLarge,maxLines=1,overflow=TextOverflow.Ellipsis)
                        Text("${timestamp(position.toDouble()/rate)} / ${timestamp(length.toDouble()/rate)}",
                            style=MaterialTheme.typography.labelSmall,color=c.onSurfaceVariant,maxLines=1)
                    }
                } else {
                    Text(title,Modifier.weight(1f),style=MaterialTheme.typography.labelLarge,maxLines=1,overflow=TextOverflow.Ellipsis)
                    Text("${timestamp(position.toDouble()/rate)} / ${timestamp(length.toDouble()/rate)}",
                        style=MaterialTheme.typography.labelSmall,color=c.onSurfaceVariant,maxLines=1)
                }
                TextButton({ showExtras=!showExtras },enabled=enabled,
                    modifier=Modifier.heightIn(min=48.dp).semantics {
                        contentDescription=lang.primary(
                            if(showExtras) "반복 옵션 닫기" else "반복과 구간 옵션 열기",
                            if(showExtras) "Hide loop controls" else "Show loop controls")
                    },
                    contentPadding=PaddingValues(horizontal=3.dp,vertical=0.dp)) {
                    Text(lang.primary(if(showExtras) "구간 ▴" else "구간 ▾",if(showExtras) "Loop ▴" else "Loop ▾"),
                        style=MaterialTheme.typography.labelSmall,maxLines=1,
                        color=if(enabled && (repeat || loopStart != null))c.primary else c.onSurfaceVariant)
                }
            }
            if (source != null) PreviewWaveform(source,position,17.dp,loopStart,loopEnd,length,seek=if(enabled) seek else null)
        }
        val controls: @Composable RowScope.() -> Unit = {
            TransportKey("-5s","5초 뒤로",enabled,false) { seek(position-rate*5) }
            TransportKey(if(playing) "Ⅱ" else "▶",if(playing) "일시정지" else "재생",enabled,true,toggle)
            TransportKey("+5s","5초 앞으로",enabled,false) { seek(position+rate*5) }
            TransportKey("■","정지",enabled,false,stop)
            if (compare != null) TransportKey(if(original) "원본" else "변환음",if(original) "원음 재생" else "효과 적용음 재생",enabled,!original,compare)
        }
        Column(Modifier.padding(horizontal=9.dp,vertical=4.dp)) {
            if (compact) Row(verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f),content=timeline)
                Row(Modifier.weight(1.45f),content=controls)
            } else {
                timeline()
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,content=controls)
            }
            if (showExtras) {
                HorizontalDivider(color=c.outline.copy(alpha=.45f))
                Row(Modifier.fillMaxWidth()) {
                    val keys = listOf(
                        Triple(lang.primary(if(repeat) "✓ 전체 반복" else "전체 반복",if(repeat) "✓ Repeat" else "Repeat"), enabled, toggleRepeat),
                        Triple(lang.primary("A 시작","Mark A"), enabled, markStart),
                        Triple(lang.primary("B 종료","Mark B"), enabled && loopStart != null, markEnd),
                        Triple(lang.primary("구간 해제","Clear loop"), enabled && loopStart != null, clearLoop),
                    )
                    keys.forEach { (label, available, action) ->
                        TextButton(action, Modifier.weight(1f), enabled=available, contentPadding=PaddingValues(1.dp)) {
                            Text(label,style=MaterialTheme.typography.labelSmall,textAlign=TextAlign.Center)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.TransportKey(glyph:String,label:String,enabled:Boolean,accent:Boolean,action:()->Unit) {
    val c=MaterialTheme.colorScheme
    Column(Modifier.weight(1f).heightIn(min=48.dp).clip(RoundedCornerShape(10.dp))
        .background(if(accent) c.primary.copy(alpha=.12f) else Color.Transparent)
        .clickable(enabled=enabled,role=Role.Button,onClick=action).semantics { contentDescription=label },
        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
        StudioActionGlyph(glyph)
        Text(LocalStudioLanguage.current.primary(if(glyph in listOf("-5s","+5s","원본","변환음")) glyph else label,when(glyph) { "원본" -> "Dry"; "변환음" -> "Wet"; "▶" -> "Play"; "Ⅱ" -> "Pause"; "■" -> "Stop"; else -> glyph }),style=MaterialTheme.typography.labelSmall,maxLines=1,
            color=if(accent && enabled) c.primary else c.onSurfaceVariant)
    }
}

@Composable
internal fun StudioFxCard(title:String,english:String,on:Boolean,selected:Boolean,index:Int,modifier:Modifier=Modifier,routeEnabled:Boolean=true,select:()->Unit) {
    ApprovedTile(title,english,modifier,selected=selected,state=if(on && routeEnabled) "적용 중" else if(on) "우회 중" else if(selected) "선택 · 꺼짐" else "꺼짐",
        stateColor=if(on && routeEnabled) Color(0xFF24CBA0) else MaterialTheme.colorScheme.onSurfaceVariant,onClick=select) {
        PresetGlyph(null,title,index)
    }
}
