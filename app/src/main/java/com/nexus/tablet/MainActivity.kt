package com.nexus.tablet

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val INK = Color(0xFF0B1115)
private val SURFACE = Color(0xFF141E24)
private val ACCENT = Color(0xFF75E0C0)
private val USER_BUBBLE = Color(0xFF1B3434)
private val WARN = Color(0xFFFFA726)
private const val IDLE_TEXT = "준비됨"
private const val SETTINGS = "nexus_settings"

private val PERSONA_PRESETS = listOf(
    "자비스" to "정중하고 간결한 집사 말투. 존댓말을 쓰고 군더더기 없이 답한다.",
    "무뚝뚝" to "무뚝뚝하고 담백한 반말. 필요한 말만 한다.",
    "친근" to "편하고 따뜻한 친구 같은 말투. 가끔 가볍게 농담한다."
)
private val DEFAULT_PERSONA = PERSONA_PRESETS[0].second

class ChatMessage(val id: Long, val who: String, val text: String)

class UiState {
    var geminiKey by mutableStateOf("")
    var elevenKey by mutableStateOf("")
    var voiceId by mutableStateOf(ElevenLabsClient.DEFAULT_VOICE_ID)
    var persona by mutableStateOf(DEFAULT_PERSONA)
    var status by mutableStateOf(IDLE_TEXT)
    var ttsNote by mutableStateOf("")
    var conv by mutableStateOf(false)
    var busy by mutableStateOf(false)
    var showSettings by mutableStateOf(false)
    var accessibilityOn by mutableStateOf(false)
    var voiceLoading by mutableStateOf(false)
    var voiceNote by mutableStateOf("")
    val messages = mutableStateListOf<ChatMessage>()
    val voices = mutableStateListOf<ElevenLabsClient.Voice>()
}

class MainActivity : ComponentActivity(), TextToSpeech.OnInitListener {

    private val state = UiState()
    private val history = mutableListOf<JSONObject>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var prefs: SharedPreferences

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var player: MediaPlayer? = null
    private var playbackDone: CompletableDeferred<Boolean>? = null
    private var recognizer: SpeechRecognizer? = null
    private var emptyTries = 0
    private var seq = 0L

