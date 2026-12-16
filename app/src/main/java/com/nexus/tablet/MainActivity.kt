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
import android.view.View
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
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

// v0.2.2 팔레트 — 올블랙 + 다크 카드 + 시안/인디고 액센트
private val BG = Color(0xFF000000)
private val CARD = Color(0xFF111318)
private val CARD_SOFT = Color(0xFF0C0E13)
private val BORDER = Color(0xFF222633)
private val ACCENT = Color(0xFF38BDF8)
private val ACCENT2 = Color(0xFF818CF8)
private val MINT = Color(0xFF5CF2D0)
private val TEXT_MAIN = Color(0xFFF2F4F8)
private val TEXT_DIM = Color(0xFF7C8699)
private val USER_BUBBLE = Color(0xFF17202F)
private val WARN = Color(0xFFFFA726)

private const val IDLE_TEXT = "대기 중"
private const val SETTINGS = "nexus_settings"

// v0.2.3 음성 엔진 3종 — 설정에 저장되는 값
private const val ENGINE_FISH = "fish"
private const val ENGINE_ELEVEN = "eleven"
private const val ENGINE_ANDROID = "android"

// v0.2.6 AI 엔진 4종 — 설정에 저장되는 값
private const val AI_GEMINI = "gemini"
private const val AI_GROQ = "groq"
private const val AI_NVIDIA = "nvidia"
private const val AI_OPENROUTER = "openrouter"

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
    var fishKey by mutableStateOf("")
    var fishVoiceId by mutableStateOf("")

    /** 지금 쓰는 음성 엔진: fish / eleven / android */
    var engine by mutableStateOf(ENGINE_ANDROID)

    /** 지금 쓰는 AI 엔진: gemini / groq / nvidia / openrouter */
    var aiEngine by mutableStateOf(AI_GEMINI)
    var groqKey by mutableStateOf("")
    var groqModel by mutableStateOf(GroqClient.DEFAULT_MODEL)
    var nvidiaKey by mutableStateOf("")
    var nvidiaModel by mutableStateOf(NvidiaClient.DEFAULT_MODEL)
    var openrouterKey by mutableStateOf("")
    var openrouterModel by mutableStateOf(OpenRouterClient.DEFAULT_MODEL)
    var persona by mutableStateOf(DEFAULT_PERSONA)
    var status by mutableStateOf(IDLE_TEXT)
    var ttsNote by mutableStateOf("")
    var conv by mutableStateOf(false)
    var busy by mutableStateOf(false)
    var showSettings by mutableStateOf(false)
    var accessibilityOn by mutableStateOf(false)
    var voiceLoading by mutableStateOf(false)
    var voiceNote by mutableStateOf("")

    /** 블래키 표정: idle / listening / thinking / speaking */
    var agentState by mutableStateOf("idle")
    val messages = mutableStateListOf<ChatMessage>()
    val voices = mutableStateListOf<ElevenLabsClient.Voice>()
}

class MainActivity : ComponentActivity(), TextToSpeech.OnInitListener {

    private val state = UiState()
    private val history = mutableListOf<JSONObject>()
    private val groqHistory = mutableListOf<JSONObject>()
    private val nvidiaHistory = mutableListOf<JSONObject>()
    private val openRouterHistory = mutableListOf<JSONObject>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var prefs: SharedPreferences

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var player: MediaPlayer? = null
    private var playbackDone: CompletableDeferred<Boolean>? = null
    private var recognizer: SpeechRecognizer? = null
    private var emptyTries = 0
    private var seq = 0L
    private var blacky: WebView? = null

