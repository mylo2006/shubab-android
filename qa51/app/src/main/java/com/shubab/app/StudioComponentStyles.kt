package com.shubab.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.*

// Light along the top edge. Preserve the Material ripple and the disabled state.
internal fun Modifier.studioFinish(enabled:Boolean=true): Modifier = if (!enabled) this else drawWithContent {
    drawContent()
    val radius = 12.dp.toPx()
    drawRoundRect(Brush.verticalGradient(listOf(Color.White.copy(alpha=.062f), Color.Transparent,
        Color.Black.copy(alpha=.09f))),cornerRadius=CornerRadius(radius,radius))
}

internal val StudioControlShape = RoundedCornerShape(12.dp)
private val studioActionInsets = PaddingValues(horizontal=8.dp, vertical=4.dp)
internal val LocalControlAccent = compositionLocalOf<Color?> { null }

@Composable
internal fun controlAccent():Color = LocalControlAccent.current ?: MaterialTheme.colorScheme.primary

@Composable
internal fun StudioButton(onClick:()->Unit, modifier:Modifier=Modifier, enabled:Boolean=true,
                          shape:androidx.compose.ui.graphics.Shape=StudioControlShape,
                          colors:ButtonColors=ButtonDefaults.buttonColors(
                              containerColor=Color(0xFF213C50),contentColor=Color(0xFFF2F7FC)),
                          contentPadding:PaddingValues=studioActionInsets, content:@Composable RowScope.()->Unit) =
    Button(onClick,modifier.heightIn(min=48.dp).studioFinish(enabled),enabled,shape,colors,
        border=BorderStroke(1.dp,controlAccent().copy(alpha=if(enabled) .28f else .08f)),contentPadding=contentPadding,content=content)

@Composable
internal fun StudioOutlinedButton(onClick:()->Unit, modifier:Modifier=Modifier, enabled:Boolean=true,
                                  contentPadding:PaddingValues=studioActionInsets, content:@Composable RowScope.()->Unit) =
    OutlinedButton(onClick,modifier.heightIn(min=48.dp).studioFinish(enabled),enabled,StudioControlShape,
        border=BorderStroke(1.dp,controlAccent().copy(alpha=if(enabled) .38f else .08f)),
        colors=ButtonDefaults.outlinedButtonColors(contentColor=controlAccent()),
        contentPadding=contentPadding,content=content)

@Composable
internal fun StudioFilledTonalButton(onClick:()->Unit, modifier:Modifier=Modifier, enabled:Boolean=true,
                                    shape:androidx.compose.ui.graphics.Shape=StudioControlShape,
                                    colors:ButtonColors=ButtonDefaults.filledTonalButtonColors(
                                        containerColor=Color(0xFF203546),contentColor=Color(0xFFE6F1FA)),
                                    contentPadding:PaddingValues=studioActionInsets, content:@Composable RowScope.()->Unit) =
    FilledTonalButton(onClick,modifier.heightIn(min=48.dp).studioFinish(enabled),enabled,shape,colors,
        border=BorderStroke(1.dp,controlAccent().copy(alpha=if(enabled) .28f else .08f)),
        contentPadding=contentPadding,content=content)

@Composable
internal fun StudioFilterChip(selected:Boolean,onClick:()->Unit,label:@Composable ()->Unit,
                              modifier:Modifier=Modifier,enabled:Boolean=true,
                              colors:SelectableChipColors=FilterChipDefaults.filterChipColors(
                                  containerColor=MaterialTheme.colorScheme.surfaceContainerHigh,
                                  selectedContainerColor=controlAccent().copy(alpha=.23f),
                                  selectedLabelColor=controlAccent()),
                              leadingIcon:(@Composable ()->Unit)?=null,
                              trailingIcon:(@Composable ()->Unit)?=null) =
    FilterChip(selected,onClick,{ ProvideTextStyle(MaterialTheme.typography.labelLarge, label) },
        modifier.heightIn(min=48.dp),enabled,leadingIcon,trailingIcon,StudioControlShape,colors,
        border=BorderStroke(if(selected) 2.dp else 1.dp,if(enabled && selected) controlAccent()
            else MaterialTheme.colorScheme.outline.copy(alpha=if(enabled) .60f else .2f)))

