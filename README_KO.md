# NEXUS AI Android — v0.1.1

## v0.1.1 변경점
- Gemini 모델 자동 폴백: `gemini-3.5-flash-lite` → `gemini-2.5-flash-lite` → `gemini-3.8-flash`
- 응답 코드 `503`·`429`·`500`·`404` 또는 타임아웃·연결 오류일 때 다음 모델로 자동 재시도
- 접속 20초 / 응답 45초 타임아웃, API 키 앞뒤 공백 제거
- 모든 모델이 실패하면 모델별 실패 사유를 한 번에 표시
- versionCode 2 (0.1.0 위에 업데이트 설치용)

## 현재 포함된 기능
- Jetpack Compose 기반 태블릿 UI
- Gemini API 텍스트 대화 (앱 안에서 키 입력)
- Android 음성 인식 입력
- Android TTS 임시 음성 출력
- 기본 로컬 명령: Wi-Fi/블루투스 설정 열기, 접근성 설정 열기, 설치 앱 실행
- 사용자가 직접 활성화하는 Accessibility Service 골격

## 아직 구현하지 않은 기능
- 화면 캡처 및 이미지 기반 비전
- AI가 계획을 JSON 도구 호출로 반환하고 승인 후 실행하는 에이전트 루프
- ElevenLabs Apollo v2 음성 출력
- 오프라인 LLM
- 백그라운드 상시 대기/웨이크워드

실행하지 않은 작업을 완료했다고 표시하지 않도록 초기 버전은 의도적으로 기능을 제한했습니다.

## 빌드
필요: Android SDK 35, JDK 17 이상, Gradle 8.9 호환 환경.
프로젝트 루트에서:
    gradle :app:assembleDebug

APK 경로:
    app/build/outputs/apk/debug/app-debug.apk

AndroidIDE를 사용할 경우 프로젝트 폴더를 열고 Gradle 동기화 후 Run 또는 assembleDebug를 실행합니다.
AndroidIDE 프로젝트 자체가 보관 상태이므로 최신 SDK/Gradle에서 빌드 실패가 발생할 수 있습니다.

## 설치 및 첫 실행
1. APK 설치
2. NEXUS 실행
3. 본인이 발급받은 Gemini API 키 입력
4. 음성 입력 버튼을 눌러 마이크 권한 허용
5. '도움말' 또는 '와이파이 설정 열어줘'로 기본 기능 테스트
6. 화면 인식 권한 버튼을 눌러 Android 접근성 설정에서 NEXUS 서비스를 직접 활성화

## API 키 주의
이 버전은 개인 기기에서 기능을 시험하기 위한 프로토타입입니다. API 키는 앱의 비공개 SharedPreferences에 저장되지만, 클라이언트 앱에 저장된 키는 완전히 안전하지 않습니다. APK를 타인에게 배포하지 마세요. 공개 배포 전에는 Firebase AI Logic + App Check 또는 서버 프록시로 바꾸세요.

## ElevenLabs 음성
사용자가 지정한 "Apollo v2"의 정확한 ElevenLabs API model_id를 확인한 뒤 연결해야 합니다. 현재 코드는 Android TTS를 임시 출력 엔진으로 사용합니다. API 키나 voice_id를 소스에 넣지 않습니다.
