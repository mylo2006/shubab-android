# SHUBAB Work 1.8.1 멀티 보코더

Work 1.8.0에서 이어서 만든 안드로이드 별도 설치 검수판입니다. 기존 앱의 내부 설정과 최근 파일 목록은 자동으로 복사되지 않습니다.

- 곡 열기 → 반주만 불러오기(Backing Only)를 선택하면 파일을 읽은 다음 이전 보컬과 완성곡을 작업 화면에서 비우고 새 반주만 재생합니다. 이전 곡의 효과도 초기화됩니다. 원본 파일은 바뀌지 않습니다. 현재 보컬에 반주를 더하려면 믹싱에서 반주를 열어 주세요.
- 새 설치의 기본 언어는 한국어 · English입니다. 파일 → 언어에서 한국어 또는 영어 단독으로 바꿀 수 있습니다. 공통 카드와 멀티 보코더의 긴 이름은 한글과 영문을 따로 측정한 뒤 글꼴 크기를 줄입니다. 아주 긴 이름은 두 줄까지 표시합니다.
- 일반 및 전문가 공통 경로는 보컬 → 멀티 보코더입니다. 카드의 소리 바꾸기를 누르면 그 번호의 음색만 교체됩니다. 이미 선택한 음색을 다시 눌러도 조절값을 초기화하지 않습니다.
- 1번과 2번을 함께 켜 두고 각 카드의 편집을 누르면 듣고 있는 조합을 유지하면서 아래의 조절 대상만 바뀝니다. 꺼진 채널도 설정을 준비할 수 있습니다.
- 혼합값은 켜진 보코더 사이의 상대적인 비중입니다. 합계가 100일 필요는 없습니다. 원음과의 비율 및 보코더 전체 전원은 믹서에서 조절합니다. 원래 목소리는 보코더 전체를 우회합니다.
- 1번 전용 고급 설정은 전문가에서 1번을 편집할 때 표시합니다. 세부 설정, 믹서, 조합 저장, 곡 정보는 양쪽 모드에 공통입니다. 화면 높이가 부족하거나 글자 배율이 큰 경우 채널 카드도 함께 스크롤됩니다.

## 빌드와 재검사

JDK 17, Gradle 8.9, Android SDK 및 Build Tools 35.0.0. 이전 프로젝트의 shubabDotHandoff 옵션으로 Work 검수판을 생성합니다. 검수판 패키지는 com.shubab.app.v1.work181입니다. 개인 서명키는 소스에 포함하지 않습니다.

```sh
gradle -PshubabDotHandoff=true :app:assembleDebug :app:assembleDebugAndroidTest
gradle -PshubabDotHandoff=true :app:testDebugUnitTest --tests '*BackingOnlyTest' --tests '*VoiceSlotsTest' --tests '*VoiceLayerTest' --tests '*VocoderSwitchTest' --tests '*ClassicVocoderTest' --tests '*SoftMelodyVocoderTest'
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w -e format vocoder180 com.shubab.app.v1.work181.test/com.shubab.app.StudioDeviceSmoke
adb shell am instrument -w -e format multivoice com.shubab.app.v1.work181.test/com.shubab.app.StudioDeviceSmoke
```

오프라인 검수 환경에서는 테스트 구성에 한해 AndroidX Collection 1.4.4를 사용했습니다. 해당 캐시 환경에서 위 gradle 명령에 -I tools/work-test-cache.gradle 옵션을 추가합니다.

## 이전 이력

# SHUBAB DOT 1.7.3 이어서 검수하기

- 1.7.2 검수 소스에서 이어서 수정했습니다. 기존 화면 이동, LP, 3개 보코더와 각 슬롯의 설정을 유지합니다.
- **원곡 자동 맞춤**: 완성곡이나 반주를 열면 추정 BPM·조성과 현재 설정을 표시합니다. 베이스·비트 추종과 음색, 충분한 근거가 있는 리버브 및 홈 강화값에만 반영합니다. 효과 스위치를 자동으로 켜지 않습니다. 직접 바꾼 값은 수동으로 유지하고 자동 맞춤으로 돌아갈 수 있습니다. 믹싱·EQ·보코더 등에 임의로 효과를 적용하지 않습니다.
- **분리 보컬 → 음향 효과 → 보컬 찹**: 4분·8분·16분 단위, 잘라내는 강도, 열린 구간 비율로 박자에 맞춰 목소리를 끊습니다. 앞뒤를 완만하게 잘라 클릭을 줄입니다. 순서 재배열이 아니라 박자 게이트입니다.
- **분리 보컬 → 음향 효과 → 보컬 크러시**: 비트 수와 샘플 홀드를 조절해 디지털 질감을 냅니다. 보컬 찹과 다른 스위치입니다. 두 효과는 전체·후단 효과가 켜져 있어야 들립니다. 일반 FX 적용 대상과 무관하게 분리한 보컬에만 적용됩니다.
- **분리 보컬 → 보컬 → 멀티 보코더 → 멜로디 베일 신스**: 보컬 멜로디를 따라가는 신스에 모음의 강약을 입혀 자음·고음을 덜 전달합니다. 가사의 완전한 제거를 보장하지 않습니다. 세 슬롯에서 선택할 수 있고, 반주까지 함께 담긴 완성곡에는 적용되지 않습니다.
- 동일 DOT 설치 ID, 버전 코드 28. Android 테스트 모드 vocalfx173 및 veilmulti. 실기기 설치, 청감과 스템 품질은 별도 확인입니다.

