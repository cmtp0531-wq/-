# NEXUS AI Android — v0.2.12

## v0.2.12 변경점 (순수 텍스트 트리 tap_id · Cloudflare Workers AI 추가)
- **순수 Accessibility Tree + `tap_id` (좌표 계산 없음, 이미지 없음)**:
  - 화면 항목을 `{id, t, click/edit/scroll}` 초경량 형식(최대 60개)으로만 돌려준다. 좌표 x/y는 AI에 보내지 않는다.
  - `NexusAccessibilityService.collectScreen()`이 1번부터 순서대로 `id`를 매기고, 그 순간의 `id → Rect`를 스레드 안전하게 캐시한다(`readScreenJson()`/`snapshot()`마다 갱신).
  - `tapById(id)`는 캐시된 Rect의 중심을 `findClickableAt(...) + ACTION_CLICK`으로 누르고, 실패하면 제스처 탭으로 폴백한다. 커서를 그 자리에 보여주고 `{ok, id, matched, by, screen}`을 돌려준다.
  - 도구 목록에 `tap_id(id)`를 기본 클릭 도구로 추가(좌표 `tap` 도구는 제거, `tap_text`는 보조로 유지).
  - 시스템 프롬프트: “화면을 누를 때는 반드시 items의 id 번호로 tap_id(id)를 써라. 좌표 계산하지 마라.”
- **기록 다이어트**: API로 보내기 전에 오래된 `tool`(OpenAI 호환) / `functionResponse`(Gemini) 결과의 `items`를 `{"ok": true}`로 줄이고, 가장 최근 결과만 화면을 유지한다.
- **화면 캡처(비전) 토글**: 설정 → `화면 인식`의 “화면 캡처(비전) 사용” 스위치(SharedPreferences `use_vision_capture`, 기본 `false`).
  - 끄면(기본) `look_screen` 도구를 OpenAI 호환/Gemini 요청에서 필터링하고 캡처 공급자를 넘기지 않아 이미지가 클라우드로 전혀 가지 않는다.
  - 켜면 `look_screen` 도구와 화면 캡처가 이전 v0.2.11처럼 동작한다(Z.ai는 이미지 턴에 `glm-4.6v-flash` 자동 전환).
- **Cloudflare Workers AI 엔진 추가 (`CloudflareClient.kt`)**:
  - OpenAI 호환 `https://api.cloudflare.com/client/v4/accounts/{ACCOUNT_ID}/ai/v1/chat/completions`.
  - 설정에 `Cloudflare` 탭(Account ID · API Token · 모델, SharedPreferences `cf_account_id`, `cf_key`, `cf_model`), 상단 알약 `NEXUS · Cloudflare`.
  - 무료 티어(하루 10,000 Neurons) 기본 `@cf/zai-org/glm-4.7-flash` → `@cf/google/gemma-4-26b-a4b-it` → `@cf/openai/gpt-oss-20b` → `@cf/meta/llama-3.3-70b-instruct-fp8-fast` 순차 폴백.
  - 브리프의 `@cf/meta/llama-3.1-8b-instruct-fast` / `@cf/qwen/qwen2.5-7b-instruct`는 2026-12 Cloudflare 카탈로그에서 내려가(또는 deprecated) 없는 모델이라 쓰지 않는다.
- versionCode 15, versionName 0.2.12

## v0.2.11 변경점 (Z.ai 생각 모드 끄기 · 응답 개선)
- **생각(thinking) 모드 끄기**: Z.ai `glm-4.7-flash`는 기본이 강제 추론이라 `max_tokens`(1024)를 추론에 다 써 버려 정답이 비거나 25초 타임아웃이 났고, 그때마다 `다른 모델로 재시도 중…` 폴백만 반복했다.
  `OpenAiEngineSpec.disableThinking`을 추가해 Z.ai 요청에 `"thinking":{"type":"disabled"}`를 넣는다(비전 모델 `glm-4.6v-flash` 턴에는 넣지 않는다).
- **폴백 안전장치**: 엔진이 `thinking` 필드를 모르는 모델(예: `glm-4.5-flash`)이 400을 내면 그 필드만 빼고 같은 모델로 한 번 더 시도한다(400은 폴백 없이 끝나는 오류라 문구를 가리지 않는다).
- **tool_calls 파싱 보강**: Z.ai가 `tool_calls[i].function.arguments`를 JSON 문자열이 아니라 객체로 보내는 경우가 있어 둘 다 읽고, 기록에 되돌려 보낼 때는 문자열로 정규화한다.
- versionCode 14, versionName 0.2.11

## v0.2.10 변경점 (Z.ai 무료 엔진 추가)
- **Z.ai(Zhipu GLM 국제 포털) 엔진 추가**: `https://api.z.ai/api/paas/v4/chat/completions` (OpenAI 호환).
  설정 → AI 엔진에 `Z.ai` 탭과 API 키(`id.secret`)·모델 입력칸이 생겼다. 상단 알약에는 `NEXUS · Z.ai`로 표시된다.
- **무료 모델만 사용**: 텍스트 기본 `glm-4.7-flash` → 실패(404/429/5xx) 시 `glm-4.5-flash` 순차 폴백. 유료 모델(`glm-4.7`, `glm-5.3-flash` 등)은 넣지 않는다.
- **비전 자동 전환**: `look_screen`으로 이미지가 대화 기록에 들어온 턴에는 무료 비전 모델 **`glm-4.6v-flash`** 로 자동 전환한다(`OpenAiEngineSpec.visionModels`).
- **429 한 번 재시도**: Z.ai 무료 티어의 동시 요청 1개 제한(429)에 대응해 1.5초 쉬었다가 같은 모델을 한 번 더 시도한 뒤, 그래도 실패하면 다음 모델로 폴백한다.
- versionCode 13, versionName 0.2.10

## v0.2.9 변경점 (하이브리드 조작 · 말동무)
- **클릭 정확도**: 화면 수집을 2패스로 바꿔 조작 가능 노드 45개 + 일반 텍스트 15개(총 60개)를 모은다.
  좌표 `tap`은 먼저 그 지점의 가장 안쪽 클릭 가능 노드에 `ACTION_CLICK`을 보내고, 실패할 때만 제스처로 떨어진다.
- **`tap_text`**: 화면 글자(또는 설명)로 찾아 누른다. AI가 픽셀 좌표를 잘못 계산해 헛손질하는 일이 줄어든다.
- **`steps` 배치**: `device_action(steps=[...])`로 최대 5개 동작을 220ms 간격으로 실행하고 마지막에만 화면을 한 번 붙인다.
- **`look_screen` (하이브리드 캡처)**: `canTakeScreenshot`을 켜서 아이콘·썸네일처럼 글자로 알 수 없을 때만 화면을 JPEG(긴 변 960px)로 찍어 모델에 넘긴다. 실패·미지원이면 글자 모드로 계속한다.
- **말동무 톤**: 잡담·고민에는 도구를 부르지 않고 짧게 답하도록 프롬프트를 고쳤고, 성격 프리셋에 `블래키`를 추가했다. 기본 TTS는 피치 0.95·속도 1.06으로 조금 더 자연스럽게.
- **음성 대화 링**: 음성 대화 모드에서 블래키 주위에 듣기(민트)/말하기(화이트) 링이 은은하게 숨쉰다.
- **배경화면**: 웹 이미지 검색으로 자동 변경하던 기능(v0.2.8)은 **제거**했다. 배경화면을 바꾸겠다고 하면 기기 기본 선택창(갤러리)만 연다.
- versionCode 12, versionName 0.2.9

## v0.2.0 변경점 (블래키 통합)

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
