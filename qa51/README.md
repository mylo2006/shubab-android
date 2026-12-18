# 슈밥 / Shubab 1.1

1.0의 Android 앱 ID는 `com.shubab.app.v1`입니다. 0.9(`com.shubab.app`)와 동시에 설치할 수 있습니다.

1.1은 1.0과 앱 ID를 공유합니다. 같은 서명으로 빌드한 APK는 1.0을 업데이트하며 프리셋을 유지합니다.

1.1은 PCM을 임시 파일에 매핑하고, 기기의 메모리 상태에 따라 짧은 구간을 선택해 추론하며, 입력·출력 텐서를 재사용합니다. 분리 중에는 기기 여유 저장공간이 필요합니다.

## 사용 방법 / Usage

1. **소스 / Sources**에서 보컬 및 반주 WAV를 각각 열거나, 믹스 WAV를 연 뒤 **AI 보컬·반주 분리 / Separate stems**를 누릅니다. 첫 분리에는 인터넷 연결이 필요합니다. 앱은 약 64 MiB의 Kim Vocal 2 모델을 내려받아 SHA-256을 확인하며, 추론은 기기에서 실행합니다. 분리된 반주는 원본 믹스에서 추정 보컬을 빼서 얻습니다.
2. **질감 / Texture**에서 포먼트 억제, 하모닉 재합성, 하이브리드, 부드러움을 조절합니다. 가사 자음과 모음의 단서를 약화하면서 소스의 스펙트럼 위상과 피치 변화를 사용합니다. **기존 DSP / Legacy DSP**에서 0.9 효과를 열 수 있습니다. **보코더 / Vocoder**에서 밴드 수와 파형을 선택하고 자동 음정 추적 효과를 섞을 수 있습니다.
3. **믹서 / Mixer**에서 두 트랙의 볼륨, 10밴드 EQ 및 하이패스·로우패스를 조절합니다. **원래 레벨로 합치기 / Combine at original levels**는 두 페이더를 100%로 설정합니다. 플레이어는 두 트랙을 함께 재생합니다. **소스 / Sources**에서 이 믹스를 16-bit PCM WAV로 저장할 수 있습니다.
4. **분석 / Analysis**에서 보컬의 단선율, 코드 진행, BPM, 조성을 추정합니다. 반주가 있으면 반주를 화성 분석에 사용합니다. 멜로디를 오선보·피아노롤에서 보고 MIDI로 저장할 수 있습니다. **프리셋 / Presets**에서 효과와 믹서 설정을 기기에 저장합니다.

입력은 8–192 kHz, 16/24/32-bit 정수 PCM WAV(모노/스테레오)를 지원합니다. 파일당 디코딩 한도는 128 MiB이고, AI 분리는 최대 5분입니다. 샘플레이트가 낮으면 나이퀴스트 주파수 이상의 EQ 밴드가 비활성화됩니다. 음악 분석은 일정한 템포와 단선율 보컬에 맞춰져 있고 결과는 추정값입니다. 악보는 4박 기준의 초안이며 가사 억제와 분리 품질은 녹음에 따라 달라집니다.

## 빌드 / Build

프로젝트는 Android SDK 35와 Gradle 8.9를 사용합니다. Java 및 Kotlin JVM 타깃은 17입니다.

```sh
gradle :app:testDebugUnitTest :app:assembleDebug
```

GitHub Actions의 **Build Shubab 1.1 APK** 실행에서 **Shubab-1.1-APK** 아티팩트를 받을 수 있습니다. APK는 디버그 서명으로 생성됩니다. 기존 0.9 빌드는 기존 워크플로에서 계속 제공됩니다.