---

# SHUBAB DOT 1.7.2 이어서 검수하기

- 1.7.1 인수인계 소스에서 이어서 수정했습니다. 홈 카드 디자인, LP, 멀티 보코더 및 기존 음질 EQ를 유지합니다.
- **홈 → 베이스 높이기 / 비트 높이기**: 원곡의 베이스·드럼을 각각 켜고 세기를 조절합니다. 완성곡 분석은 시간·주파수 기반 추정이며 음원 분리 모델이나 악기별 원본과 같지 않습니다. 같은 시작점과 길이의 실제 스템이 있다면 **스템 열기**로 지정합니다. 파일의 시작점은 자동 교정하지 않습니다.
- **베이스 추가 / 비트 추가**: 원곡 스템 강화와 별개입니다. 녹음 음원의 실제 강약별 타격과 장르별 음색을 사용합니다. 원곡 추종 때는 타격점과 베이스 음정·지속시간에 맞추고, 관측된 음색과 잔향을 보수적으로 반영합니다. 정확한 룸 임펄스나 개별 악기의 위치를 복원하지는 않습니다.
- 빌드: JDK 17 이상, Gradle 8.9, SDK 35, Build Tools 35.0.0. `gradle -PshubabDotHandoff=true :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest`. 설치 검수판은 `com.shubab.app.v1.mix170dot`, 코드 27입니다.
- Android 스모크: 앱과 테스트 APK 설치 후 `adb shell am instrument -w -e format originalboost com.shubab.app.v1.mix170dot.test/com.shubab.app.StudioDeviceSmoke`. 기존 `follow170`과 `multivoice` 검사도 사용할 수 있습니다.
- 선택 QA: 허가된 스테레오 테스트 곡을 개인 폴더의 `in.wav`로 두고 `SHUBAB_PRIVATE_AB_DIR`를 설정해 `RealMusicRegressionExport` 테스트를 실행합니다. 테스트 곡은 이 소스에 포함하지 않습니다.
- Bundled sample notices: `app/src/main/assets/licenses/Recordings.txt`, `GPL-3`, `CC0-1.0`. 드럼 녹음 WAV는 포함된 편집 가능 원본이며 기존 Hydrogen 녹음에 Soft 레이어 세 개를 추가했습니다.

---

# SHUBAB DOT 1.7.1 이어서 검수하기

이 소스는 Work의 1.7.0 인수인계 원본을 복원한 뒤 수정한 사본입니다. Compose 화면, 에셋, LP 및 보코더 메뉴는 그대로 유지했습니다.

- 변경: 원곡 따라가기의 베이스 옥타브 중복과 베이스 첫소리 킥 오탐을 줄였습니다. MIDI에서 시작보다 앞당긴 음은 잘린 만큼만 줄이며, 시작 전에 끝난 음은 저장하지 않습니다.
- Android 검수 빌드: JDK 17 이상, Gradle 8.9, SDK 35, Build Tools 35.0.0에서 `gradle -PshubabDotHandoff=true :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest`.
- DOT 검수 앱 ID: `com.shubab.app.v1.mix170dot`, 버전 `1.7.1-dot-review`, 코드 26. Work 앱 `.mix170`와 별도라 기존 앱을 지울 필요가 없습니다. 기존 Work 서명 키는 포함하지 않았고 Work 앱의 내부 설정은 자동으로 넘어오지 않습니다.
- Android 재생 및 WAV 다시 열기 검사: 검수 앱+테스트 APK 설치 후 `adb shell am instrument -w -e format follow170 com.shubab.app.v1.mix170dot.test/com.shubab.app.StudioDeviceSmoke`. 보코더 실시간 검사는 `-e format multivoice`.
- 새로운 검수 결과는 전달된 1.7.1 변경·검증 보고서를 확인하세요. 아래는 수정 전 원본의 보관 기록입니다.

