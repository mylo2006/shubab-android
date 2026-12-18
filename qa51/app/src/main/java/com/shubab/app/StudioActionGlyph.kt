package com.shubab.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

@Composable internal fun StudioActionGlyph(label:String, tint:Color?=null, small:Boolean=false) {
    val ink=tint ?: when {
        label=="처음 화면" -> Color.White
        label.contains("음소거") -> Color(0xFFF05252)
        label.contains("단독") -> Color(0xFFEBC33B)
        label.contains("반복") -> Color(0xFF20BBD4)
        label.contains("초기화") || label.contains("기본 설정") -> Color(0xFFED903B)
        label=="▶" || label.contains("미리 듣기") && !label.contains("정지") -> Color(0xFF24CBA0)
        label=="■" || label.contains("정지") -> Color(0xFFF05252)
        label.contains("삭제") || label.contains("제거") || label.contains("취소") -> Color(0xFFF05252)
        label.contains("저장") || label.contains("내보내기") -> Color(0xFF24CBA0)
        label.contains("분리") -> Color(0xFF9564EF)
        label.contains("열기") || label.contains("불러오기") || label.contains("폴더") -> Color(0xFF398EFF)
        label.contains("삽입") -> Color(0xFFED903B)
        else -> MaterialTheme.colorScheme.primary
    }
    Canvas(Modifier.size(if(small) 16.dp else if(label=="처음 화면") 26.dp else 20.dp)) {
        val sw=1.8.dp.toPx()
        fun l(x:Float,y:Float,a:Float,b:Float)=drawLine(ink,Offset(x*size.width,y*size.height),Offset(a*size.width,b*size.height),sw,StrokeCap.Round)
        fun r(x:Float,y:Float,z:Float)=drawCircle(ink,z*size.width,Offset(x*size.width,y*size.height),style=Stroke(sw))
        fun box(x:Float,y:Float,a:Float,b:Float){l(x,y,a,y);l(a,y,a,b);l(a,b,x,b);l(x,b,x,y)}
        when {
            label=="편집" || label=="편집 중" || label=="Edit" || label=="Editing" -> {
                l(.15f,.84f,.22f,.56f);l(.22f,.56f,.68f,.1f);l(.68f,.1f,.9f,.32f);l(.9f,.32f,.44f,.78f);l(.44f,.78f,.15f,.84f);l(.57f,.21f,.79f,.43f)
            }
            label=="시작점" || label=="끝점" -> {
                val x=if(label=="시작점") .18f else .82f
                l(x,.1f,x,.9f);l(.18f,.5f,.82f,.5f);l(.56f,.28f,.82f,.5f);l(.56f,.72f,.82f,.5f)
            }
            label=="구간 파형" || label=="전체 파형" -> {
                for(i in 0..4) { val x=.1f+i*.2f;val h=listOf(.1f,.28f,.41f,.21f,.12f)[i]
                    if(label=="구간 파형" && (i==0 || i==4)) l(x,.12f,x,.88f)
                    else l(x,.5f-h,x,.5f+h) }
            }
            label=="곡 정보" || label=="Source" -> {r(.5f,.5f,.4f);l(.5f,.46f,.5f,.7f);r(.5f,.3f,.016f)}
            label=="세부 설정" || label=="Details" -> {for(i in 0..2){val x=.3f+(i%2)*.4f;val y=.2f+i*.3f;l(.1f,y,x-.09f,y);r(x,y,.08f);l(x+.09f,y,.9f,y)}}
            label=="믹서" || label=="Mixer" -> {for(i in 0..3){val x=.15f+i*.23f;l(x,.85f,x,listOf(.48f,.12f,.35f,.58f)[i])}}
            label.contains("삭제") || label.contains("제거") -> {l(.18f,.25f,.82f,.25f);l(.36f,.15f,.64f,.15f);box(.27f,.25f,.73f,.88f);l(.42f,.4f,.42f,.72f);l(.58f,.4f,.58f,.72f)}
            label.contains("닫기") || label.contains("취소") -> {l(.2f,.2f,.8f,.8f);l(.8f,.2f,.2f,.8f)}
            label.contains("내보내기") || label.contains("합치기·저장") -> {box(.15f,.48f,.85f,.88f);l(.5f,.08f,.5f,.68f);l(.3f,.48f,.5f,.68f);l(.7f,.48f,.5f,.68f)}
            label.contains("저장") -> {box(.15f,.15f,.85f,.85f);box(.32f,.15f,.68f,.4f);box(.32f,.62f,.68f,.85f)}
            label.contains("MIDI 제어 해제") -> {box(.12f,.25f,.88f,.75f);for(i in 1..3){val x=.12f+i*.19f;l(x,.25f,x,.75f)};l(.12f,.88f,.88f,.12f)}
            label.contains("믹서로") -> {for(i in 0..2){val x=.22f+i*.28f;val y=.3f+(i%2)*.35f;l(x,.12f,x,y-.08f);l(x,y+.08f,x,.88f);r(x,y,.08f)}}
            label.contains("분리 저장 폴더") || label.contains("저장 폴더 지정") || label.contains("저장할 때 위치") -> {box(.1f,.32f,.9f,.82f);l(.1f,.32f,.1f,.18f);l(.1f,.18f,.42f,.18f);l(.42f,.18f,.55f,.32f);l(.5f,.42f,.5f,.7f);l(.38f,.58f,.5f,.7f);l(.62f,.58f,.5f,.7f)}
            label.contains("MIDI") -> {box(.1f,.22f,.9f,.78f);for(i in 1..3){val x=.1f+i*.2f;l(x,.22f,x,.78f)};for(i in 1..2){val x=.1f+i*.2f;box(x-.045f,.22f,x+.045f,.5f)}}
            label.contains("파일 메뉴") -> {for(i in 0..2){r(.2f,.25f+i*.25f,.035f);l(.35f,.25f+i*.25f,.85f,.25f+i*.25f)}}
            label.contains("교체") -> {l(.12f,.32f,.88f,.32f);l(.68f,.12f,.88f,.32f);l(.88f,.32f,.68f,.52f);l(.88f,.68f,.12f,.68f);l(.32f,.48f,.12f,.68f);l(.12f,.68f,.32f,.88f)}
            label.contains("선택") -> {box(.15f,.15f,.85f,.85f);l(.28f,.5f,.43f,.65f);l(.43f,.65f,.73f,.32f)}
            label.contains("분리") -> {l(.15f,.5f,.48f,.5f);l(.48f,.5f,.85f,.2f);l(.48f,.5f,.85f,.8f);r(.15f,.5f,.06f)}
            label=="■" || label.contains("정지") -> {box(.24f,.24f,.76f,.76f)}
            label.contains("처음 화면") -> {l(.1f,.45f,.5f,.1f);l(.5f,.1f,.9f,.45f);box(.22f,.45f,.78f,.88f);box(.43f,.62f,.57f,.88f)}
            label.contains("분석") || label.contains("추출") -> {l(.12f,.85f,.12f,.15f);l(.12f,.85f,.88f,.85f);l(.2f,.65f,.4f,.35f);l(.4f,.35f,.6f,.55f);l(.6f,.55f,.85f,.2f)}
            (label.contains("미리 듣기") && !label.contains("정지")) || label=="▶" -> {l(.3f,.15f,.8f,.5f);l(.8f,.5f,.3f,.85f);l(.3f,.85f,.3f,.15f)}
            label=="Ⅱ" -> {l(.35f,.2f,.35f,.8f);l(.65f,.2f,.65f,.8f)}
            label.contains("열기") || label.contains("불러오기") || label.contains("폴더") -> {box(.1f,.32f,.9f,.82f);l(.1f,.32f,.1f,.18f);l(.1f,.18f,.42f,.18f);l(.42f,.18f,.55f,.32f)}
            label.contains("삽입") -> {box(.12f,.12f,.88f,.88f);l(.3f,.5f,.7f,.5f);l(.5f,.3f,.5f,.7f)}
            label.contains("-5") -> {l(.72f,.2f,.28f,.5f);l(.28f,.5f,.72f,.8f);l(.15f,.2f,.15f,.8f)}
            label.contains("+5") -> {l(.28f,.2f,.72f,.5f);l(.72f,.5f,.28f,.8f);l(.85f,.2f,.85f,.8f)}
            label.contains("반복 해제") -> {r(.5f,.5f,.33f);l(.18f,.82f,.82f,.18f)}
            label.startsWith("A ") -> {l(.22f,.85f,.22f,.15f);l(.22f,.15f,.78f,.15f);l(.78f,.15f,.65f,.36f);l(.65f,.36f,.22f,.36f)}
            label.startsWith("B ") -> {l(.78f,.85f,.78f,.15f);l(.78f,.15f,.22f,.15f);l(.22f,.15f,.35f,.36f);l(.35f,.36f,.78f,.36f)}
            label.contains("↻") -> {l(.2f,.35f,.2f,.2f);l(.2f,.2f,.8f,.2f);l(.8f,.2f,.8f,.42f);l(.65f,.3f,.8f,.42f);l(.95f,.3f,.8f,.42f);l(.8f,.65f,.8f,.8f);l(.8f,.8f,.2f,.8f);l(.2f,.8f,.2f,.58f);l(.05f,.7f,.2f,.58f);l(.35f,.7f,.2f,.58f)}
            label.contains("초기화") || label.contains("기본 설정") || label.contains("반복") -> {r(.5f,.5f,.33f);l(.5f,.17f,.8f,.17f);l(.8f,.17f,.8f,.4f)}
            label.contains("변환음") -> {l(.1f,.5f,.25f,.5f);l(.25f,.5f,.38f,.2f);l(.38f,.2f,.55f,.8f);l(.55f,.8f,.72f,.35f);l(.72f,.35f,.9f,.5f)}
            label.contains("원본") -> {r(.5f,.5f,.35f);r(.5f,.5f,.08f)}
            label.contains("음소거") -> {box(.1f,.35f,.35f,.65f);l(.35f,.35f,.6f,.15f);l(.35f,.65f,.6f,.85f);l(.6f,.15f,.6f,.85f);l(.72f,.35f,.95f,.65f);l(.95f,.35f,.72f,.65f)}
            label.contains("단독") -> {r(.5f,.48f,.34f);l(.16f,.48f,.16f,.76f);l(.84f,.48f,.84f,.76f);box(.16f,.58f,.32f,.78f);box(.68f,.58f,.84f,.78f)}
            else -> {l(.15f,.5f,.85f,.5f);l(.62f,.27f,.85f,.5f);l(.62f,.73f,.85f,.5f)}
        }
    }
}