    private val audioPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            state.status = "마이크 권한 허용됨"
            if (state.conv) listenOnce()
        } else {
            state.conv = false
            state.status = "마이크 권한이 필요해"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences(SETTINGS, Context.MODE_PRIVATE)
        state.geminiKey = prefs.getString("gemini_key", "").orEmpty()
        state.elevenKey = prefs.getString("eleven_key", "").orEmpty()
        state.voiceId = prefs.getString("voice_id", ElevenLabsClient.DEFAULT_VOICE_ID)
            .orEmpty().ifBlank { ElevenLabsClient.DEFAULT_VOICE_ID }
        state.persona = prefs.getString("persona", DEFAULT_PERSONA).orEmpty().ifBlank { DEFAULT_PERSONA }
        state.accessibilityOn = NexusAccessibilityService.instance != null

        add("NEXUS", "NEXUS v0.2.1이야. 마이크를 누르면 연속 대화, 아래에 입력하면 글로 대화해. 화면 제어를 켜면 앱을 직접 조작할 수 있어.")

        tts = TextToSpeech(this, this)

        setContent {
            NexusTheme {
                if (state.showSettings) {
                    SettingsScreen(
                        state = state,
                        onGeminiKey = { v -> state.geminiKey = v; prefs.edit().putString("gemini_key", v).apply() },
                        onElevenKey = { v -> state.elevenKey = v; prefs.edit().putString("eleven_key", v).apply() },
                        onVoiceId = { v -> state.voiceId = v; prefs.edit().putString("voice_id", v).apply() },
                        onPersona = { v -> state.persona = v; prefs.edit().putString("persona", v).apply() },
                        onTestVoice = { testVoice() },
                        onLoadVoices = { loadVoices() },
                        onPickVoice = { v -> pickVoice(v) },
                        onOpenAccessibility = { openAccessibilitySettings() },
                        onClose = { state.showSettings = false; state.accessibilityOn = NexusAccessibilityService.instance != null }
                    )
                } else {
                    ChatScreen(
                        state = state,
                        onSend = { handle(it, withVoice = false) },
                        onToggleConv = { toggleConversation() },
                        onStop = { stopSpeak() },
                        onOpenSettings = {
                            state.showSettings = true
                            state.accessibilityOn = NexusAccessibilityService.instance != null
                        },
                        onOpenAccessibility = { openAccessibilitySettings() }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        state.accessibilityOn = NexusAccessibilityService.instance != null
    }

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            ttsReady = false
            return
        }
        val result = tts?.setLanguage(Locale.KOREAN)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            tts?.setLanguage(Locale.getDefault())
        }
        ttsReady = true
    }

    override fun onDestroy() {
        state.conv = false
        recognizer?.let { runCatching { it.destroy() } }
        recognizer = null
        stopPlayback()
        tts?.stop()
        tts?.shutdown()
        scope.cancel()
        super.onDestroy()
    }

    // ------------------------------------------------------------ 대화

    private fun add(who: String, text: String) {
        state.messages.add(ChatMessage(seq++, who, text))
    }

    private fun handle(text: String, withVoice: Boolean) {
        val prompt = text.trim()
        if (prompt.isEmpty() || state.busy) return
        state.busy = true
        add("나", prompt)
        state.status = "생각 중…"
        scope.launch {
            val answer = ask(prompt)
            add("NEXUS", answer)
            state.busy = false
            if (withVoice || state.conv) {
                say(answer)
                if (state.conv && !state.busy) {
                    state.status = IDLE_TEXT
                    listenOnce()
                } else {
                    state.status = IDLE_TEXT
                }
            } else {
                state.status = IDLE_TEXT
            }
        }
    }

    private suspend fun ask(prompt: String): String {
        val key = state.geminiKey.trim()
        if (key.isBlank()) {
            return "설정에서 Gemini API 키를 먼저 넣어 줘."
        }
        val result = try {
            GeminiClient.runAgent(
                apiKey = key,
                systemPrompt = buildSystemPrompt(),
                history = history,
                userText = prompt,
                executor = { name, args -> runTool(name, args) }
            )
        } catch (e: Exception) {
            return "오류가 났어: ${e.message ?: "알 수 없는 오류"}"
        }
        for (note in result.tools) add("도구", note)
        return result.text
    }

    private fun buildSystemPrompt(): String {
        val persona = state.persona.trim().ifBlank { DEFAULT_PERSONA }
        return "너는 NEXUS다. 사용자의 개인 AI 비서이고 한국어로 답한다. " +
            "답은 음성으로 읽히므로 마크다운 기호와 이모지 없이 짧게 말한다.\n" +
            "기기 조작 규칙: 특정 앱을 열어달라는 요청이면 read_screen보다 먼저 " +
            "device_action(action='open_app', app='...')으로 앱을 열고 그다음 화면을 읽어라. " +
            "그 밖의 조작 전에는 read_screen으로 화면을 확인하고 좌표는 그 결과의 값만 쓴다. " +
            "동작 뒤에는 다시 확인한다. 결제, 삭제, 전송처럼 되돌리기 어려운 동작은 실행 전에 사용자에게 먼저 묻는다. " +
            "도구가 오류를 돌려주면 실행했다고 말하지 말고 사유를 짧게 알린다.\n" +
            "성격: $persona"
    }

    private suspend fun runTool(name: String, args: JSONObject): JSONObject =
        withContext(Dispatchers.Main) {
            val service = NexusAccessibilityService.instance
            when (name) {
                "get_time" -> JSONObject().put(
                    "now",
                    SimpleDateFormat("yyyy년 M월 d일 EEEE a h:mm", Locale.KOREAN).format(Date())
                )
                "set_timer" -> {
                    val seconds = args.optInt("seconds", 0)
                    if (seconds <= 0) {
                        JSONObject().put("error", "seconds가 필요해.")
                    } else {
                        scope.launch {
                            delay(seconds.coerceAtMost(3600) * 1000L)
                            val msg = "타이머가 끝났어요."
                            add("NEXUS", msg)
                            say(msg)
                        }
                        JSONObject().put("ok", true).put("seconds", seconds)
                    }
                }
                "read_screen" -> service?.readScreenJson() ?: notReady()
                "device_action" -> service?.deviceAction(args) ?: notReady()
                else -> JSONObject().put("error", "알 수 없는 도구: $name")
            }
        }

    private fun notReady(): JSONObject = JSONObject().put(
        "error",
        "화면 제어가 꺼져 있어. 사용자에게 설정 > 접근성에서 'NEXUS 화면 인식 서비스'를 켜 달라고 안내할 것."
    )

    // ------------------------------------------------------------ 음성 출력

    private fun testVoice() {
        scope.launch { say("안녕. NEXUS야. 이 목소리 어때?") }
    }

    /** ElevenLabs /v1/voices 에서 이 계정으로 쓸 수 있는 보이스를 받아 설정 화면에 나열한다. */
    private fun loadVoices() {
        val key = state.elevenKey.trim()
        if (key.isBlank()) {
            state.voiceNote = "ElevenLabs API 키를 먼저 넣어 줘."
            return
        }
        if (state.voiceLoading) return
        state.voiceLoading = true
        state.voiceNote = "불러오는 중…"
        scope.launch {
            val listed = withContext(Dispatchers.IO) { ElevenLabsClient.fetchAvailableVoices(key) }
            state.voiceLoading = false
            state.voices.clear()
            state.voices.addAll(listed.voices)
            state.voiceNote = listed.error ?: "내 계정에서 쓸 수 있는 보이스 ${listed.voices.size}개야. 하나를 눌러 골라."
        }
    }

    private fun pickVoice(voice: ElevenLabsClient.Voice) {
        state.voiceId = voice.id
        prefs.edit().putString("voice_id", voice.id).apply()
        state.voiceNote = "'${voice.name}'로 바꿨어. 음성 테스트를 눌러 확인해 봐."
    }

    private suspend fun say(text: String) {
        val clean = cleanForSpeech(text)
        if (clean.isBlank()) return
        state.status = "말하는 중…"

        val key = state.elevenKey.trim()
        val vid = state.voiceId.trim().ifBlank { ElevenLabsClient.DEFAULT_VOICE_ID }

        if (key.isBlank()) {
            state.ttsNote = "ElevenLabs 키 없음 · Android 기본 음성으로 말해"
            androidTts(clean)
            state.status = IDLE_TEXT
            return
        }

        var autoVoice: ElevenLabsClient.Voice? = null
        val result = withContext(Dispatchers.IO) {
            ElevenLabsClient.synthesize(this@MainActivity, key, vid, clean, onVoiceSwitch = { picked ->
                autoVoice = picked
            })
        }
        autoVoice?.let { picked ->
            state.voiceId = picked.id
            prefs.edit().putString("voice_id", picked.id).apply()
            add("안내", "이 보이스는 내 계정에서 막혀서 '${picked.name}'로 자동 전환해 저장했어. (${picked.id})")
        }
        val file = result.file
        if (file != null) {
            if (playFile(file)) {
                state.ttsNote = "ElevenLabs ${result.model}"
                state.status = IDLE_TEXT
                return
            }
            val note = "ElevenLabs 음성 재생 실패 · Android 음성으로 대체"
            state.ttsNote = note
            add("안내", note)
        } else {
            val note = (result.error ?: "ElevenLabs 실패") + " · Android 음성으로 대체"
            state.ttsNote = note
            add("안내", note)
        }
        androidTts(clean)
        state.status = IDLE_TEXT
    }

    private suspend fun playFile(file: File): Boolean {
        stopPlayback()
        val done = CompletableDeferred<Boolean>()
        playbackDone = done
        val mp = MediaPlayer()
        player = mp
        return try {
            mp.setDataSource(file.absolutePath)
            mp.setOnCompletionListener { done.complete(true) }
            mp.setOnErrorListener { _, _, _ ->
                done.complete(false)
                true
            }
            mp.prepare()
            mp.start()
            val played = done.await()
            runCatching { mp.release() }
            if (player === mp) player = null
            if (playbackDone === done) playbackDone = null
            played
        } catch (e: Exception) {
            runCatching { mp.release() }
            if (player === mp) player = null
            if (playbackDone === done) playbackDone = null
            false
        }
    }

    private suspend fun androidTts(text: String) {
        val engine = tts
        if (!ttsReady || engine == null) {
            state.ttsNote = (state.ttsNote + " · Android 음성도 준비되지 않았어").trim(' ', '·')
            return
        }
        val id = "nexus_${System.nanoTime()}"
        val done = CompletableDeferred<Unit>()
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) {
                if (utteranceId == id) done.complete(Unit)
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                if (utteranceId == id) done.complete(Unit)
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                if (utteranceId == id) done.complete(Unit)
            }

            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                if (utteranceId == id) done.complete(Unit)
            }
        })
        engine.speak(text.take(3500), TextToSpeech.QUEUE_FLUSH, null, id)
        withTimeoutOrNull(120_000L) { done.await() }
    }

    private fun stopSpeak() {
        stopPlayback()
        runCatching { tts?.stop() }
        state.status = IDLE_TEXT
    }

    private fun stopPlayback() {
        val done = playbackDone
        playbackDone = null
        if (done != null && !done.isCompleted) done.complete(true)
        val mp = player
        player = null
        if (mp != null) {
            runCatching { mp.stop() }
            runCatching { mp.release() }
        }
    }

    private fun cleanForSpeech(text: String): String =
        text.replace(Regex("```[\\s\\S]*?```"), " ")
            .replace(Regex("https?://\\S+"), "링크")
            .replace(Regex("[*_`#>~]"), "")
            .replace(Regex("\\s+"), " ")
            .trim()

    // ------------------------------------------------------------ 연속 대화

    private fun toggleConversation() {
        if (state.conv) stopConversation() else startConversation()
    }

    private fun startConversation() {
        if (state.busy) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            audioPermission.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            state.status = "이 기기에서 음성 인식을 쓸 수 없어. 채팅으로 입력해 줘."
            return
        }
        state.conv = true
        emptyTries = 0
        listenOnce()
    }

    private fun stopConversation() {
        state.conv = false
        emptyTries = 0
        recognizer?.let {
            runCatching { it.cancel() }
            runCatching { it.destroy() }
        }
        recognizer = null
        stopSpeak()
        state.status = IDLE_TEXT
    }

    private fun listenOnce() {
        if (!state.conv || state.busy) return
        recognizer?.let { runCatching { it.destroy() } }
        val rec = SpeechRecognizer.createSpeechRecognizer(this)
        recognizer = rec
        rec.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                state.status = "듣고 있어요"
            }

            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit

            override fun onError(error: Int) {
                if (!state.conv) return
                if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                    if (++emptyTries <= 2) {
                        listenOnce()
                        return
                    }
                }
                state.conv = false
                state.status = "음성 인식 오류 ($error). 마이크를 다시 눌러 줘."
            }

            override fun onResults(results: Bundle?) {
                emptyTries = 0
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (!text.isNullOrBlank()) {
                    handle(text, withVoice = true)
                } else if (state.conv) {
                    listenOnce()
                }
            }

            override fun onPartialResults(partialResults: Bundle?) = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        runCatching { rec.startListening(intent) }.onFailure {
            state.conv = false
            state.status = "음성 인식을 시작하지 못했어: ${it.message ?: "알 수 없는 오류"}"
        }
    }

    private fun openAccessibilitySettings() {
        runCatching { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
    }
}