---

# SHUBAB 1.7.0 통합 검수판

베이스·비트 → 원곡 따라가기 → 타이밍 조절 및 부스터. 전문가 화면에서 기준 음원·MIDI를 불러올 수 있습니다. 원곡과 같은 지점에서 시작하는 파일을 사용하세요. 드럼은 MIDI 10번 채널, 베이스는 단일 악기 트랙입니다.
완성곡·반주 불러오기 → 베이스 음색 또는 비트 패턴 선택 → 원곡 따라가기. 새 연주를 원본에 합성하며 기존 악기 억제는 별도 설정입니다. 분석 결과는 곡을 열 때 다시 계산합니다.
홈 → 완성곡 불러오기 → 리버브 또는 완성곡 속도 → 합성본 저장
보컬 → 멀티 보코더 → 1~3번 선택 및 각 슬롯 설정

JDK 17, Gradle 8.9, Android SDK 35, Build Tools 35.0.0
`gradle -PshubabReview=true :app:assembleRelease :app:testDebugUnitTest`

앱 ID com.shubab.app.v1.mix170
검수판 서명 키는 포함하지 않았습니다. 같은 앱을 업데이트하려면 같은 키가 필요합니다.
APK SHA-256 be849e99496370fffbf9616eaf1f412709c1d4208ab91685e2f583e7b08a1559

JVM 단위 테스트 결과 {'tests': 94, 'failures': 0, 'errors': 0, 'skipped': 0}
실기기 음질과 지연 시간은 별도 확인이 필요합니다.