    private val audioPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            state.status = "마이크 권한 허용됨"
            if (state.conv) listenOnce()
        } else {
            state.conv = false
            state.status = "마이크 권한이 필요해"
            setAgentState("idle")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences(SETTINGS, Context.MODE_PRIVATE)
        state.geminiKey = prefs.getString("gemini_key", "").orEmpty()
        state.elevenKey = prefs.getString("eleven_key", "").orEmpty()
        state.fishKey = prefs.getString("fish_key", "").orEmpty()
        state.fishVoiceId = prefs.getString("fish_voice_id", "").orEmpty()
        state.voiceId = prefs.getString("voice_id", ElevenLabsClient.DEFAULT_VOICE_ID)
            .orEmpty().ifBlank { ElevenLabsClient.DEFAULT_VOICE_ID }
        state.engine = restoredEngine()
        state.groqKey = prefs.getString("groq_key", "").orEmpty()
        state.groqModel = prefs.getString("groq_model", GroqClient.DEFAULT_MODEL).orEmpty()
            .ifBlank { GroqClient.DEFAULT_MODEL }
        state.nvidiaKey = prefs.getString("nvidia_key", "").orEmpty()
        state.nvidiaModel = prefs.getString("nvidia_model", NvidiaClient.DEFAULT_MODEL).orEmpty()
            .ifBlank { NvidiaClient.DEFAULT_MODEL }
        state.openrouterKey = prefs.getString("openrouter_key", "").orEmpty()
        state.openrouterModel = prefs.getString("openrouter_model", OpenRouterClient.DEFAULT_MODEL).orEmpty()
            .ifBlank { OpenRouterClient.DEFAULT_MODEL }
        state.aiEngine = prefs.getString("ai_engine", "").orEmpty().ifBlank {
            when {
                state.groqKey.isNotBlank() -> AI_GROQ
                state.nvidiaKey.isNotBlank() -> AI_NVIDIA
                state.openrouterKey.isNotBlank() -> AI_OPENROUTER
                else -> AI_GEMINI
            }
        }
        state.persona = prefs.getString("persona", DEFAULT_PERSONA).orEmpty().ifBlank { DEFAULT_PERSONA }
        state.accessibilityOn = NexusAccessibilityService.instance != null

        tts = TextToSpeech(this, this)

        setContent {
            NexusTheme {
                if (state.showSettings) {
                    SettingsSheet(
                        state = state,
                        onGeminiKey = { v -> state.geminiKey = v; prefs.edit().putString("gemini_key", v).apply() },
                        onAiEngine = { e -> selectAiEngine(e) },
                        onGroqKey = { v -> setGroqKey(v) },
                        onGroqModel = { v ->
                            state.groqModel = v
                            prefs.edit().putString("groq_model", v).apply()
                        },
                        onNvidiaKey = { v -> setNvidiaKey(v) },
                        onNvidiaModel = { v ->
                            state.nvidiaModel = v
                            prefs.edit().putString("nvidia_model", v).apply()
                        },
                        onOpenRouterKey = { v -> setOpenRouterKey(v) },
                        onOpenRouterModel = { v ->
                            state.openrouterModel = v
                            prefs.edit().putString("openrouter_model", v).apply()
                        },
                        onElevenKey = { v -> state.elevenKey = v; prefs.edit().putString("eleven_key", v).apply() },
                        onVoiceId = { v -> state.voiceId = v; prefs.edit().putString("voice_id", v).apply() },
                        onFishKey = { v -> setFishKey(v) },
                        onFishVoiceId = { v -> state.fishVoiceId = v; prefs.edit().putString("fish_voice_id", v).apply() },
                        onEngine = { e -> pickEngine(e) },
                        onPersona = { v -> state.persona = v; prefs.edit().putString("persona", v).apply() },
                        onTestVoice = { testVoice() },
                        onTestFish = { testFish() },
                        onLoadVoices = { loadVoices() },
                        onPickVoice = { v -> pickVoice(v) },
                        onOpenAccessibility = { openAccessibilitySettings() },
                        onClose = {
                            state.showSettings = false
                            state.accessibilityOn = NexusAccessibilityService.instance != null
                        }
                    )
                } else {
                    ChatScreen(
                        state = state,
                        onSend = { handle(it, withVoice = false) },
                        onToggleConv = { toggleConversation() },
                        onClear = { clearConversation() },
                        onOpenSettings = {
                            state.showSettings = true
                            state.accessibilityOn = NexusAccessibilityService.instance != null
                        },
                        onOpenAccessibility = { openAccessibilitySettings() },
                        onBlackyReady = { web -> blacky = web }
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

    // ------------------------------------------------------------ 블래키 표정

    private fun setAgentState(value: String) {
        state.agentState = value
        val web = blacky ?: return
        runOnUiThread {
            runCatching {
                web.evaluateJavascript("window.Nexus && window.Nexus.setState('$value')", null)
            }
        }
    }

    private fun setSpeaking(on: Boolean) {
        val web = blacky ?: return
        runOnUiThread {
            runCatching {
                web.evaluateJavascript("window.Nexus && window.Nexus.setSpeaking($on)", null)
            }
        }
    }

    // ------------------------------------------------------------ 대화

    private fun add(who: String, text: String) {
        state.messages.add(ChatMessage(seq++, who, text))
    }

    private fun clearConversation() {
        state.messages.clear()
        history.clear()
        groqHistory.clear()
        nvidiaHistory.clear()
        openRouterHistory.clear()
        state.status = IDLE_TEXT
    }

    private fun handle(text: String, withVoice: Boolean) {
        val prompt = text.trim()
        if (prompt.isEmpty() || state.busy) return
        state.busy = true
        add("나", prompt)
        state.status = "생각 중…"
        setAgentState("thinking")
        scope.launch {
            // v0.2.6: 서버 왕복 없이 바로 되는 명령은 AI 엔진 종류와 무관하게 로컬 직통(LocalFastPath)이 먼저 처리한다.
            val service = NexusAccessibilityService.instance
            val fast = if (service != null) {
                try {
                    LocalFastPath.handle(prompt, service) { status ->
                        state.status = status
                        service.setHudStatus(status)
                    }
                } catch (e: Exception) {
                    null
                }
            } else {
                null
            }
            if (fast != null) {
                if (fast.note.isNotBlank()) add("도구", fast.note)
                add("NEXUS", fast.reply)
                state.busy = false
                finishTurn(fast.reply, withVoice)
                return@launch
            }
            val answer = ask(prompt)
            add("NEXUS", answer)
            state.busy = false
            finishTurn(answer, withVoice)
        }
    }

    /**
     * v0.2.5: 음성 재생(say)은 별도 코루틴에서 돌린다. 말이 끝나기를 기다리는 동안
     * 다음 명령 처리나 화면 조작이 막히지 않는다. 연속 대화일 때만 말이 끝난 뒤 듣기를 다시 시작한다.
     */
    private fun finishTurn(answer: String, withVoice: Boolean) {
        if (withVoice || state.conv) {
            scope.launch {
                say(answer)
                if (state.conv) {
                    listenOnce()
                } else {
                    state.status = IDLE_TEXT
                    setAgentState("idle")
                }
            }
        } else {
            state.status = IDLE_TEXT
            setAgentState("idle")
        }
    }

    private suspend fun ask(prompt: String): String = when (state.aiEngine) {
        AI_GROQ -> askOpenAi(GroqClient.SPEC, state.groqKey, state.groqModel, groqHistory, prompt)
        AI_NVIDIA -> askOpenAi(NvidiaClient.SPEC, state.nvidiaKey, state.nvidiaModel, nvidiaHistory, prompt)
        AI_OPENROUTER -> askOpenAi(OpenRouterClient.SPEC, state.openrouterKey, state.openrouterModel, openRouterHistory, prompt)
        else -> askGemini(prompt)
    }

    private suspend fun askGemini(prompt: String): String {
        val key = state.geminiKey.trim()
        if (key.isBlank()) {
            return "설정에서 Gemini API 키를 먼저 넣어 줘. (또는 AI 엔진을 Groq·NVIDIA·OpenRouter로 바꿔도 돼.)"
        }
        val service = NexusAccessibilityService.instance
        service?.setAgentBusy(true)
        val result = try {
            GeminiClient.runAgent(
                apiKey = key,
                systemPrompt = buildSystemPrompt(),
                history = history,
                userText = prompt,
                onStatus = { text ->
                    scope.launch { state.status = text }
                    NexusAccessibilityService.instance?.setHudStatus(text)
                },
                executor = { name, args -> runTool(name, args) }
            )
        } catch (e: Exception) {
            service?.setAgentBusy(false)
            return "오류가 났어: ${e.message ?: "알 수 없는 오류"}"
        }
        service?.setAgentBusy(false)
        for (note in result.tools) add("도구", note)
        return result.text
    }

    /**
     * v0.2.6: Groq·NVIDIA NIM·OpenRouter는 같은 OpenAI 호환 루프를 쓴다.
     * 엔진별로 키·모델·히스토리만 골라 넘기면 도구 9종(read_screen, tap, swipe, scroll, type, key, open_app, open_url, play_youtube)이 그대로 동작한다.
     */
    private suspend fun askOpenAi(
        spec: OpenAiEngineSpec,
        key: String,
        model: String,
        history: MutableList<JSONObject>,
        prompt: String
    ): String {
        if (key.trim().isBlank()) {
            return "설정에서 ${spec.label} API 키를 먼저 넣어 줘."
        }
        val service = NexusAccessibilityService.instance
        service?.setAgentBusy(true)
        val result = try {
            OpenAiCompatibleClient.runAgent(
                spec = spec,
                apiKey = key,
                systemPrompt = buildOpenAiSystemPrompt(),
                model = model.trim().ifBlank { spec.defaultModel },
                history = history,
                userText = prompt,
                onStatus = { text ->
                    scope.launch { state.status = text }
                    NexusAccessibilityService.instance?.setHudStatus(text)
                },
                executor = { name, args -> runOpenAiTool(name, args) }
            )
        } catch (e: Exception) {
            service?.setAgentBusy(false)
            return "오류가 났어: ${e.message ?: "알 수 없는 오류"}"
        }
        service?.setAgentBusy(false)
        for (note in result.tools) add("도구", note)
        return result.text
    }

    private fun buildOpenAiSystemPrompt(): String {
        val persona = state.persona.trim().ifBlank { DEFAULT_PERSONA }
        return "너는 NEXUS다. 사용자의 개인 AI 비서이고 한국어로 답한다. " +
            "답은 음성으로 읽히므로 마크다운 기호와 이모지 없이 짧게 말한다.\n" +
            "기기 조작 규칙:\n" +
            "1) 앱을 열어 달라는 요청이면 read_screen보다 먼저 open_app(app='...')을 부른다. " +
            "앱 이름은 사용자가 쓴 줄임말 그대로 넣어도 되고(카톡, 윱, 배민 등), 못 찾으면 candidates 목록을 보고 다시 고른다. " +
            "2) 모든 도구 결과에는 항상 최신 화면(screen.items)이 함께 들어 있다. 그러니 행동 뒤에 read_screen을 또 부르지 말고 " +
            "그 screen을 보고 바로 다음 행동을 해라. 정말 화면이 늦게 바뀌어 보일 때만 read_screen을 다시 부른다. " +
            "3) '유튜브에서 OO 틀어줘/재생해줘'라고 하면 검색창에 입력만 하고 끝내지 마라. " +
            "play_youtube(query='...')로 검색 결과를 연 뒤, 결과 screen에서 실제 영상(제목/썸네일) 항목 하나를 tap 해서 재생 화면으로 들어간 것까지 확인하고 완료라고 답한다. " +
            "4) 한 번에 해야 할 일이 명확하면 중간에 멈춰 묻지 말고 끝까지 완료한다. " +
            "5) 결제, 삭제, 전송처럼 되돌리기 어려운 동작만 실행 전에 사용자에게 먼저 묻는다. " +
            "6) 도구가 오류를 돌려주면 실행했다고 말하지 말고 사유를 짧게 알린다.\n" +
            "성격: $persona"
    }

    /** OpenAI 호환 엔진의 평면 도구 이름을 기존 접근성 서비스 동작으로 옮긴다. */
    private suspend fun runOpenAiTool(name: String, args: JSONObject): JSONObject =
        withContext(Dispatchers.Main) {
            val service = NexusAccessibilityService.instance
            when (name) {
                "read_screen" -> service?.readScreenJson() ?: notReady()
                "play_youtube" -> service?.deviceAction(
                    JSONObject().put("action", "play_youtube")
                        .put("query", args.optString("query", args.optString("text")))
                ) ?: notReady()
                "tap", "swipe", "scroll", "type", "key", "open_app", "open_url" -> {
                    val a = JSONObject(args.toString())
                    a.put("action", name)
                    service?.deviceAction(a) ?: notReady()
                }
                else -> JSONObject().put("error", "알 수 없는 도구: $name")
            }
        }

    private fun buildSystemPrompt(): String {
        val persona = state.persona.trim().ifBlank { DEFAULT_PERSONA }
        return "너는 NEXUS다. 사용자의 개인 AI 비서이고 한국어로 답한다. " +
            "답은 음성으로 읽히므로 마크다운 기호와 이모지 없이 짧게 말한다.\n" +
            "기기 조작 규칙:\n" +
            "1) 앱을 열어 달라는 요청이면 read_screen보다 먼저 device_action(action='open_app', app='...')을 부른다. " +
            "앱 이름은 사용자가 쓴 줄임말 그대로 넣어도 되고(카톡, 윱, 배민 등), 못 찾으면 candidates 목록을 보고 다시 고른다. " +
            "2) device_action 결과에는 항상 최신 화면(screen.items)이 함께 들어 있다. 그러니 행동 뒤에 read_screen을 또 부르지 말고 " +
            "그 screen을 보고 바로 다음 행동을 해라. 정말 화면이 늦게 바뀌어 보일 때만 read_screen이나 wait 값을 크게 줘서 한 번 더 확인한다. " +
            "3) '유튜브에서 OO 틀어줘/재생해줘'라고 하면 검색창에 입력만 하고 끝내지 마라. " +
            "play_youtube(query='...')로 검색 결과를 연 뒤, 결과 screen에서 실제 영상(제목/썸네일) 항목 하나를 tap 해서 재생 화면으로 들어간 것까지 확인하고 완료라고 답한다. " +
            "4) 한 번에 해야 할 일이 명확하면 중간에 멈춰 묻지 말고 끝까지 완료한다. " +
            "5) 결제, 삭제, 전송처럼 되돌리기 어려운 동작만 실행 전에 사용자에게 먼저 묻는다. " +
            "6) 도구가 오류를 돌려주면 실행했다고 말하지 말고 사유를 짧게 알린다.\n" +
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
                "play_youtube" -> service?.deviceAction(
                    JSONObject().put("action", "play_youtube").put("query", args.optString("query"))
                ) ?: notReady()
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

    /** Fish Audio 목소리만 따로 들어보는 버튼. 누르면 엔진을 Fish Audio로 바꾸고 테스트 문장을 말한다. */
    private fun testFish() {
        state.engine = ENGINE_FISH
        scope.launch { say("안녕. NEXUS야. Fish Audio 목소리 테스트야.") }
    }

    /**
     * 저장된 엔진 선택이 있으면 그대로 쓰고, 없으면 Fish Audio 키 → ElevenLabs 키 → 기기 기본 TTS 순으로 고른다.
     * 설정에서 엔진 칩을 직접 고르면 voice_engine_pinned가 켜져서 Fish Audio 키를 넣어도 엔진이 저절로 바뀌지 않는다.
     */
    private fun restoredEngine(): String {
        val pinned = prefs.getBoolean("voice_engine_pinned", false)
        val saved = prefs.getString("voice_engine", "").orEmpty()
        if (pinned && (saved == ENGINE_FISH || saved == ENGINE_ELEVEN || saved == ENGINE_ANDROID)) {
            return saved
        }
        return autoEngine()
    }

    private fun autoEngine(): String = when {
        state.fishKey.isNotBlank() -> ENGINE_FISH
        state.elevenKey.isNotBlank() -> ENGINE_ELEVEN
        else -> ENGINE_ANDROID
    }

    /** Fish Audio 키를 넣으면(엔진을 직접 고른 적이 없을 때) 바로 Fish Audio가 우선 엔진이 된다. */
    private fun setFishKey(value: String) {
        val wasBlank = state.fishKey.isBlank()
        state.fishKey = value
        prefs.edit().putString("fish_key", value).apply()
        if (wasBlank && value.isNotBlank()) {
            // 키를 새로 넣으면 엔진도 Fish Audio로 맞춘다. 칩으로 골라 둔 엔진이 있으면 그것도 Fish Audio로 바꿔 둔다.
            state.engine = ENGINE_FISH
            if (prefs.getBoolean("voice_engine_pinned", false)) {
                prefs.edit().putString("voice_engine", ENGINE_FISH).apply()
            }
        } else if (!prefs.getBoolean("voice_engine_pinned", false)) {
            state.engine = autoEngine()
        }
    }

    /** AI 엔진 칩으로 엔진을 직접 고른다. */
    private fun selectAiEngine(engine: String) {
        state.aiEngine = engine
        prefs.edit().putString("ai_engine", engine).apply()
    }

    /** Groq API 키를 처음 넣으면(비어 있다가 값이 들어오면) AI 엔진도 Groq으로 자동 선택한다. */
    private fun setGroqKey(value: String) {
        val wasBlank = state.groqKey.isBlank()
        state.groqKey = value
        prefs.edit().putString("groq_key", value).apply()
        if (wasBlank && value.isNotBlank()) selectAiEngine(AI_GROQ)
    }

    /** v0.2.6: NVIDIA NIM 키를 처음 넣으면 AI 엔진도 NVIDIA로 자동 선택한다. */
    private fun setNvidiaKey(value: String) {
        val wasBlank = state.nvidiaKey.isBlank()
        state.nvidiaKey = value
        prefs.edit().putString("nvidia_key", value).apply()
        if (wasBlank && value.isNotBlank()) selectAiEngine(AI_NVIDIA)
    }

    /** v0.2.6: OpenRouter 키를 처음 넣으면 AI 엔진도 OpenRouter로 자동 선택한다. */
    private fun setOpenRouterKey(value: String) {
        val wasBlank = state.openrouterKey.isBlank()
        state.openrouterKey = value
        prefs.edit().putString("openrouter_key", value).apply()
        if (wasBlank && value.isNotBlank()) selectAiEngine(AI_OPENROUTER)
    }

    private fun pickEngine(engine: String) {
        state.engine = engine
        prefs.edit().putString("voice_engine", engine).putBoolean("voice_engine_pinned", true).apply()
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
        setAgentState("speaking")
        setSpeaking(true)

        when (state.engine) {
            ENGINE_FISH -> fishSay(clean)
            ENGINE_ELEVEN -> elevenSay(clean)
            else -> {
                state.ttsNote = "기기 기본 TTS"
                androidTts(clean)
                setSpeaking(false)
                state.status = IDLE_TEXT
            }
        }
    }

    /** Fish Audio(s3-pro-free)로 말한다. 실패하면 정확한 사유를 남기고 Android TTS로 이어서 말한다. */
    private suspend fun fishSay(clean: String) {
        val key = state.fishKey.trim()
        if (key.isBlank()) {
            state.ttsNote = "Fish Audio 키 없음 · Android 기본 음성으로 말해"
            androidTts(clean)
            setSpeaking(false)
            state.status = IDLE_TEXT
            return
        }

        val result = withContext(Dispatchers.IO) {
            FishAudioClient.synthesize(this@MainActivity, key, state.fishVoiceId, clean)
        }
        val file = result.file
        if (file != null) {
            if (playFile(file)) {
                state.ttsNote = "Fish Audio ${result.model} · ${result.byteCount / 1024}KB"
                setSpeaking(false)
                state.status = IDLE_TEXT
                return
            }
            val note = "Fish Audio 음성 재생 실패 · Android 음성으로 대체"
            state.ttsNote = note
            add("안내", note)
        } else {
            val note = (result.error ?: "Fish Audio 실패") + " · Android 음성으로 대체"
            state.ttsNote = note
            add("안내", note)
        }
        androidTts(clean)
        setSpeaking(false)
        state.status = IDLE_TEXT
    }

    /** ElevenLabs로 말한다. 402/404면 이 계정에서 쓸 수 있는 보이스로 자동 전환해 다시 시도한다. */
    private suspend fun elevenSay(clean: String) {
        val key = state.elevenKey.trim()
        val vid = state.voiceId.trim().ifBlank { ElevenLabsClient.DEFAULT_VOICE_ID }

        if (key.isBlank()) {
            state.ttsNote = "ElevenLabs 키 없음 · Android 기본 음성으로 말해"
            androidTts(clean)
            setSpeaking(false)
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
                setSpeaking(false)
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
        setSpeaking(false)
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
        stopPlayback()
        runCatching { tts?.stop() }
        setSpeaking(false)
        state.status = IDLE_TEXT
        setAgentState("idle")
    }

    private fun listenOnce() {
        if (!state.conv || state.busy) return
        setAgentState("listening")
        state.status = "듣고 있어요…"
        recognizer?.let { runCatching { it.destroy() } }
        val rec = SpeechRecognizer.createSpeechRecognizer(this)
        recognizer = rec
        rec.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                state.status = "듣고 있어요…"
                setAgentState("listening")
            }

            override fun onBeginningOfSpeech() {
                state.status = "듣는 중…"
                setAgentState("listening")
            }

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
                state.status = "음성 인식 오류 ($error). 블래키를 다시 눌러 줘."
                setAgentState("idle")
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
            setAgentState("idle")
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
            secondary = ACCENT2,
            onPrimary = Color(0xFF04141C),
            background = BG,
            surface = CARD,
            onBackground = TEXT_MAIN,
            onSurface = TEXT_MAIN
        ),
        content = content
    )
}

@Composable
private fun HudDot(on: Boolean, modifier: Modifier = Modifier) = Box(
    modifier
        .size(9.dp)
        .clip(CircleShape)
        .background(if (on) MINT else WARN)
)

@Composable
private fun ChatScreen(
    state: UiState,
    onSend: (String) -> Unit,
    onToggleConv: () -> Unit,
    onClear: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onBlackyReady: (WebView?) -> Unit
) {
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val empty = state.messages.isEmpty()
    val charWeight by animateFloatAsState(
        targetValue = if (empty) 1.55f else 0.82f,
        animationSpec = tween(420),
        label = "char"
    )
    val chatWeight by animateFloatAsState(
        targetValue = if (empty) 0.35f else 1f,
        animationSpec = tween(420),
        label = "chat"
    )

    LaunchedEffect(state.messages.size) {
        if (state.messages.isNotEmpty()) listState.animateScrollToItem(state.messages.size - 1)
    }

    Column(Modifier.fillMaxSize().background(BG)) {

        // ── 상단 바
        Row(
            Modifier.fillMaxWidth().padding(start = 22.dp, end = 10.dp, top = 12.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "NEXUS",
                color = TEXT_MAIN,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 4.sp
            )
            Spacer(Modifier.width(10.dp))
            Box(
                Modifier
                    .clip(CircleShape)
                    .clickable { onOpenAccessibility() }
                    .padding(6.dp)
            ) {
                HudDot(on = state.accessibilityOn)
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onClear) {
                Icon(Icons.Filled.Refresh, contentDescription = "대화 지우기", tint = TEXT_DIM, modifier = Modifier.size(20.dp))
            }
            IconButton(onClick = onOpenSettings) {
                Icon(Icons.Filled.Settings, contentDescription = "설정", tint = TEXT_DIM, modifier = Modifier.size(20.dp))
            }
        }

        // ── 가운데 블래키
        Box(
            Modifier
                .fillMaxWidth()
                .weight(charWeight)
        ) {
            BlackyCharacter(onReady = onBlackyReady)
            // WebView가 터치를 먹으므로, 탭은 위에 덮은 투명 레이어에서 받는다.
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) { detectTapGestures { onToggleConv() } }
            )
            if (!state.accessibilityOn) {
                Surface(
                    color = Color(0xCC1A1206),
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, WARN.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 6.dp)
                        .clickable { onOpenAccessibility() }
                ) {
                    Text(
                        "화면 제어 꺼짐 · 눌러서 켜기",
                        color = WARN,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }

        // ── 상태 캡션
        Text(
            state.status,
            color = if (state.conv) MINT else TEXT_DIM,
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 10.dp)
        )

        // ── 대화
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(chatWeight),
            state = listState,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 4.dp)
        ) {
            if (empty) {
                item {
                    Text(
                        "블래키를 눌러 말을 걸어 봐",
                        color = TEXT_DIM.copy(alpha = 0.7f),
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                    )
                }
            }
            items(state.messages, key = { it.id }) { message -> MessageRow(message) }
        }

        // ── 입력 바
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                color = CARD,
                shape = RoundedCornerShape(26.dp),
                border = BorderStroke(1.dp, BORDER),
                modifier = Modifier.weight(1f)
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("NEXUS에게 말하기", color = TEXT_DIM, fontSize = 14.sp) },
                    maxLines = 4,
                    shape = RoundedCornerShape(26.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent,
                        focusedTextColor = TEXT_MAIN,
                        unfocusedTextColor = TEXT_MAIN,
                        cursorColor = ACCENT
                    )
                )
            }
            Spacer(Modifier.width(8.dp))
            CircleButton(
                onClick = onToggleConv,
                active = state.conv,
                content = { tint ->
                    if (state.conv) StopGlyph(tint) else MicGlyph(tint)
                }
            )
            Spacer(Modifier.width(8.dp))
            CircleButton(
                onClick = {
                    val text = input
                    input = ""
                    onSend(text)
                },
                active = false,
                content = { tint -> Icon(Icons.Filled.Send, contentDescription = "전송", tint = tint, modifier = Modifier.size(18.dp)) }
            )
        }
    }
}

