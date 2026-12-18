package com.shubab.app

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

private val help = mapOf(
    "보컬 변환 비율" to "낮추면 원래 목소리가 더 많이 들리고, 높이면 보코더 소리가 더 많이 들립니다.",
    "두 번째 보코더 비율" to "0%는 첫 번째만, 100%는 두 번째만 들립니다. 처음엔 두 번째를 20–30%만 섞어보세요.",
    "음질 효과 강도" to "켜둔 음질 효과의 공통 세기입니다. 100%가 기본이고, 강하면 70%쯤부터 들어보세요.",
    "드럼 증폭" to "추가한 드럼만 더 크게 만듭니다. 원곡에 있던 드럼 음량은 바뀌지 않습니다.",
    "베이스 증폭" to "새로 얹은 베이스만 더 크게 만듭니다. 원곡 속 베이스는 바뀌지 않습니다.",
    "스네어 강도" to "비트에 새로 추가한 스네어의 크기입니다. 음질의 스네어 타격감과는 다릅니다.",
    "공간감" to "100%가 원래 좌우 폭입니다. 약간만 넓히고, 보컬이 가운데에서 흐려지면 원래 값으로 되돌리세요.",
    "목소리 변환 정도" to "원래 목소리와 변환된 목소리를 섞는 비율입니다. 0%는 원래 목소리, 100%는 변환된 목소리입니다.",
    "변환된 소리 비율" to "원래 목소리와 처리한 목소리의 비율입니다. 반주 음량은 별도로 조절합니다.",
    "변환 강도" to "변환된 소리의 음색을 조절합니다. 보코더에서는 합성음에 목소리의 음역별 강약을 얼마나 반영할지 정합니다.",
    "강한 음색 모드" to "변환 강도가 원본 혼합을 바꾸지 않고 음색 자체를 바꿉니다. 기존 작업의 소리를 다시 사용하려면 이 모드를 끄세요.",
    "강도" to "기존 보코더의 소리를 원래 목소리에 얼마나 더할지 정합니다.",
    "합성 소리 높이" to "고정 음높이에서 합성음이 낼 기본 음입니다.",
    "펄스파 섞기" to "선택한 합성파에 더 날카른 펄스파 소리를 섞습니다.",
    "높은 배음" to "기본 음보다 높은 성분을 강조해 합성음의 윤곽을 돋보이게 합니다.",
    "밝기" to "음역별 보코더 출력의 고음 비중을 높이거나 낮춥니다.",
    "반응 시작 시간" to "목소리가 강해질 때 합성 소리가 얼마나 빨리 따라갈지 정합니다.",
    "잔류 시간" to "목소리가 작아진 다음 합성 소리가 남는 시간을 정합니다.",
    "소리 번짐" to "목소리의 주파수 성분을 짧은 시간에 걸쳐 퍼뜨려 발음 경계를 부드럽게 합니다.",
    "목소리 겹치기" to "살짝 늦게 들리는 두 소리를 섞어 목소리를 여러 겹처럼 만듭니다.",
    "공간 울림" to "목소리가 멎은 뒤 서서히 사라지는 부드러운 울림을 만듭니다.",
    "탁한 소리 줄이기" to "중간보다 낮은 음역을 줄여 먹먹한 느낌을 덜어냅니다.",
    "높은 소리 선명도" to "높은 음역을 강조합니다. 너무 높이면 치찰음도 커질 수 있습니다.",
    "큰 소리 눌러주기" to "기준보다 큰 구간을 눌러 조용한 구간과의 음량 차이를 줄입니다.",
    "좌우로 펼치기" to "스테레오의 왼쪽과 오른쪽 차이를 늘리거나 줄입니다. 100%가 기존 폭입니다.",
    "과한 음량 제한" to "출력이 디지털 최대 음량에 닿기 전에 순간적인 큰 소리를 줄입니다.",
    "출력 음량" to "모든 처리가 끝난 소리의 크기를 조절합니다. 0 dB는 원래 출력 크기입니다.",
    "낮은 소리 자르기" to "선택한 주파수보다 낮은 소리를 줄입니다. 저역 잡음을 정리할 때 사용합니다.",
    "높은 소리 자르기" to "선택한 주파수보다 높은 소리를 줄입니다. 거친 고음을 정리할 때 사용합니다.",
    "포먼트 억제" to "모음의 특징을 만드는 주파수 집중을 줄입니다.",
    "하모닉 재합성" to "목소리의 음높이를 추적해 배음 구조를 다시 만듭니다.",
    "하이브리드" to "기존 목소리와 배음 재합성 질감의 관계를 바꿉니다.",
    "부드러움" to "변환 소리의 날카로운 부분을 줄입니다.",
    "흐림" to "음색의 빠른 주파수 변화를 부드럽게 합니다.",
    "음색" to "기존 효과의 저음과 중음 균형을 조절합니다.",
    "그레인" to "목소리 주변의 짧은 조각을 겹쳐 질감을 더합니다.",
    "신스 질감" to "목소리의 파형을 부드럽게 눌러 신스처럼 들리는 배음을 강조합니다.",
    "스펙트럴 블러" to "주파수 성분을 여러 짧은 구간에 걸쳐 섞습니다.",
    "그래뉼러" to "목소리 조각의 읽기 위치를 조금 바꿔 서로 겹칩니다.",
    "포먼트 변형" to "모음의 주파수 특징을 움직여 목소리의 크기와 밝기가 다르게 느껴지도록 합니다.",
    "하모닉 질감" to "부드러운 파형 굴곡을 줘 음색의 배음을 변화시킵니다.",
    "디퓨전" to "짧게 퍼지는 반사를 더합니다.",
    "잔향" to "기존 음색 엔진의 지연된 소리를 섞습니다.",
    "클린 신스" to "원본의 순간적인 고음을 억제하고 부드러운 음색을 강조합니다.",
)

