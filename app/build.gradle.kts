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
        versionCode = 1
        versionName = "1.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    // JDK 툴체인을 따로 요구하지 않고, 자바 타깃과 Kotlin 타깃만 17로 맞춘다.
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

// 손 인식 모델(hand_landmarker.task)은 용량이 커서 저장소에 넣지 않고 빌드할 때 받아 온다.
val modelUrl =
    "https://storage.googleapis.com/mediapipe-models/hand_landmarker/hand_landmarker/float16/1/hand_landmarker.task"
val modelFile = layout.projectDirectory.file("src/main/assets/hand_landmarker.task")

val downloadHandLandmarkerModel = tasks.register("downloadHandLandmarkerModel") {
    group = "build"
    description = "MediaPipe 손 인식 모델을 src/main/assets 로 내려받는다."
    outputs.file(modelFile)
    doLast {
        val out = modelFile.asFile
        if (out.exists() && out.length() > 0L) return@doLast
        out.parentFile.mkdirs()
        val part = File(out.parentFile, out.name + ".part")
        URI(modelUrl).toURL().openStream().use { input ->
            part.outputStream().use { output -> input.copyTo(output) }
        }
        if (!part.renameTo(out)) throw GradleException("모델 파일을 저장하지 못했습니다: $out")
    }
}

// assets 병합 전에 모델이 준비되어 있어야 한다.
tasks.named("preBuild") { dependsOn(downloadHandLandmarkerModel) }
tasks.matching { it.name.startsWith("merge") && it.name.endsWith("Assets") }
    .configureEach { dependsOn(downloadHandLandmarkerModel) }

dependencies {
    val cameraX = "1.4.2"
    implementation("androidx.camera:camera-camera2:$cameraX")
    implementation("androidx.camera:camera-lifecycle:$cameraX")
    implementation("androidx.lifecycle:lifecycle-service:2.9.0")
    implementation("com.google.mediapipe:tasks-vision:0.10.26")
}