@Composable
private fun CircleButton(
    onClick: () -> Unit,
    active: Boolean,
    content: @Composable (Color) -> Unit
) {
    Surface(
        color = if (active) ACCENT.copy(alpha = 0.16f) else CARD,
        shape = CircleShape,
        border = BorderStroke(1.dp, if (active) ACCENT.copy(alpha = 0.6f) else BORDER),
        modifier = Modifier.size(50.dp).clickable { onClick() }
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            content(if (active) ACCENT else TEXT_MAIN)
        }
    }
}

@Composable
private fun MicGlyph(tint: Color) = Canvas(Modifier.size(18.dp)) {
    val w = size.width
    val h = size.height
    val stroke = Stroke(width = w * 0.09f, cap = StrokeCap.Round)
    drawRoundRect(
        color = tint,
        topLeft = Offset(w * 0.36f, h * 0.10f),
        size = androidx.compose.ui.geometry.Size(w * 0.28f, h * 0.44f),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.14f),
        style = stroke
    )
    drawArc(
        color = tint,
        startAngle = 0f,
        sweepAngle = 180f,
        useCenter = false,
        topLeft = Offset(w * 0.22f, h * 0.32f),
        size = androidx.compose.ui.geometry.Size(w * 0.56f, h * 0.42f),
        style = stroke
    )
    drawLine(tint, Offset(w * 0.5f, h * 0.74f), Offset(w * 0.5f, h * 0.92f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
}

@Composable
private fun StopGlyph(tint: Color) = Canvas(Modifier.size(16.dp)) {
    drawRoundRect(
        color = tint,
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.width * 0.18f)
    )
}

