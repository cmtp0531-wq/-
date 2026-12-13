# 손터치 (HandTouch)

앞면 카메라로 손을 읽어서 **화면을 손가락처럼 조작하는 안드로이드 앱**입니다.
MediaPipe Hand Landmarker 로 손끝 21개를 추적해 커서를 띄우고, 접근성 서비스로 탭·끌기·뒤로가기를
대신 보냅니다. 배경에는 손을 따라 반응하는 시계 캐릭터가 WebView 로 떠 있습니다.

- 언어/도구: Kotlin, CameraX, MediaPipe Tasks (hand_landmarker)
- SDK: compileSdk 36 / minSdk 30 (Android 11) / targetSdk 35
- 빌드: Gradle 8.14.3 + AGP 8.13.0 + JDK 17

## 하는 일

1. **손 조종** — 앞면 카메라 영상에서 엄지와 검지 끝의 중간점을 커서로 씁니다.
   화면 가운데 60% 영역을 화면 전체로 늘려서 손을 크게 움직이지 않아도 끝까지 닿습니다.
2. **누르기/클릭** — 엄지와 검지를 붙이면(핀치) 누르는 상태, 펴면 그 자리에서 탭이 나갑니다.
   캐릭터 화면이 아닌 다른 앱에서는 커서가 움직인 만큼 끌기(drag)로 나갑니다.
3. **뒤로가기** — 주먹을 0.6초 유지하면 한 번 뒤로갑니다.
4. **시계 캐릭터** — `app/src/main/assets/clock.html`. 눈동자가 손(커서) 쪽을 따라가고,
   손으로 볼을 잡아당기면 늘어납니다. 오른쪽(가로 화면에서는 위쪽)에 현재 시각과 날짜가 보입니다.

## 제스처 정리

| 손동작 | 앱이 하는 일 |
| --- | --- |
| 엄지·검지 끝의 중간점 | 커서(노란 점) 이동 |
| 엄지와 검지 오므리기 | 누르는 중 (점이 빨갛게 작아짐) |
| 오므린 채 조금 움직였다가 펴기 | 그 자리에서 탭 |
| 오므린 채 크게 끌었다가 펴기 | 다른 앱에서 드래그 (캐릭터 화면에서는 볼 당기기) |
| 주먹 0.6초 | 뒤로가기 |
| 손을 화면에서 놓기 | 0.4초 뒤 커서 사라짐 |

## 사용 방법

1. 앱을 열고 **1번 버튼**으로 접근성 설정에서 `손터치`를 켭니다(처음 한 번).
2. **2번 버튼**을 누르면 카메라 권한을 묻고, 허용하면 바로 손 조종이 시작됩니다.
   (Android 13 이상에서는 알림 권한도 함께 묻습니다.)
3. **정지** 버튼을 누르면 카메라 추적이 꺼집니다.

접근성 서비스가 꺼져 있으면 카메라를 켜도 커서·탭을 보낼 수 없어서, 앱이 안내 문구를 띄웁니다.

## 빌드

### Android Studio

1. `File > Open` 으로 이 폴더를 엽니다.
2. Gradle 동기화가 끝나면 실행(`Run`)하면 됩니다.

### 명령줄

저장소에는 `gradlew` 가 없습니다. Gradle 8.14.3 과 JDK 17 이 설치돼 있으면 그대로 빌드됩니다.

```bash
gradle assembleDebug
# 결과: app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

wrapper 를 직접 만들고 싶다면 한 번만 `gradle wrapper --gradle-version 8.14.3` 을 실행하면 됩니다.

### GitHub Actions

`main` 브랜치에 push 하면 `.github/workflows/android.yml` 이 자동으로 `assembleDebug` 를 돌리고
APK 를 아티팩트로 올립니다. Actions 탭 → 해당 실행 → Artifacts → `HandTouch-debug-apk` 에서 받으면 됩니다.

## 손 인식 모델

`hand_landmarker.task`(약 8MB)는 저장소에 넣지 않았습니다.
빌드할 때 `downloadHandLandmarkerModel` 태스크가 MediaPipe 공식 주소에서 `app/src/main/assets/` 로
자동으로 내려받습니다(이미 있으면 건너뜀). 그래서 **첫 빌드에는 인터넷이 필요합니다.**

## 프로젝트 구조

```
app/src/main/
├── AndroidManifest.xml
├── java/com/example/handtouch/
│   ├── MainActivity.kt     # 시계 WebView + 접근성/카메라 권한 안내 버튼
│   ├── CamService.kt       # 포그라운드 카메라 서비스: 손 인식 → 커서/제스처
│   └── TouchService.kt     # 접근성 서비스: 커서 오버레이 + 탭/끌기 전송
├── assets/clock.html       # 손을 따라 반응하는 시계 캐릭터
└── res/xml/touch.xml       # 접근성 서비스 설정
```

## 참고

- 화면 회전을 따라가며, 앞면 카메라의 좌우 반전은 되돌려서 씁니다.
- 전면 카메라를 계속 쓰기 때문에 배터리를 꽤 씁니다. 필요할 때만 켜 두세요.
- 시계 캐릭터는 블래키를 모티브로 만든 개인용 그림입니다.
- 개인 학습용 프로젝트입니다.