// ---------------------------------------------------------------- UI

@Composable
private fun NexusTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = ACCENT,
            onPrimary = Color(0xFF06221C),
            background = INK,
            surface = SURFACE,
            onBackground = Color.White,
            onSurface = Color.White
        ),
        content = content
    )
}

@Composable
private fun ChatScreen(
    state: UiState,
    onSend: (String) -> Unit,
    onToggleConv: () -> Unit,
    onStop: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAccessibility: () -> Unit
) {
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(state.messages.size) {
        if (state.messages.isNotEmpty()) {
            listState.animateScrollToItem(state.messages.size - 1)
        }
    }

    Column(
        Modifier.fillMaxSize().background(INK).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("NEXUS AI", style = MaterialTheme.typography.headlineMedium, color = ACCENT)
                Text(
                    "PERSONAL TABLET AGENT · v0.2.1",
                    color = Color.Gray,
                    style = MaterialTheme.typography.labelSmall
                )
            }
            OutlinedButton(onClick = onOpenSettings) { Text("설정") }
        }

        Text(state.status, color = ACCENT, style = MaterialTheme.typography.labelMedium)
        if (state.ttsNote.isNotBlank()) {
            Text(state.ttsNote, color = WARN, style = MaterialTheme.typography.labelSmall)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onToggleConv, modifier = Modifier.weight(1f)) {
                Text(if (state.conv) "🎙 대화 멈춤" else "🎙 연속 대화")
            }
            if (state.busy) {
                OutlinedButton(onClick = onStop) { Text("말 멈춤") }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (state.accessibilityOn) "화면 제어 켜짐" else "화면 제어 꺼짐",
                color = if (state.accessibilityOn) ACCENT else WARN,
                style = MaterialTheme.typography.labelSmall
            )
            if (!state.accessibilityOn) {
                TextButton(onClick = onOpenAccessibility) { Text("설정 열기") }
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            state = listState,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(state.messages, key = { it.id }) { message ->
                val mine = message.who == "나"
                val tool = message.who == "도구"
                val color = when {
                    mine -> USER_BUBBLE
                    tool -> Color(0xFF101A1F)
                    message.who == "안내" -> Color(0xFF241A10)
                    else -> Color(0xFF18232B)
                }
                Surface(color = color, shape = RoundedCornerShape(14.dp)) {
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Text(
                            message.who,
                            color = if (tool) Color.Gray else ACCENT,
                            style = MaterialTheme.typography.labelSmall
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(message.text, color = Color.White)
                    }
                }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("NEXUS에게 말하기") },
                maxLines = 3
            )
            Button(
                onClick = {
                    val text = input
                    input = ""
                    onSend(text)
                },
                enabled = !state.busy
            ) { Text("전송") }
        }
    }
}