단위 테스트에는 피치, 보코더 조합, 필터, WAV 믹스, MIDI, 코드·템포, 프리셋 검사가 포함됩니다. 실제 모델 추론 테스트를 로컬에서 실행하려면 [Kim Vocal 2](https://github.com/TRvlvr/model_repo/releases/download/all_public_uvr_models/Kim_Vocal_2.onnx) 파일의 경로를 `SHUBAB_ONNX_TEST_MODEL`에 지정합니다. CI에서는 모델을 내려받아 해시를 확인한 뒤 이 테스트도 실행합니다.

## Shubab 1.2 studio

- Sources accepts MP3, PCM WAV, FLAC, M4A, AAC (ADTS), OGG (Vorbis/Opus subject to Android codec availability), and the first audio track in an MP4. Audio is processed as Float32 PCM with file-backed storage for imported samples.
- Choose a SAF tree before separating, or confirm the default MediaStore location `Music/SHUBAB` on Android 10+. Android 8–9 requires a selected SAF tree. The two stems are saved as independent float WAV files, shared by content URI, and also loaded into the mixer. The existing separator limits a single job to five minutes.
- The Vocoder tab selects the conversion engine. The live No. 11 port uses the original additive coefficients, eight bands, and 8/42 ms timing. Its causal filters and envelope detection differ from the offline renderer. Melody tracking remains experimental. Original A/B monitors the input mix directly when it is loaded.
- Post FX and Master operate separately. Export supports WAV and FLAC in 16/24-bit and MP3 at 192/256/320 kbps. Use the original sample rate or 44.1/48 kHz. For these MP3 bitrates, original-rate export is available at 32, 44.1 or 48 kHz. A peak scan runs before choosing the output location.
- The APK uses package `com.shubab.app.v1`, versionCode 14. Android requires the same certificate as the installed app for an update. A fresh CI runner normally signs with its own debug key. The workflow can accept an existing update key via the `SHUBAB_KEYSTORE_BASE64`, `SHUBAB_STORE_PASSWORD`, `SHUBAB_KEY_ALIAS` and `SHUBAB_KEY_PASSWORD` GitHub Actions secrets and checks that certificate before uploading an update artifact.

MP3 encoding uses jump3r 1.0.5, a Java port of LAME distributed under [LGPL v2.1+](https://www.gnu.org/licenses/old-licenses/lgpl-2.1.html). [Corresponding library source](https://repo.maven.apache.org/maven2/de/sciss/jump3r/1.0.5/jump3r-1.0.5-sources.jar)

AAC and FLAC decoding sources are available with the published dependencies. [JAAD 0.9.4](https://repo.maven.apache.org/maven2/com/tianscar/javasound/jaad/0.9.4/jaad-0.9.4-sources.jar) · [jFLAC 1.5.2](https://repo.maven.apache.org/maven2/org/jflac/jflac-codec/1.5.2/jflac-codec-1.5.2-sources.jar)

## Shubab 1.3 classic channel vocoder

Open Vocoder → Classic 16-channel. The mode starts with a 155 Hz fixed sawtooth and full Strength and Wet. Sawtooth, 27% Pulse, and Additive are independent harmonic oscillators. The 16 matched fourth-order Butterworth bands use the research 105–7600 Hz ERB spacing at 44.1 kHz. Modulator RMS is measured at 64-sample intervals with 6/43 ms attack/release defaults, and each carrier band has centered 50 ms RMS normalization. The mode scales filter limits at lower sample rates.

Strength changes the interpolation between overall-envelope and per-band-envelope carrier modulation. Dry/Wet separately controls the dry vocal blend. Wet 100% uses no dry vocal when conversion is enabled and Original A/B monitoring is off. Use the built-in Classic 155 Hz preset to reset the vocal conversion, vocal EQ, post effects and mastering for comparison while keeping the stem levels. The conversion toggle and Dry/Wet affect the conversion stage. The post effects still process the dry vocal when conversion is disabled. Original A/B monitors the source directly. Backing and mastering remain separately controllable. Melody tracking uses the app tracker and is marked experimental. Research comparison uses fixed pitch, neutral brightness and backing/post effects off.

## SHUBAB 1.4

- The shared audio graph still serves monitoring and export. Strong Texture mode changes the spectral, granular, and source-filter-bank timbre without adding a second dry blend. Disable it to recover the previous sound. Presets saved before 1.4 load with Strong Texture disabled.
- Classic external vocoding keeps the research filter responses, carrier, RMS windows and timing. Pitch control can follow an imported or extracted monophonic MIDI sequence from the start of the song. MIDI rests fade the wet carrier, and Dry/Wet still controls the dry signal. Save the MIDI separately if you need it later.
- The instrument-file route extracts one dominant melody from isolated monophonic input. It cannot transcribe independent voices from a polyphonic recording. MIDI import supports Standard MIDI format 0/1 with PPQ and tempo events, excludes channel 10 percussion, and can preview overlapping MIDI notes. Vocoder control requires nonoverlapping notes. Preview supports timelines up to 3 minutes, subject to a combined note duration limit.
- The export dialog offers mix, processed vocal, or accompaniment when present. Accompaniment-only export uses its own sample rate when Original is selected and applies accompaniment volume, track EQ and master effects. Solo and mute do not silence a dedicated solo export.
- Choose an export folder in SHUBAB to retain the last export location and enable opening that directory. Android's document picker remains available for providers that only support creating a single file. Such providers may report a document identifier without exposing its parent folder.
- The package remains `com.shubab.app.v1` and 1.4 uses versionCode 15. In-place update still requires the certificate used by the existing installation.

## SHUBAB 1.5

- The pinned transport uses one mixed source timeline for vocal and backing. Seeking flushes the queued PCM on the running AudioTrack and applies a short fade at the destination. The audible playback head is mapped across full-track and A–B loop boundaries. A seek outside A–B clears that loop. Editor tabs and display modes leave the audio session and settings in place.
- The vocal selector includes ten modes. The fixed-pitch robot uses pulse-carrier envelope expansion and soft saturation. Soft and hard modes use separate wet shaping, dream uses a short spectrally shaped overlap, and abstract uses softened articulatory envelopes and guarded melodic-pitch updates. Existing classic, 11, legacy, external, filter-bank, spectral and granular engines remain accessible. The classic research parameters remain available.
- EQ retains all ten bands and three targets from 1.4. The graph displays requested band gains. Drum-named EQ presets change frequency balance on the selected signal.
- The bass and beat panels synthesize separate additive layers using a shared manual BPM. The source and separated stems stay intact. Audio tempo-grid alignment, isolated drum/bass separation, and replacing an existing recorded rhythm are outside this release.
- Expert workspace settings cover tab order, favorites, visibility, restoration, and the order of the three vocal post effects. The signal stages for conversion, track EQ/mix, and mastering keep their existing order.
- Type-specific presets and the full effect combination are saved locally. Source files, clip position, temporary imported MIDI and loop markers belong to the active session.
- The Android package remains `com.shubab.app.v1`; 1.5 uses versionCode 16. The same existing signing certificate is required for a compatible update.