@Composable
private fun MessageRow(message: ChatMessage) {
    val mine = message.who == "나"
    val tool = message.who == "도구"
    val notice = message.who == "안내"

    when {
        tool -> Row(
            Modifier.fillMaxWidth().padding(vertical = 1.dp),
            horizontalArrangement = Arrangement.Center
        ) {
            Surface(
                color = CARD_SOFT,
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, BORDER.copy(alpha = 0.7f))
            ) {
                Text(
                    message.text,
                    color = TEXT_DIM,
                    fontSize = 10.5.sp,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }

        notice -> Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center
        ) {
            Surface(
                color = Color(0xFF14100A),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, WARN.copy(alpha = 0.25f)),
                modifier = Modifier.widthIn(max = 460.dp)
            ) {
                Text(
                    message.text,
                    color = WARN.copy(alpha = 0.9f),
                    fontSize = 11.sp,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }

        else -> Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start
        ) {
            Column(
                horizontalAlignment = if (mine) Alignment.End else Alignment.Start,
                modifier = Modifier.widthIn(max = 520.dp)
            ) {
                if (!mine) {
                    Text(
                        "NEXUS",
                        color = ACCENT.copy(alpha = 0.7f),
                        fontSize = 9.5.sp,
                        letterSpacing = 1.5.sp,
                        modifier = Modifier.padding(start = 12.dp, bottom = 3.dp)
                    )
                }
                Surface(
                    color = if (mine) USER_BUBBLE else CARD,
                    shape = if (mine) {
                        RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp)
                    } else {
                        RoundedCornerShape(20.dp, 20.dp, 20.dp, 6.dp)
                    },
                    border = if (mine) null else BorderStroke(1.dp, BORDER)
                ) {
                    Text(
                        message.text,
                        color = TEXT_MAIN,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    )
                }
            }
        }
    }
}

