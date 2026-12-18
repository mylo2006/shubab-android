package com.shubab.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

internal data class GuideLine(val ko: String, val en: String)
internal data class GuideTopic(
    val id: String,
    val title: GuideLine,
    val purpose: GuideLine,
    val steps: List<GuideLine>,
    val tip: GuideLine,
)

private fun topic(id: String, title: GuideLine, purpose: GuideLine, tip: GuideLine, vararg steps: GuideLine) =
    GuideTopic(id, title, purpose, steps.toList(), tip)
private fun l(ko: String, en: String) = GuideLine(ko, en)

internal val studioGuide = listOf(
    topic("start",l("처음 시작하기","Getting started"),
        l("완성곡을 열어 재생하고, 효과 하나를 바꿔 원곡과 비교해요.","Open a finished song, try one effect, and compare with the original."),
        l("곡을 새로 열기 전에 지금 작업을 남기려면 파일 → 현재 프로젝트 저장을 누르세요.","Before replacing a song, save your work via Files → Save current project."),
        l("맨 아래 곡 열기 → MP3 또는 WAV를 고르고 ▶를 누르세요.","Tap Open song, pick an MP3 or WAV, then press Play."),
        l("처음엔 일반 모드에서 음질 → 음질 개선을 켜고 저음 강화를 하나만 눌러보세요.","In Easy mode, turn on Sound Enhancement and try Bass Boost first."),
        l("위 재생바의 원본/변환음 버튼을 눌러 같은 부분을 번갈아 들어보세요.","Use the Original/Processed button to hear the same part both ways.")),
    topic("play",l("재생·원곡 비교","Playback & comparison"),
        l("바뀐 소리를 같은 구간에서 들어요.","Hear what changed without switching sections."),
        l("효과가 안 들리면 재생바에 변환음이 표시되는지, 전체와 해당 효과가 켜졌는지 확인하세요.","If you hear no change, check Processed, Master, and the individual effect switch."),
        l("파형을 눌러 위치를 옮기거나 −5s/+5s로 5초씩 이동하세요. 정지 버튼은 재생줄에, 반복은 구간 메뉴에 있어요.","Tap the waveform or use −5s/+5s. Stop is on the transport; open Loop to repeat."),
        l("원하는 부분 처음에서 A 시작, 끝에서 B 종료를 누르면 그 구간만 반복돼요. 구간 해제로 풀어요.","Mark A at the start and B at the end to loop a section. Tap Clear to stop looping.")),
    topic("voice",l("보컬·보코더","Voice & vocoders"),
        l("목소리의 움직임을 따라 신스처럼 바꿔요.","Use your voice to shape a synth-like sound."),
        l("전체 곡을 넣으면 반주 음도 따라갈 수 있어요. 목소리만 바꾸려면 보컬 파일을 따로 열거나 먼저 분리하세요.","A full mix can make the tracker follow instruments. Use an isolated vocal for voice-only processing."),
        l("보컬 → 멀티 보코더 → 원하는 번호의 소리 바꾸기에서 부드러운 멜로디 보코더를 누르세요. 로봇처럼 일정한 음을 원하면 클래식 보코더와 비교해보세요.","Open Voice → Multi Vocoder → Change and choose Soft Melody Vocoder. Compare with Classic Vocoder for a fixed, robotic pitch."),
        l("일반과 전문가 모두 카드의 편집으로 조절 대상을 바꿔요. 혼합은 카드에서 바로 조절하고, 보코더 전체 스위치는 믹서에서 찾아보세요. 각 번호의 스위치는 소리만 켜고 끄며, 번호를 바꿔도 모든 설정값과 켜둔 효과는 그대로예요.","Tap Edit on any card in either mode. Adjust its mix directly. Find the vocoder bus switch in Mixer. Each switch affects only its sound. Changing cards leaves all settings and enabled effects intact."),
        l("믹서에서 2·3번 비중은 낮게 시작하세요. 가사가 묻히면 보컬 변환 비율을 낮춰 원래 목소리를 조금 되돌리세요.","Start slots 2 and 3 low in Mixer. Reduce the processed mix to restore intelligibility.")),
    topic("eq",l("EQ · 저음, 중음, 고음","EQ · lows, mids and highs"),
        l("특정 높이의 소리를 조금 더 크게 또는 작게 만들어요.","Turn selected frequency ranges up or down."),
        l("EQ는 완성곡에서 악기 하나만 골라 조절하는 기능은 아니에요.","EQ cannot isolate one instrument in a finished mix."),
        l("EQ를 켜고 전체, 보컬, 반주 중 바꿀 대상을 먼저 고르세요.","Turn EQ on, then choose Master, Vocal, or Backing."),
        l("0 dB는 변화 없음이에요. 125 Hz를 +2 dB쯤 올려 저음을 비교하고, 먹먹해지면 조금 내려보세요.","0 dB means no change. Try +2 dB at 125 Hz; back it off if the mix gets muddy.")),
    topic("sound",l("음질 · 저음·타격감","Sound · bass & punch"),
        l("원래 곡의 저음이나 타격감을 보정해요.","Shape the bass or punch already in the song."),
        l("스네어 타격감은 원곡을 보정해요. 새 스네어를 넣으려면 비트·드럼으로 가세요.","Snare Punch shapes the mix. To add a new snare, use Beat & Drums."),
        l("음질 개선을 켜고 저음 강화와 스네어 타격감을 각각 누르세요. 켜짐 표시가 둘 다 남으면 함께 적용된 거예요.","Turn on Sound Enhancement, then tap Bass Boost and Snare Punch; both tiles should say ON."),
        l("100%는 기본 세기예요. 과하게 들리면 음질 효과 강도를 70%쯤으로 낮추고 비교하세요.","100% is the preset strength. Try about 70% if the sound is too strong.")),
    topic("finish",l("완성곡 · 소리 다듬기","Finished songs · polish the sound"),
        l("홈에서 곡을 분리하지 않고 거친 소리, 음량, 공간감을 다듬어요.","Polish roughness, levels and space from Home without splitting."),
        l("완성곡 불러오기에서 곡을 열고 0.5~2배속이나 목표 BPM을 지정하세요. 음정 유지를 끄면 음높이도 달라져요. 속도는 합성본에 저장돼요.","Open a finished song and choose 0.5–2× or a target BPM. Turn pitch lock off to change pitch too. Speed is included in Mix exports."),
        l("‘ㅅ·ㅆ’에서만 따가우면 치찰음 줄이기, 반주까지 찡하게 들리면 쇳소리 줄이기를 눌러 켜세요. 세기는 30% 안팎부터 비교하세요.","Use Sibilance for sharp s sounds or Harshness for metallic upper mids. Start around 30%."),
        l("먹먹함·튀는 음량은 하나씩 켜서 비교하세요. 베이스·비트 높이기는 원곡의 추정 스템이나 직접 연 스템을 키워요. 새 악기는 베이스·비트 추가 메뉴에서 켜요.","Compare de-mud and compression separately. Bass and Beat boost the estimated or imported original stem. To overlay a new instrument, use Add Bass or Add Beat."),
        l("소리를 옆으로 펼치려면 좌우 넓히기 105–110%, 뒤에 울림을 남기려면 리버브 10–20%부터 해보세요.","Try 105–110% Stereo Width for spread, or 10–20% Reverb for a tail.")),
    topic("bass",l("베이스 추가","Add bass"),
        l("원곡 위에 새 저음 연주를 얹어요.","Layer a new bass part over the song."),
        l("BPM은 새로 얹는 베이스·비트의 속도예요. 원곡 재생 속도는 바뀌지 않아요.","BPM changes the added bass and drums, not the original song's playback speed."),
        l("완성곡을 열고 808 등의 음색 아래에서 원곡 베이스 따라가기를 켜세요. 끄면 고른 패턴으로 돌아가요.","Open a song and enable Follow Original Bass below the tone choices. Switch off to restore your pattern."),
        l("베이스 단독 미리 듣기를 누른 뒤 원곡과 같이 들어보세요. 강도는 낮게 시작하고, 묻히면 베이스 증폭을 조금씩 올리세요.","Preview the bass alone, then listen with the song. Start with low strength and raise Bass Gain gradually.")),
    topic("beat",l("비트·드럼 추가","Add beats & drums"),
        l("새 킥, 스네어, 하이햇을 원곡 위에 얹어요.","Add a new kick, snare and hi-hat pattern."),
        l("스네어 강도는 새 드럼의 스네어에만 적용돼요. 원곡의 드럼을 교체하는 버튼은 아니에요.","Snare strength controls the added snare; it doesn't replace the original drums."),
        l("비트 패턴을 고른 뒤 원곡 비트 따라가기를 켜세요. 원곡에서 추정한 시점에 킥·스네어·하이햇을 연주해요.","Select a beat and enable Follow Original Beat to play at estimated kick, snare and hi-hat onsets."),
        l("원곡과 함께 들으면서 비트 음량과 스네어 강도를 조금씩 올리세요. 곡 분석 결과가 있으면 원곡 박자에 맞추기를 써보세요.","Raise Beat Volume and Snare Strength while listening. If analyzed, try matching the song's BPM.")),
    topic("mix",l("믹싱 · 보컬과 반주","Mixing · voice & backing"),
        l("목소리 파일과 반주 파일을 함께 듣고 크기를 맞춰요.","Blend separate vocal and backing files."),
        l("완성곡 하나만 열었다면 목소리와 반주를 따로 줄일 수 없어요. 필요하면 먼저 분리하세요.","A single finished mix has no separate vocal/backing faders. Split it first if needed."),
        l("파일에서 목소리 파일과 반주 파일을 각각 열거나, 분리 결과에서 믹서로 불러오기를 누르세요.","Open both stems in Files, or send the split result to the mixer."),
        l("보컬 볼륨과 반주 볼륨을 듣고 맞추세요. 한쪽만 확인하려면 솔로를 켰다가 다시 끄세요.","Balance the vocal and backing levels. Use Solo to check one part, then turn it off.")),
    topic("fx",l("음향 효과 · 리버브","Effects · reverb"),
        l("방이나 공연장처럼 소리 뒤에 울림을 붙여요.","Add a room-like tail after the sound."),
        l("말이 흐려지면 울림 정도를 줄이세요. 완성곡은 AI 분리 없이도 울림을 넣을 수 있어요.","Lower the amount if words get blurry. A full song can use reverb without splitting."),
        l("음향 효과에서 후단 효과를 켜고 리버브를 선택한 뒤 리버브 스위치도 켜세요.","Enable Post Effects, select Reverb, then turn the Reverb switch on."),
        l("울림 정도를 10–20%쯤에서 시작하고, 노래가 잠깐 멈추는 부분에서 뒤에 남는 소리를 들어보세요.","Start near 10–20% and listen for the tail where the singer pauses.")),
    topic("sfx",l("특수효과 · 효과음","Sound effects"),
        l("비나 발걸음처럼 원하는 순간에 소리 하나를 넣어요.","Place sound effects at specific moments."),
        l("곡 위에 실제로 들어가려면 삽입 음원이 켜져 있어야 해요.","Turn on Inserted Audio to hear clips in the mix."),
        l("내 효과음 불러오기 또는 목록에서 고르기를 하고 미리 들어보세요.","Import a sound or pick one from the list, then preview it."),
        l("파형에서 넣을 위치를 누른 뒤 현재 위치에 삽입을 누르세요.","Seek to the desired moment on the waveform, then insert the clip.")),
    topic("library",l("라이브러리 · 효과음 찾기","Sound library"),
        l("기본 효과음을 검색해서 들어봐요.","Search and preview built-in sounds."),
        l("듣기는 미리 듣기예요. 곡에 넣으려면 삽입을 눌러야 해요.","Preview doesn't add anything to the song. Tap Insert to add it."),
        l("자연이나 공간 같은 분류를 누르거나 검색창에 이름을 써보세요.","Choose a category such as Nature, or type a name."),
        l("소리를 고르고 듣기를 누르세요. 자주 쓰는 건 ☆ 즐겨찾기에 넣으세요.","Select a sound and tap Preview. Star the ones you use often.")),
    topic("timeline",l("타임라인 · 넣은 소리 다듬기","Timeline · edit inserts"),
        l("삽입한 효과음의 위치와 길이를 바꿔요.","Move and trim audio clips you added."),
        l("잘못 옮겼다면 실행 취소를 누르세요. 원곡 파일은 바뀌지 않아요.","Use Undo if you move something by mistake. The source file stays untouched."),
        l("삽입 음원을 켜고 목록에서 편집할 클립을 고르세요.","Enable Inserted Audio and choose a clip."),
        l("클립을 옮기거나 길이를 줄이고, 그 앞뒤를 재생해서 위치를 확인하세요.","Move or trim the clip, then play across the edit to check its timing.")),
    topic("analysis",l("곡 분석 · BPM과 키","Song analysis · tempo & key"),
        l("곡의 빠르기와 조성을 추정해요.","Estimate the song's tempo and key."),
        l("BPM·키는 추정값이에요. 실제 박자와 다르면 들어보고 조절하세요.","BPM and key are estimates. Adjust by ear if the beat feels off."),
        l("곡을 불러온 뒤 곡 분석에서 다시 분석을 누르세요.","Open a song and select Analyze Again."),
        l("추정 BPM을 확인하고 새 비트를 붙일 때 참고하세요.","Use the estimated BPM as a starting point for adding drums."),
        l("악보·코드 PDF 저장을 눌러 멜로디 간이 악보와 시간대별 코드 표를 한 파일로 남기세요.","Save the melody and time-stamped chords together as a PDF.")),
    topic("midi",l("MIDI · 음표 사용하기","MIDI · work with notes"),
        l("MIDI는 녹음 파일이 아니라 음높이와 길이를 담은 악보 같은 파일이에요.","MIDI is a note and timing file, not a recording."),
        l("음정 추출은 화음보다 한 번에 한 음이 나오는 소리에서 쓰기 쉬워요.","Melody extraction works best with one note at a time."),
        l("MIDI 파일을 열거나 악기 파일에서 멜로디 추출을 누르세요.","Open a MIDI file or extract a melody from an instrument recording."),
        l("상단 재생바에서 MIDI 전체를 듣고 파형을 눌러 이동하세요. 보코더 음정을 고정된 음표로 제어하려면 지원 모드에서 이 MIDI로 보코더 제어를 선택하세요.","Play the full MIDI at the top and tap the waveform to seek. Use Control Vocoder with MIDI on a compatible engine."),
        l("불러온 MIDI 악보 PDF 저장은 그 파일의 음표만 저장해요. 분석한 곡의 코드도 필요하면 악보·코드 PDF 저장을 누르세요.","Imported MIDI PDFs contain the file’s notes. Use Score & Chords PDF to save analyzed chords too.")),
    topic("split",l("AI 음원 분리","Split vocals and backing"),
        l("한 곡을 목소리와 반주 두 파일로 나눠요.","Separate a song into vocal and backing files."),
        l("원곡 전체에 리버브나 EQ만 넣을 때는 분리가 필요 없어요. 나눈 파일에 소리가 조금 남을 수 있어요.","Skip splitting for full-song reverb or EQ. Some bleed may remain in the separated files."),
        l("AI 음원 분리에서 분리할 파일과 저장 폴더를 고르고 분리 시작을 누르세요.","Pick a source and output folder, then start separation."),
        l("첫 실행 때는 분리 모델을 내려받을 수 있어요. 끝나면 믹서로 불러오기를 누르세요.","The model may download on the first run. When done, load the result into the mixer.")),
    topic("export",l("저장 · WAV와 MP3","Export · WAV & MP3"),
        l("지금 만든 소리를 다른 앱에서도 들을 수 있는 파일로 만들어요.","Create an audio file you can play in other apps."),
        l("프로젝트 저장은 나중에 편집할 때, 하단 저장은 완성된 소리를 파일로 뽑을 때 써요.","Project Save keeps an editable session. Export makes a finished audio file."),
        l("저장 → 합성본을 고르세요. 편집을 이어가려면 WAV 16비트, 공유는 MP3부터 써보세요.","Choose Export → Mix. Try 16-bit WAV for further editing or MP3 for sharing."),
        l("샘플레이트는 원본으로 두고 검사 후 저장을 누른 뒤 위치를 고르세요.","Leave sample rate on Original, then tap Check & Save and pick a location.")),
    topic("files",l("파일 · 편집 작업 다시 열기","Files · reopen a project"),
        l("지금 듣는 곡과 편집 설정을 나중에 이어서 작업해요.","Return to the current song and edit settings later."),
        l("프로젝트는 원본 파일을 참조해요. 원본을 옮기거나 지우면 복원이 안 될 수 있어요.","A project references the source files. Moving or deleting them can prevent restore."),
        l("파일 → 현재 프로젝트 저장을 누르세요.","Go to Files → Save current project."),
        l("나중에 파일 → 마지막 프로젝트 열기로 돌아오세요. 결과를 공유하려면 저장으로 오디오도 따로 뽑으세요.","To resume, open the last project in Files. Export separately to share the audio.")),
)

