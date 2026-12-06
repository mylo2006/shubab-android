# 슈밥 (Shubab) — Android 개인용 시제품

## 현재 구현된 기능
- Android 문서 선택기로 PCM WAV 보컬 불러오기
- 신스 질감 / 그레인 / 링 변조 강도 조절
- 원본과 처리 결과 미리 듣기
- 처리 결과를 PCM 16-bit WAV로 저장
- 원본 파일을 덮어쓰지 않음

## 지원 입력
- WAV 컨테이너, PCM 정수 샘플
- 모노 또는 스테레오
- 16 / 24 / 32-bit
- 8 kHz ~ 192 kHz

MP3, AAC, FLAC, WAV float 및 압축 WAV는 현재 미지원입니다.

## 중요한 한계
이것은 첫 번째 실험용 DSP 시제품입니다. 처리 체인은 링 변조, 짧은 모듈레이션 딜레이,
그레인 홀드, 소프트 클리핑을 조합합니다. 원본의 길이와 타이밍은 유지하지만,
전문적인 포먼트 보정·피치 추적·스펙트럴 보코더·AI 음성 변환은 아직 구현하지 않았습니다.
원하는 GOING HOME 음색에 맞는지는 실제 보컬 스템으로 반드시 청취 테스트해야 합니다.

## 빌드 방법
1. PC에 Android Studio 설치
2. 이 프로젝트 폴더를 Android Studio에서 Open
3. Gradle Sync 완료
4. Android 기기를 USB로 연결하고 Run 실행
5. 또는 Build > Build Bundle(s) / APK(s) > Build APK(s)

기본 설정: minSdk 26 (Android 8.0 이상), target/compile SDK 35.
첫 Gradle 빌드에는 인터넷 연결이 필요해 의존 라이브러리를 내려받습니다.

## 다음 개발 단계
- 파형 표시 및 구간 재생
- 파라미터 프리셋 저장
- 포먼트/스펙트럼 기반 DSP 추가
- 원본 반주 불러오기 및 믹싱
- AI 보컬/반주 분리 기능 검토 (모델 용량·기기 성능·라이선스 확인 후)