internal fun effectDescription(label: String): String? = help[label] ?: when (label) {
    "목소리 뭉개기", "번짐 정도" -> help["소리 번짐"]
    "겹침 정도" -> help["목소리 겹치기"]
    "부드러운 잔향", "울림 정도" -> "소리 뒤에 남는 울림의 양입니다. 10–20%쯤에서 시작해서 가사가 흐려지면 낮추세요."
    "선명하게" -> help["높은 소리 선명도"]
    "음량 차이 줄이기" -> help["큰 소리 눌러주기"]
    "효과 믹스" -> help["변환된 소리 비율"]
    "보컬 볼륨", "목소리 음량" -> "믹스에서 목소리만 크게 또는 작게 합니다."
    "반주 볼륨", "반주 음량" -> "믹스에서 반주만 크게 또는 작게 합니다."
    else -> null
}

internal fun aiEffectLabel(q:String):Pair<String,String>? {
    val aliases=listOf("목소리 뭉개기","번짐 정도","겹침 정도","부드러운 잔향","울림 정도","음량 차이 줄이기",
        "효과 믹스","보컬 볼륨","목소리 음량","반주 볼륨","반주 음량")
    val label=(help.keys+aliases).filter{aiCompact(it).length>=3 && aiCompact(it) in q}.maxByOrNull{aiCompact(it).length}?:return null
    return effectDescription(label)?.let{label to it}
}

@Composable
internal fun HelpButton(title: String, description: String) {
    var show by remember { mutableStateOf(false) }
    IconButton({ show = true },modifier=Modifier.size(38.dp).semantics { contentDescription = "$title 도움말" }) {
        Text("?",style=MaterialTheme.typography.titleSmall)
    }
    if (show) StudioDialog(onDismissRequest = { show = false }, title = { Text(title) },
        text = { Text(description) }, confirmButton = { TextButton({ show = false }) { Text("닫기") } })
}

internal fun engineDescription(engine: VoiceEngine): String = when (engine) {
    VoiceEngine.CLASSIC -> "목소리의 음역별 강약으로 16개 대역의 합성음을 조절합니다. 고정 음정은 전형적인 로봇 보컬에 적합합니다."
    VoiceEngine.EXTERNAL -> "선택한 합성파에 목소리의 강약을 입힙니다. 대역 수를 바꾸어 발음과 소리 굵기를 조절할 수 있습니다."
    VoiceEngine.VOCODER_11 -> "연구에서 사용한 8대역 가산파 보코더입니다. 세 가지 후단 효과는 따로 조절할 수 있습니다."
    VoiceEngine.SPECTRAL -> "음높이 움직임을 유지하며 모음의 주파수 분포를 바꾸고 발음의 날카로운 부분을 줄입니다."
    VoiceEngine.GRANULAR -> "짧은 목소리 조각을 서로 이어 겹치고 높은 소리를 둥글게 만듭니다."
    VoiceEngine.FILTER_BANK -> "목소리의 일부 구조를 뽑아 음역별 강약을 입힌 부드러운 전자 질감입니다."
    VoiceEngine.LEGACY -> "이전 버전의 세부 질감과 자동 음정 기반 보코더를 사용합니다."
}