/** 블래키 캐릭터(WebView). 파츠·눈 깜박임·스프링 물리는 clock.html 자산을 그대로 쓴다. */
@Composable
private fun BlackyCharacter(onReady: (WebView?) -> Unit) {
    val context = LocalContext.current
    val web = remember {
        WebView(context).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            settings.javaScriptEnabled = true
            settings.allowFileAccess = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.textZoom = 100
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            webViewClient = WebViewClient()
            loadUrl("file:///android_asset/blacky.html")
        }
    }
    DisposableEffect(Unit) {
        onReady(web)
        onDispose {
            onReady(null)
            runCatching { web.destroy() }
        }
    }
    AndroidView(
        factory = { web },
        modifier = Modifier.fillMaxSize()
    )
}

// ---------------------------------------------------------------- 설정

/** 음성 엔진 칩에 쓰는 표시 이름. */
private fun engineTitle(engine: String): String = when (engine) {
    ENGINE_FISH -> "Fish Audio (무료 · ${FishAudioClient.MODEL})"
    ENGINE_ELEVEN -> "ElevenLabs"
    else -> "기기 기본 TTS"
}

/** v0.2.6 AI 엔진 칩에 쓰는 표시 이름. */
private fun aiEngineTitle(engine: String): String = when (engine) {
    AI_GROQ -> "Groq (초고속)"
    AI_NVIDIA -> "NVIDIA NIM (무료)"
    AI_OPENROUTER -> "OpenRouter (무료)"
    else -> "Gemini"
}