internal fun guideIdFor(tab: WorkTab): String = when (tab) {
    WorkTab.VOICE -> "voice"
    WorkTab.EQ -> "eq"
    WorkTab.SOUND -> "sound"
    WorkTab.BASS -> "bass"
    WorkTab.BEAT -> "beat"
    WorkTab.MIX -> "mix"
    WorkTab.FX, WorkTab.SPATIAL -> "fx"
    WorkTab.SFX -> "sfx"
    WorkTab.LIBRARY -> "library"
    WorkTab.TIMELINE -> "timeline"
    WorkTab.ANALYSIS -> "analysis"
    WorkTab.MIDI -> "midi"
}

@Composable
internal fun GuideEntry(index: Boolean = false, open: () -> Unit) {
    val lang = LocalStudioLanguage.current
    StudioOutlinedButton(open, modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)) {
        Text(if (index) lang.primary("초보자 사용법","Beginner guide")
             else lang.primary("이 화면 사용법","Help for this screen"))
    }
}

@Composable
internal fun StudioGuideDialog(initialTopic: String, close: () -> Unit) {
    var current by rememberSaveable(initialTopic) { mutableStateOf(initialTopic) }
    val detail = studioGuide.firstOrNull { it.id == current }
    val lang = LocalStudioLanguage.current
    fun copy(line: GuideLine) = lang.primary(line.ko,line.en)
    StudioDialog(
        onDismissRequest = close,
        title = { Text(detail?.title?.let(::copy) ?: lang.primary("초보자 사용법","Beginner guide")) },
        text = {
            key(current) {
                Column(Modifier.fillMaxWidth().heightIn(max=420.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    if (detail == null) {
                        Text(lang.primary("하고 싶은 작업을 고르세요.","Choose what you'd like to do."))
                        studioGuide.forEach { entry ->
                            StudioOutlinedButton({ current = entry.id }, Modifier.fillMaxWidth().heightIn(min=48.dp)) {
                                Text(copy(entry.title))
                            }
                        }
                    } else {
                        Text(copy(detail.purpose), style=MaterialTheme.typography.titleSmall)
                        detail.steps.forEachIndexed { index, step -> Text("${index + 1}. ${copy(step)}") }
                        HorizontalDivider()
                        Text(lang.primary("막히면 확인","Good to know"),style=MaterialTheme.typography.titleSmall)
                        Text(copy(detail.tip))
                    }
                }
            }
        },
        confirmButton = { TextButton(close) { Text(lang.primary("닫기","Close")) } },
        dismissButton = {
            if (detail != null) TextButton({ current = "index" }) { Text(lang.primary("전체 사용법","All topics")) }
        },
    )
}
