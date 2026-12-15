package com.nexus.tablet

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.RecognitionListener
import android.speech.tts.TextToSpeech
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

class MainActivity : ComponentActivity(), TextToSpeech.OnInitListener {
    private var tts: TextToSpeech? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)
        setContent { NexusScreen(
            onSpeak = { speak(it) },
            onOpenAccessibility = { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
            onOpenApp = { name -> launchAppByName(name) }
        ) }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) tts?.language = Locale.KOREAN
    }

    private fun speak(text: String) {
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "nexus_reply")
    }

    private fun launchAppByName(query: String): String {
        val pm = packageManager
        val apps = pm.getInstalledApplications(PackageManager.GET_META_DATA)
        val match = apps.firstOrNull {
            pm.getApplicationLabel(it).toString().contains(query, ignoreCase = true)
        } ?: return "앱을 찾지 못했어: $query"
        val intent = pm.getLaunchIntentForPackage(match.packageName)
            ?: return "이 앱은 실행할 수 없어."
        startActivity(intent)
        return "${pm.getApplicationLabel(match)} 실행을 요청했어."
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }
}

@Composable
private fun NexusScreen(
    onSpeak: (String) -> Unit,
    onOpenAccessibility: () -> Unit,
    onOpenApp: (String) -> String
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { context.getSharedPreferences("nexus_settings", MODE_PRIVATE) }
    var apiKey by remember { mutableStateOf(prefs.getString("gemini_key", "") ?: "") }
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("준비됨 · 로컬 명령 사용 가능") }
    val messages = remember { mutableStateListOf("NEXUS" to "안녕하세요. 태블릿 작업을 도울 준비가 됐습니다.") }
    val scope = rememberCoroutineScope()

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> status = if (granted) "마이크 권한 허용됨" else "마이크 권한이 필요합니다." }

    fun localCommand(command: String): String? {
        val q = command.trim()
        return when {
            q.contains("접근성 설정") || q.contains("화면 제어 설정") -> {
                onOpenAccessibility(); "접근성 설정을 열었어. NEXUS 화면 인식 서비스를 직접 켜 줘."
            }
            q.contains("와이파이") || q.contains("Wi-Fi", true) -> {
                context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)); "Wi-Fi 설정을 열었어."
            }
            q.contains("블루투스") -> {
                context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)); "블루투스 설정을 열었어."
            }
            q.startsWith("앱 실행 ") -> onOpenApp(q.removePrefix("앱 실행 ").trim())
            q == "도움말" -> "가능한 로컬 명령: '와이파이 설정 열어줘', '블루투스 설정 열어줘', '앱 실행 크롬', '접근성 설정 열어줘'."
            else -> null
        }
    }

    val speechLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!spoken.isNullOrBlank()) input = spoken
    }

    fun send() {
        val prompt = input.trim()
        if (prompt.isEmpty() || busy) return
        messages.add("나" to prompt)
        input = ""
        val local = localCommand(prompt)
        if (local != null) {
            messages.add("NEXUS" to local)
            onSpeak(local)
            return
        }
        if (apiKey.isBlank()) {
            val warning = "Gemini API 키를 먼저 입력해 줘. 오프라인에서는 '도움말'에 표시된 기본 명령을 사용할 수 있어."
            messages.add("NEXUS" to warning)
            onSpeak(warning)
            return
        }
        busy = true
        status = "Gemini에 요청 중…"
        scope.launch {
            val answer = withContext(Dispatchers.IO) {
                GeminiClient.generate(apiKey, prompt)
            }
            messages.add("NEXUS" to answer)
            onSpeak(answer)
            status = "준비됨"
            busy = false
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Color(0xFF75E0C0),
        background = Color(0xFF0B1115),
        surface = Color(0xFF141E24)
    )) {
        Column(
            Modifier.fillMaxSize().background(Color(0xFF0B1115)).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("NEXUS", style = MaterialTheme.typography.headlineLarge, color = Color(0xFF75E0C0))
            Text("PERSONAL TABLET AGENT  ·  v0.1.0", color = Color.LightGray)
            Text(status, color = Color(0xFF75E0C0), style = MaterialTheme.typography.labelMedium)

            OutlinedTextField(
                value = apiKey, onValueChange = { apiKey = it; prefs.edit().putString("gemini_key", it).apply() },
                label = { Text("Gemini API 키") }, modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onOpenAccessibility) { Text("화면 인식 권한") }
                OutlinedButton(onClick = {
                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
                        == PackageManager.PERMISSION_GRANTED) {
                        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR")
                        }
                        speechLauncher.launch(intent)
                    } else permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }) { Text("음성 입력") }
            }

            LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(messages) { (speaker, message) ->
                    Surface(
                        color = if (speaker == "나") Color(0xFF1B3434) else Color(0xFF18232B),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Column(Modifier.fillMaxWidth().padding(12.dp)) {
                            Text(speaker, color = Color(0xFF75E0C0), style = MaterialTheme.typography.labelSmall)
                            Spacer(Modifier.height(4.dp))
                            Text(message, color = Color.White)
                        }
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = input, onValueChange = { input = it },
                    modifier = Modifier.weight(1f), placeholder = { Text("NEXUS에게 명령하기") },
                    maxLines = 3
                )
                Button(onClick = { send() }, enabled = !busy) { Text("전송") }
            }
            Text("현재 버전은 대화·음성 입력·기본 로컬 명령·접근성 서비스 등록까지 제공합니다. 자동 작업 실행은 다음 단계에서 추가합니다.",
                color = Color.Gray, style = MaterialTheme.typography.bodySmall)
        }
    }
}

private const val MODE_PRIVATE = 0