@Composable
private fun EngineChip(text: String, picked: Boolean, onClick: () -> Unit) {
    Surface(
        color = if (picked) ACCENT.copy(alpha = 0.14f) else CARD_SOFT,
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, if (picked) ACCENT.copy(alpha = 0.6f) else BORDER),
        modifier = Modifier.clickable { onClick() }
    ) {
        Text(
            text,
            color = if (picked) ACCENT else TEXT_DIM,
            fontSize = 11.5.sp,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        color = TEXT_DIM,
        fontSize = 10.sp,
        letterSpacing = 1.6.sp,
        modifier = Modifier.padding(start = 4.dp, top = 6.dp)
    )
}

@Composable
private fun GlassCard(content: @Composable () -> Unit) {
    Surface(
        color = CARD,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, BORDER),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            content()
        }
    }
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = TEXT_MAIN,
    unfocusedTextColor = TEXT_MAIN,
    focusedContainerColor = CARD_SOFT,
    unfocusedContainerColor = CARD_SOFT,
    focusedBorderColor = ACCENT.copy(alpha = 0.5f),
    unfocusedBorderColor = BORDER,
    cursorColor = ACCENT,
    focusedLabelColor = ACCENT,
    unfocusedLabelColor = TEXT_DIM
)

@Composable
private fun SettingsSheet(
    state: UiState,
    onGeminiKey: (String) -> Unit,
    onAiEngine: (String) -> Unit,
    onGroqKey: (String) -> Unit,
    onGroqModel: (String) -> Unit,
    onNvidiaKey: (String) -> Unit,
    onNvidiaModel: (String) -> Unit,
    onOpenRouterKey: (String) -> Unit,
    onOpenRouterModel: (String) -> Unit,
    onElevenKey: (String) -> Unit,
    onVoiceId: (String) -> Unit,
    onFishKey: (String) -> Unit,
    onFishVoiceId: (String) -> Unit,
    onEngine: (String) -> Unit,
    onPersona: (String) -> Unit,
    onTestVoice: () -> Unit,
    onTestFish: () -> Unit,
    onLoadVoices: () -> Unit,
    onPickVoice: (ElevenLabsClient.Voice) -> Unit,
    onOpenAccessibility: () -> Unit,
    onClose: () -> Unit
) {
    Column(
        Modifier.fillMaxSize().background(BG).verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "닫기", tint = TEXT_MAIN)
            }
            Text("설정", color = TEXT_MAIN, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        }

        SectionLabel("AI 엔진")
        GlassCard {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                EngineChip("Gemini", state.aiEngine == AI_GEMINI) { onAiEngine(AI_GEMINI) }
                EngineChip("Groq (초고속)", state.aiEngine == AI_GROQ) { onAiEngine(AI_GROQ) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                EngineChip("NVIDIA (무료)", state.aiEngine == AI_NVIDIA) { onAiEngine(AI_NVIDIA) }
                EngineChip("OpenRouter (무료)", state.aiEngine == AI_OPENROUTER) { onAiEngine(AI_OPENROUTER) }
            }
            Text(
                "지금 쓰는 AI 엔진: ${aiEngineTitle(state.aiEngine)}",
                color = ACCENT.copy(alpha = 0.85f),
                fontSize = 11.sp
            )
            OutlinedTextField(
                value = state.groqKey,
                onValueChange = onGroqKey,
                label = { Text("Groq API 키") },
                placeholder = { Text("gsk_...", color = TEXT_DIM, fontSize = 12.sp) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = fieldColors()
            )
            OutlinedTextField(
                value = state.groqModel,
                onValueChange = onGroqModel,
                label = { Text("Groq 모델") },
                placeholder = { Text(GroqClient.DEFAULT_MODEL, color = TEXT_DIM, fontSize = 12.sp) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = fieldColors()
            )
            Text(
                "기본 모델 ${GroqClient.DEFAULT_MODEL} — Groq 무료 티어 대표 초고속 모델(30 RPM, 1,000 RPD, 8K TPM). " +
                    "404/429가 나면 qwen/qwen3.8-27b → openai/gpt-oss-120b 순으로 자동 폴백해. " +
                    "Groq API 키를 처음 넣으면 엔진이 Groq으로 자동 선택돼.",
                color = TEXT_DIM,
                fontSize = 11.sp
            )
            OutlinedTextField(
                value = state.nvidiaKey,
                onValueChange = onNvidiaKey,
                label = { Text("NVIDIA NIM API 키") },
                placeholder = { Text("nvapi-...", color = TEXT_DIM, fontSize = 12.sp) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = fieldColors()
            )
            OutlinedTextField(
                value = state.nvidiaModel,
                onValueChange = onNvidiaModel,
                label = { Text("NVIDIA 모델") },
                placeholder = { Text(NvidiaClient.DEFAULT_MODEL, color = TEXT_DIM, fontSize = 12.sp) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = fieldColors()
            )
            Text(
                "기본 모델 ${NvidiaClient.DEFAULT_MODEL} — NVIDIA NIM 무료 티어(분당 40회 안팎), 도구 호출(9종)까지 그대로 돌아. " +
                    "404/429/500/503이 나면 ${NvidiaClient.FALLBACK_MODELS.drop(1).joinToString(" → ")} 순으로 자동 폴백해. " +
                    "키(nvapi-...)를 처음 넣으면 엔진이 NVIDIA로 자동 선택돼.",
                color = TEXT_DIM,
                fontSize = 11.sp
            )
            OutlinedTextField(
                value = state.openrouterKey,
                onValueChange = onOpenRouterKey,
                label = { Text("OpenRouter API 키") },
                placeholder = { Text("sk-or-v1-...", color = TEXT_DIM, fontSize = 12.sp) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = fieldColors()
            )
            OutlinedTextField(
                value = state.openrouterModel,
                onValueChange = onOpenRouterModel,
                label = { Text("OpenRouter 모델") },
                placeholder = { Text(OpenRouterClient.DEFAULT_MODEL, color = TEXT_DIM, fontSize = 12.sp) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = fieldColors()
            )
            Text(
                "기본 모델 ${OpenRouterClient.DEFAULT_MODEL} — OpenRouter 무료 모델은 분당 20회·하루 50회까지(10달러 이상 충전하면 1,000회). " +
                    "404/429/503이 나면 ${OpenRouterClient.FALLBACK_MODELS.drop(1).joinToString(" → ")} 순으로 자동 폴백해. " +
                    "키(sk-or-v1-...)를 처음 넣으면 엔진이 OpenRouter로 자동 선택돼.",
                color = TEXT_DIM,
                fontSize = 11.sp
            )
        }

        SectionLabel("모델 연결")
        GlassCard {
            OutlinedTextField(
                value = state.geminiKey,
                onValueChange = onGeminiKey,
                label = { Text("Gemini API 키") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = fieldColors()
            )
            OutlinedTextField(
                value = state.elevenKey,
                onValueChange = onElevenKey,
                label = { Text("ElevenLabs API 키") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = fieldColors()
            )
        }

        SectionLabel("목소리")
        GlassCard {
            Text("음성 엔진", color = TEXT_MAIN, fontSize = 12.5.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                EngineChip("Fish Audio (무료)", state.engine == ENGINE_FISH) { onEngine(ENGINE_FISH) }
                EngineChip("ElevenLabs", state.engine == ENGINE_ELEVEN) { onEngine(ENGINE_ELEVEN) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                EngineChip("기기 기본 TTS", state.engine == ENGINE_ANDROID) { onEngine(ENGINE_ANDROID) }
            }
            Text(
                "지금 쓰는 엔진: ${engineTitle(state.engine)}",
                color = ACCENT.copy(alpha = 0.85f),
                fontSize = 11.sp
            )

            OutlinedTextField(
                value = state.fishKey,
                onValueChange = onFishKey,
                label = { Text("Fish Audio API 키") },
                placeholder = { Text("fish_...", color = TEXT_DIM, fontSize = 12.sp) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = fieldColors()
            )
            OutlinedTextField(
                value = state.fishVoiceId,
                onValueChange = onFishVoiceId,
                label = { Text("Fish Audio 목소리 ID (reference_id)") },
                placeholder = { Text("비우면 기본 목소리", color = TEXT_DIM, fontSize = 12.sp) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = fieldColors()
            )
            Text(
                "무료 모델 ${FishAudioClient.MODEL} — 비용 0원(개발자 무료 티어)이고 한국어를 그대로 읽어. " +
                    "목소리 ID는 fish.audio에서 보이스를 열어 주소의 ID를 복사해 붙여넣으면 돼. " +
                    "키를 넣으면 Fish Audio가 자동으로 우선 엔진이 돼.",
                color = TEXT_DIM,
                fontSize = 11.sp
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PillButton(text = "Fish Audio 테스트", onClick = onTestFish, enabled = true)
                PillButton(text = "음성 테스트", onClick = onTestVoice, enabled = true)
            }

            OutlinedTextField(
                value = state.voiceId,
                onValueChange = onVoiceId,
                label = { Text("ElevenLabs Voice ID") },
                placeholder = { Text(ElevenLabsClient.DEFAULT_VOICE_ID, color = TEXT_DIM, fontSize = 12.sp) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = fieldColors()
            )
            Text(
                "ElevenLabs 기본값 ${ElevenLabsClient.DEFAULT_VOICE_ID} (Rachel). 공유 보이스가 402로 막히면 쓸 수 있는 보이스로 자동 전환해.",
                color = TEXT_DIM,
                fontSize = 11.sp
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PillButton(
                    text = if (state.voiceLoading) "불러오는 중…" else "허용 보이스 불러오기",
                    onClick = onLoadVoices,
                    enabled = !state.voiceLoading
                )
            }
            if (state.voiceNote.isNotBlank()) {
                Text(state.voiceNote, color = WARN.copy(alpha = 0.9f), fontSize = 11.sp)
            }
            if (state.ttsNote.isNotBlank()) {
                Text(state.ttsNote, color = TEXT_DIM, fontSize = 10.5.sp)
            }
            for (voice in state.voices) {
                val picked = voice.id == state.voiceId
                Surface(
                    color = if (picked) USER_BUBBLE else CARD_SOFT,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, if (picked) ACCENT.copy(alpha = 0.45f) else BORDER),
                    modifier = Modifier.fillMaxWidth().clickable { onPickVoice(voice) }
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (picked) "${voice.name} · 사용 중" else voice.name,
                                color = if (picked) ACCENT else TEXT_MAIN,
                                fontSize = 13.sp
                            )
                            Text(
                                listOfNotNull(
                                    voice.category.ifBlank { null },
                                    voice.labels.ifBlank { null },
                                    voice.id
                                ).joinToString(" · "),
                                color = TEXT_DIM,
                                fontSize = 10.sp
                            )
                        }
                    }
                }
            }
        }

        SectionLabel("성격")
        GlassCard {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((name, text) in PERSONA_PRESETS) {
                    val picked = state.persona == text
                    Surface(
                        color = if (picked) ACCENT.copy(alpha = 0.14f) else CARD_SOFT,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, if (picked) ACCENT.copy(alpha = 0.6f) else BORDER),
                        modifier = Modifier.clickable { onPersona(text) }
                    ) {
                        Text(
                            name,
                            color = if (picked) ACCENT else TEXT_DIM,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                        )
                    }
                }
            }
            OutlinedTextField(
                value = state.persona,
                onValueChange = onPersona,
                label = { Text("성격 지시 (직접 입력)") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 3,
                shape = RoundedCornerShape(14.dp),
                colors = fieldColors()
            )
        }

        SectionLabel("권한")
        GlassCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                HudDot(on = state.accessibilityOn)
                Spacer(Modifier.width(8.dp))
                Text(
                    if (state.accessibilityOn) "화면 제어 켜짐" else "화면 제어 꺼짐",
                    color = if (state.accessibilityOn) MINT else WARN,
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f)
                )
                PillButton(text = "접근성 설정", onClick = onOpenAccessibility, enabled = true)
            }
            Text(
                "키는 이 기기의 비공개 저장소에만 있고 소스나 저장소에는 들어가지 않아. APK는 혼자 쓰는 용도로만 써.",
                color = TEXT_DIM,
                fontSize = 10.5.sp
            )
        }

        Spacer(Modifier.height(16.dp))
        Text(
            "NEXUS AI · v0.2.6",
            color = TEXT_DIM.copy(alpha = 0.6f),
            fontSize = 10.sp,
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun PillButton(text: String, onClick: () -> Unit, enabled: Boolean) {
    Surface(
        color = if (enabled) ACCENT.copy(alpha = 0.12f) else CARD_SOFT,
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, if (enabled) ACCENT.copy(alpha = 0.5f) else BORDER),
        modifier = Modifier.then(if (enabled) Modifier.clickable { onClick() } else Modifier)
    ) {
        Text(
            text,
            color = if (enabled) ACCENT else TEXT_DIM,
            fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
        )
    }
}