ClassicVocoderTest disablingOriginalMonitorDoesNotLeakIntoClassicOutput
ClassicVocoderTest fixedAndTrackedCarrierFollowDifferentPitchSources
ClassicVocoderTest fixedWetSignalDependsOnEnvelopeNotModulatorPolarity
ClassicVocoderTest strengthAndWetActOnDifferentPaths
ClassicVocoderTest switchingToFullWetImmediatelyRemovesDryPolarity
FollowTest isolatedKitsAreNotDoubleTriggered
FollowTest kickLockAndPatternRestore
FollowTest liveAndSavedPcmWithTempoChanges
FollowTest recordedDrumsOffGrid
FollowTest silenceNeverFallsBackToAPattern
FollowTest twoPitchesWithSilenceAndSourceOffset
MasterCleanupTest bothCleanupControlsCanReduceTheirBandsInOneRender
MasterCleanupTest deEsserAndHarshnessReductionReactToTheirOwnHotBand
MasterCleanupTest quietTonesAndLowEndAreNotMateriallyReducedAndAmountScales
MasterCleanupTest savedCleanupSettingsAndExistingEffectGatesStayIndependent
MelodicRobotTest robotMelodySurvivesMaxStrengthAndOctaveTransitions
Mix170Test boostAndGainAreNotTheSameControl
Mix170Test heldBassSurvivesShortNotes
Mix170Test independentTimingSampleAccurate
Mix170Test isolatedDelayAndRoomAndSeek
Mix170Test midiChannelsAndTiming
Mix170Test presetAndStereoRenderMatch
PostEffectsTest chorusMaxCreatesTwoDelayedVoicesWithConversionBypassed
PostEffectsTest intactSongReverbUsesSamePcmForPreviewAndExportWithoutStems
PostEffectsTest masterGainRemainsIndependentAndClassicPresetResetsComparisonStages
PostEffectsTest reverbMaxProducesDecayingDiffuseTailWithConversionBypassed
PostEffectsTest smearPersistsBeyondTheAnalysisWindowWithConversionBypassed
QualityEnhancementsTest independentBassAndBeatStrengthsPreserveOverallAndOneAnother
QualityEnhancementsTest independentStrengthsPersistAndLegacyStrengthsDefaultWithoutChangingTheCurve
QualityEnhancementsTest individuallyBoostedSinglePresetGetsPeakProtection
QualityEnhancementsTest persistenceKeepsStackAndReadsOlderSinglePreset
QualityEnhancementsTest sameRenderContainsBothBandsAndBypassLeavesSourceUntouched
QualityEnhancementsTest togglesComposeAndRemoveOnlyTheirOwnContribution
RecordedKitTest allRecordingsDecodeAndMatchDuration
RecordedKitTest everyPatternProducesFiniteAudio
RecordedKitTest samplePlaybackIsDeterministicAcrossBlockSizes
RhythmGainTest disablingRhythmDoesNotSwitchSoundsDuringRelease
RhythmGainTest disablingRhythmReleasesAcrossPlaybackBlocks
RhythmGainTest hotStereoSignalIsProtectedAndBypassIsExact
RhythmGainTest mutingRhythmLetsHotDrySignalRecoverExactly
RhythmGainTest oldProjectsRetainTheirBalanceAndNewGainsRoundTrip
ScoreExportTest chordOnlyChartsWorkAndUnknownCodeIsNeverInvented
ScoreExportTest groupsEveryNoteWithoutProducingBlankPagesForSilence
ScoreExportTest pitchPositionTimesAndSafeDocumentNames
SoftMelodyVocoderTest carrierFollowsTwoInputNotesInsteadOfTheClassicFixedPitch
SoftMelodyVocoderTest fullWetOutputDoesNotContainTheRawModulatorWaveform
SoftMelodyVocoderTest pickingAVoicePresetArmsVoiceButRespectsGlobalBypass
SoftMelodyVocoderTest upperHarmonicShareIsLowerThanClassicAtTheSamePitch
SongTempoTest extendedSpeedsAndPitchSwitch
SongTempoTest fasterAndSlowerSongsChangeDurationButKeepTheMusicalPitch
SongTempoTest normalSpeedAndOriginalStemExportKeepOriginalSamples
SongTempoTest reverbTailInWholeSongWav
SongTempoTest savedSessionRetainsSongSpeedAndOlderSessionDefaultsToNormal
SongTempoTest wavHeaderAndDecodedAudioMatchStretchedStereoRenderAtExportRate
Studio14Test backingOnlyUsesBackingFormatAndIgnoresVocalSettings
Studio14Test enhancedTimbreDecouplesStrengthFromDryWet
Studio14Test midiControlsCarrierAndSurvivesExportRendering
Studio14Test midiRoundTripKeepsPolyphonyAndControlRejectsOverlap
Studio15Test queuedLoopBoundariesFollowAudibleFrames
Studio15Test rhythmAndEffectOrderPersistAndExportMatches
Studio15Test tenScenesProduceDistinctPcm
Studio15Test wetRobotDoesNotCarrySourcePolarity
Studio16Test bassReductionTouchesOnlyBacking
Studio16Test floatWavUsesIeeeSamples
Studio16Test insertedClipHasPositionPanFadeAndSharedRender
Studio16Test masterBypassKeepsMixerAndRestoresIndividualEffects
StudioDspTest containerAndMp3WritersExportAllRequestedVariants
StudioDspTest conversionEnginesProduceDifferentFiniteSignals
StudioDspTest peakCheckRejectsClippingAndLimiterKeepsHeadroom
StudioDspTest postEffectsAndMasterRemainIndependent
StudioDspTest presetsRetainNewSettingsAndLoadOldShape
StudioGuideTest allWorkScreensHaveUniqueReachableBeginnerTopics
StudioGuideTest openingNamedVoicePresetRestoresBothVoicesWithoutReplacingOtherBuses
StudioTest actualOnnxModelProducesTwoAlignedStems
StudioTest bandAndCarrierVariantsRenderAudio
StudioTest filtersChangeEachTrackAndMixKeepsStereoTail
StudioTest longPcmStorageFitsBelowItsDecodedSizeOnHeap
StudioTest musicAnalysisAndMidiEncodeDetectedNotes
StudioTest presetRoundTripPreservesAllControls
StudioTest vocalTextureRetainsPitchAndDuration
VoiceLayerTest disabledVoiceAndOriginalComparisonDoNotPlayEitherLayer
VoiceLayerTest independentWetLayersAreMixedBeforeSingleDryBackingAndMasterBus
VoiceLayerTest offAndDuplicateLeaveTheOldSignalAloneAndFullSecondaryMatchesItsOwnSignal
VoiceLayerTest projectPresetRoundTripRetainsTheSecondVocoderAndItsBlend
VoiceLayerTest removingOrReplacingALayerReleasesItBeforeStartingTheNext
VoiceSlotsTest disablingALeavesBothOthersAndEditingBChangesOnlyItsContribution
VoiceSlotsTest everyVoiceMenuChoiceProducesProcessedPcmInAnExtraSlot
VoiceSlotsTest exportedPcmMatchesPreviewAtTheSameBlockSchedule
VoiceSlotsTest offStateAndIndependentSettingsSurviveSaveAndLegacyPairMigration
VoiceSlotsTest removingOneSlotReleasesRatherThanDroppingItsAudioOnTheNextFrame
VoiceSlotsTest threeIndependentOutputsMixOnceWithBoundedSharedHeadroom
WorkRouteTest dryStereoIsExactAndSingleMixReductionHasAnExplicitTarget
WorkRouteTest presetRoundTripKeepsFxTargetMixAndIndependentQualityCurve
WorkRouteTest splitPreservesPitchAndSpeedAcrossBothSides
