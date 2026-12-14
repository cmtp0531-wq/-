import java.net.URI

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.example.handtouch"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.example.handtouch"
        minSdk = 30
        targetSdk = 35
        versionCode = 10
        versionName = "10.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    // 툴체인을 강제로 요구하지 않고 자바 타깃과 Kotlin 타깃만 17로 맞춘다.
    // (Android Studio 번들 JDK가 21이어도 그대로 빌드된다.)
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

// 손 제스처·얼굴 인식 모델은 용량이 커서 저장소에 넣지 않고 빌드할 때 받아 온다.
// v7 은 손 제스처(gesture_recognizer.task) + 얼굴 위치(blaze_face_short_range.tflite) +
// 얼굴 특징(face_landmarker.task) 세 가지를 쓴다.
val mediapipeBase = "https://storage.googleapis.com/mediapipe-models/"
val modelPaths = listOf(
    "gesture_recognizer/gesture_recognizer/float16/1/gesture_recognizer.task",
    "face_detector/blaze_face_short_range/float16/1/blaze_face_short_range.tflite",
    "face_landmarker/face_landmarker/float16/1/face_landmarker.task"
)
val assetsDir = layout.projectDirectory.dir("src/main/assets")

val downloadHandLandmarkerModel = tasks.register("downloadHandLandmarkerModel") {
    group = "build"
    description = "MediaPipe 손 제스처·얼굴 모델을 src/main/assets 로 내려받는다."
    outputs.files(modelPaths.map { assetsDir.file(it.substringAfterLast('/')) })

    doLast {
        val outDir = assetsDir.asFile
        outDir.mkdirs()
        modelPaths.forEach { path ->
            val out = File(outDir, path.substringAfterLast('/'))
            if (out.exists() && out.length() > 0L) return@forEach
            val part = File(outDir, out.name + ".part")
            URI(mediapipeBase + path).toURL().openStream().use { input ->
                part.outputStream().use { output -> input.copyTo(output) }
            }
            if (!part.renameTo(out)) throw GradleException("모델 파일을 저장하지 못했습니다: $out")
        }
    }
}

// assets 병합 전에 모델이 준비되어 있어야 한다.
tasks.named("preBuild") { dependsOn(downloadHandLandmarkerModel) }
tasks.matching { it.name.startsWith("merge") && it.name.endsWith("Assets") }
    .configureEach { dependsOn(downloadHandLandmarkerModel) }

dependencies {
    implementation("com.squareup.okhttp3:okhttp:4.12.0")   // 자비스(제미나이 라이브) 웹소켓
    implementation("com.google.android.gms:play-services-auth:21.2.0")   // 구글 로그인
    val cameraX = "1.4.2"
    implementation("androidx.camera:camera-camera2:$cameraX")
    implementation("androidx.camera:camera-lifecycle:$cameraX")
    implementation("androidx.camera:camera-view:$cameraX")   // 얼굴 등록 미리보기
    implementation("androidx.lifecycle:lifecycle-service:2.9.0")
    implementation("com.google.mediapipe:tasks-vision:0.10.26")
}