@Composable
private fun SettingsScreen(
    state: UiState,
    onGeminiKey: (String) -> Unit,
    onElevenKey: (String) -> Unit,
    onVoiceId: (String) -> Unit,
    onPersona: (String) -> Unit,
    onTestVoice: () -> Unit,
    onLoadVoices: () -> Unit,
    onPickVoice: (ElevenLabsClient.Voice) -> Unit,
    onOpenAccessibility: () -> Unit,
    onClose: () -> Unit
) {
    Column(
        Modifier.fillMaxSize().background(INK).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("설정", style = MaterialTheme.typography.headlineSmall, color = ACCENT, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = onClose) { Text("닫기") }
        }

        OutlinedTextField(
            value = state.geminiKey,
            onValueChange = onGeminiKey,
            label = { Text("Gemini API 키") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )

        OutlinedTextField(
            value = state.elevenKey,
            onValueChange = onElevenKey,
            label = { Text("ElevenLabs API 키") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )

        OutlinedTextField(
            value = state.voiceId,
            onValueChange = onVoiceId,
            label = { Text("ElevenLabs Voice ID") },
            placeholder = { Text(ElevenLabsClient.DEFAULT_VOICE_ID) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        Text(
            "기본값 ${ElevenLabsClient.DEFAULT_VOICE_ID} (Rachel · 계정에 들어 있는 기본 보이스). " +
                "공유 라이브러리 보이스(Warren 등)는 무료 계정에서 402가 나면 자동으로 쓸 수 있는 보이스로 바뀌어.",
            color = Color.Gray,
            style = MaterialTheme.typography.labelSmall
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(onClick = onLoadVoices, enabled = !state.voiceLoading) {
                Text(if (state.voiceLoading) "불러오는 중…" else "내 허용 보이스 불러오기")
            }
            if (state.voices.isNotEmpty()) {
                Text(
                    "${state.voices.size}개 · 눌러서 선택",
                    color = Color.Gray,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
        if (state.voiceNote.isNotBlank()) {
            Text(state.voiceNote, color = WARN, style = MaterialTheme.typography.labelSmall)
        }

        for (voice in state.voices) {
            val picked = voice.id == state.voiceId
            Surface(
                color = if (picked) USER_BUBBLE else Color(0xFF101A1F),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (picked) "${voice.name} · 사용 중" else voice.name,
                            color = if (picked) ACCENT else Color.White,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            listOfNotNull(
                                voice.category.ifBlank { null },
                                voice.labels.ifBlank { null },
                                voice.id
                            ).joinToString(" · "),
                            color = Color.Gray,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    if (!picked) {
                        TextButton(onClick = { onPickVoice(voice) }) { Text("사용") }
                    }
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onTestVoice) { Text("음성 테스트") }
            OutlinedButton(onClick = onOpenAccessibility) { Text("접근성 설정") }
        }
        if (state.ttsNote.isNotBlank()) {
            Text(state.ttsNote, color = WARN, style = MaterialTheme.typography.labelSmall)
        }

        Text(
            if (state.accessibilityOn) "화면 제어: 켜짐" else "화면 제어: 꺼짐 — 접근성 설정에서 NEXUS 화면 인식 서비스를 켜 줘",
            color = if (state.accessibilityOn) ACCENT else WARN,
            style = MaterialTheme.typography.labelMedium
        )

        Text("성격 프리셋", color = ACCENT, style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((name, text) in PERSONA_PRESETS) {
                if (state.persona == text) {
                    Button(onClick = { onPersona(text) }) { Text(name) }
                } else {
                    OutlinedButton(onClick = { onPersona(text) }) { Text(name) }
                }
            }
        }

        OutlinedTextField(
            value = state.persona,
            onValueChange = onPersona,
            label = { Text("성격 지시 (직접 입력)") },
            modifier = Modifier.fillMaxWidth(),
            minLines = 3
        )

        Text(
            "키는 이 기기의 비공개 저장소에만 있고 소스나 저장소에는 들어가지 않아. APK는 혼자 쓰는 용도로만 써.",
            color = Color.Gray,
            style = MaterialTheme.typography.labelSmall
        )
    }
}