@Composable
internal fun FitStudioText(text:String, modifier:Modifier=Modifier, style:TextStyle=MaterialTheme.typography.labelLarge,
                           lines:Int=1,color:Color=LocalContentColor.current,align:TextAlign=TextAlign.Start, preferOneLine:Boolean=false) {
    val measurer=rememberTextMeasurer()
    BoxWithConstraints(modifier) {
        val width=constraints.maxWidth.coerceAtLeast(1)
        val height=constraints.maxHeight.coerceAtLeast(1)
        val fitted=remember(text,style,width,height,lines,preferOneLine,measurer) {
            val preferred=style.fontSize.value.takeIf { it.isFinite() } ?: 13f
            fun at(size:Float)=style.copy(fontSize=size.sp,lineHeight=(size+2f).sp)
            val bounds=Constraints(maxWidth=width,maxHeight=height)
            fun fits(size:Float,n:Int)=!measurer.measure(text,at(size),maxLines=n,constraints=bounds).hasVisualOverflow
            fun shrink(n:Int,minimum:Float):Float {
                var size=preferred
                while(size>minimum && !fits(size,n)) size=(size-.5f).coerceAtLeast(minimum)
                return size
            }
            val one=if(preferOneLine && lines>1) shrink(1,10f) else null
            if(one!=null && fits(one,1)) at(one) to 1 else at(shrink(lines,8f)) to lines
        }
        Text(text,Modifier.fillMaxWidth(),color=color,style=fitted.first,maxLines=fitted.second,
            overflow=TextOverflow.Ellipsis,textAlign=align)
    }
}

@Composable
internal fun DualName(ko:String,en:String?,modifier:Modifier=Modifier,
                     style:TextStyle=MaterialTheme.typography.labelLarge,
                     ink:Color=LocalContentColor.current,align:TextAlign=TextAlign.Center,
                     lines:Int=1,englishLines:Int=1) {
    val lang=LocalStudioLanguage.current
    Column(modifier) {
        FitStudioText(lang.primary(ko,en),style=style,color=ink,align=align,lines=lines,preferOneLine=true)
        lang.secondary(en)?.takeUnless { it==ko }?.let {
            FitStudioText(it,style=MaterialTheme.typography.labelSmall.copy(fontSize=10.sp),
                color=ink.copy(alpha=ink.alpha*.80f),align=align,lines=englishLines,preferOneLine=true)
        }
    }
}

@Composable
internal fun StudioControlValue(value:String) {
    Text(value,Modifier.widthIn(min=48.dp),style=MaterialTheme.typography.titleMedium,
        color=controlAccent(),textAlign=TextAlign.End,maxLines=1)
}

@Composable
internal fun StudioScopePicker(sectionOnly:Boolean, wholeLabel:String, sectionLabel:String, onSelect:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        for(section in listOf(false,true)) {
            val selected=section==sectionOnly
            val title=if(section) sectionLabel else wholeLabel
            StudioFilterChip(selected,{ onSelect(section) },modifier=Modifier.weight(1f).height(48.dp),
                leadingIcon={ StudioActionGlyph(if(section) "구간 파형" else "전체 파형",controlAccent(),true) },label={
                DualName(if(selected) "✓ $title" else title,if(section) "Selected section" else "Whole song")
            })
        }
    }
}

@Composable
internal fun StudioTimePoint(label:String,time:String,modifier:Modifier=Modifier,enabled:Boolean=true,onClick:()->Unit) {
    StudioOutlinedButton(onClick,modifier.height(56.dp),enabled) {
        StudioActionGlyph(if(label.contains("시작") || label.contains("start",true)) "시작점" else "끝점",controlAccent(),true)
        Column(Modifier.weight(1f)) {
            DualName(label,if(label.contains("시작") || label.contains("start",true)) "Set start" else "Set end")
            FitStudioText(time,style=MaterialTheme.typography.labelSmall,align=TextAlign.Center)
        }
    }
}
