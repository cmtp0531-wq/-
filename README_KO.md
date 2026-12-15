# NEXUS AI Android — v0.2.0

## v0.2.0 변경점 (블래키 통합)
- **Termux/ADB 브리지 없이** 앱 자체 접근성 서비스로 화면 읽기·조작 (blacky.zip 기능을 Kotlin으로 이식)
  - `read_screen`: 화면의 글자·버튼을 `{t, x, y, tap}` 목록(최대 80개)으로 반환
  - `tap(x,y)` (0길이 패스 방지용 `lineTo(x+1,y+1)`), `swipe`, `scroll(up/down/left/right)`
  - `type(text)`: `ACTION_SET_TEXT`로 한글/영문 즉시 입력, 실패 시 클립보드 붙여넣기 폴백
  - `key(back/home/recents/enter)`, `open_app(이름 또는 패키지명)`, `open_url`
- **Gemini Function Calling 에이전트 루프(최대 10라운드)**
  - 도구 선언: `read_screen`, `device_action`, `set_timer`, `get_time`
  - 모델이 `functionCall`을 돌려주면 접근성 서비스로 실행하고 `functionResponse`로 회신
  - 모델 content 객체를 그대로 보관해 `thoughtSignature` 등 부속 필드 유지
  - v0.1.1의 3모델 폴백(`gemini-3.5-flash-lite` → `gemini-2.5-flash-lite` → `gemini-3.8-flash`)과
    접속 20초 / 응답 45초 타임아웃 유지
  - 성격 프롬프트를 `systemInstruction`에 반영
- **ElevenLabs 음성 출력** (`ElevenLabsClient`)
  - 기본 Voice ID `7QN34D2r3hCNwbOYIeK0` (Warren, 무료 플랜에서 바로 동작)
  - `eleven_flash_v2_5` → 실패 시 `eleven_multilingual_v2`로 재시도, MP3를 받아 `MediaPlayer`로 재생
  - 401/402/403/404/422/429 등 **정확한 실패 사유를 UI에 표시**하고 Android TTS로 폴백
- **UI 개편**: 상단 연속 음성 대화(마이크) 버튼, 채팅 입력, 설정 화면
  (Gemini 키 / ElevenLabs 키 / Voice ID / 성격 프리셋 3종+직접 입력 / 접근성 권한 상태·바로가기 / 음성 테스트)
- versionCode 3, versionName 0.2.0

## 설치
- v0.1.x와 **CI 서명이 달라서** 위에 덮어 설치되지 않는다. 기존 `NEXUS AI`를 지우고 새 APK를 설치한다.

## 사용 순서
1. APK 설치 → NEXUS 실행
2. 설정에서 Gemini API 키 입력
3. (선택) ElevenLabs API 키 입력 → 음성 테스트
4. 화면 제어를 쓰려면 설정 → 접근성 → `NEXUS 화면 인식 서비스` 켜기
5. 마이크를 누르면 연속 대화, 아래 입력창은 글로 대화

## 접근성 서비스가 하는 일
- 사용자가 요청한 작업을 수행할 때만 화면 노드를 읽고, 탭·스와이프·입력·앱 실행을 수행한다.
- 결제·삭제·전송처럼 되돌리기 어려운 동작은 실행 전에 사용자에게 묻도록 프롬프트에 지시한다.
- 화면 내용을 외부 서버로 보내지 않는다. 다만 대화·도구 결과는 Gemini API로 전송된다.
- 은행 앱처럼 보안상 화면을 막는 앱은 읽지 못한다.

## 빌드
필요: Android SDK 35, JDK 17 이상, Gradle 8.14.3.
    gradle :app:assembleDebug

APK 경로: `app/build/outputs/apk/debug/app-debug.apk`

## API 키 주의
API 키는 앱 비공개 SharedPreferences에만 저장되고 저장소에는 들어가지 않는다.
클라이언트 앱에 저장된 키는 완전히 안전하지 않으므로 APK를 타인에게 배포하지 마라.
