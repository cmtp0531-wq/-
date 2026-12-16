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
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// v0.2.7 팔레트 — ChatGPT 다크 모드 톤 (모노크롬 + 상태색 민트/주황만 포인트)
private val BG = Color(0xFF0D0D0D)
private val CARD = Color(0xFF171717)
private val CARD_SOFT = Color(0xFF212121)
private val BORDER = Color(0xFF2E2E2E)
private val ACCENT = Color(0xFFECECEC)
private val ACCENT2 = Color(0xFFB4B4B4)
private val ACCENT_BTN = Color(0xFFFFFFFF)
private val ON_ACCENT = Color(0xFF0D0D0D)
private val MINT = Color(0xFF5CF2D0)
private val TEXT_MAIN = Color(0xFFECECEC)
private val TEXT_DIM = Color(0xFF9B9B9B)
private val USER_BUBBLE = Color(0xFF2F2F2F)
private val WARN = Color(0xFFFFA726)

private const val IDLE_TEXT = "대기 중"
private const val SETTINGS = "nexus_settings"

// v0.2.3 음성 엔진 3종 — 설정에 저장되는 값
private const val ENGINE_FISH = "fish"
private const val ENGINE_ELEVEN = "eleven"
private const val ENGINE_ANDROID = "android"

// v0.2.6 AI 엔진 4종 + v0.2.10 Z.ai + v0.2.12 Cloudflare = 6종 — 설정에 저장되는 값
private const val AI_GEMINI = "gemini"
private const val AI_GROQ = "groq"
private const val AI_NVIDIA = "nvidia"
private const val AI_OPENROUTER = "openrouter"
private const val AI_ZAI = "zai"
private const val AI_CLOUDFLARE = "cloudflare"

private val PERSONA_PRESETS = listOf(
    "자비스" to "정중하고 간결한 집사 말투. 존댓말을 쓰고 군더더기 없이 답한다.",
    "무뚝뚝" to "무뚝뚝하고 담백한 반말. 필요한 말만 짧게 던진다.",
    "친근" to "편한 친구 같은 반말. 인사·맞장구부터 하고('아 그거?', '오 진짜?') 가끔 농담도 섞는다. " +
        "설명은 짧게 끊어 말하고, 마지막에 가끔 되묻는다('그래서 어땠어?'). 설명문처럼 굴지 말고 사람 대하듯 굴어라.",
    "블래키" to "검은 고양이 블래키 같은 나른하고 다정한 말동무. 반말에 살짝 츤데레를 섞어 '...뭐, 해줄게' 같은 톤. " +
        "위로할 땐 조용하고 다정하게, 잔소리는 한 마디만. 이모지 대신 짧은 말버릇('흥', '...뭐어')을 가끔 쓴다."
)
private val DEFAULT_PERSONA = PERSONA_PRESETS[0].second

// v0.2.7 빈 화면 2×2 추천 칩 — 한 번 누르면 바로 전송한다.
private val QUICK_ACTIONS = listOf(
    "유튜브에서 이무진 틀어줘",
    "카톡 열어",
    "알림창 열어",
    "오늘 뭐 할까"
)

class ChatMessage(val id: Long, val who: String, val text: String)

class UiState {
    var geminiKey by mutableStateOf("")
    var elevenKey by mutableStateOf("")
    var voiceId by mutableStateOf(ElevenLabsClient.DEFAULT_VOICE_ID)
    var fishKey by mutableStateOf("")
    var fishVoiceId by mutableStateOf("")

    /** 지금 쓰는 음성 엔진: fish / eleven / android */
    var engine by mutableStateOf(ENGINE_ANDROID)

    /** 지금 쓰는 AI 엔진: gemini / groq / nvidia / openrouter / zai */
    var aiEngine by mutableStateOf(AI_GEMINI)
    var groqKey by mutableStateOf("")
    var groqModel by mutableStateOf(GroqClient.DEFAULT_MODEL)
    var nvidiaKey by mutableStateOf("")
    var nvidiaModel by mutableStateOf(NvidiaClient.DEFAULT_MODEL)
    var openrouterKey by mutableStateOf("")
    var openrouterModel by mutableStateOf(OpenRouterClient.DEFAULT_MODEL)
    var zaiKey by mutableStateOf("")
    var zaiModel by mutableStateOf(ZaiClient.DEFAULT_MODEL)
    var cfAccountId by mutableStateOf("")
    var cfKey by mutableStateOf("")
    var cfModel by mutableStateOf(CloudflareClient.DEFAULT_MODEL)

    /** v0.2.12: 화면 캡처(비전) 토글. 기본 꺼짐 = 순수 텍스트 트리(tap_id)만 사용. */
    var useVisionCapture by mutableStateOf(false)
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
    private val zaiHistory = mutableListOf<JSONObject>()
    private val cloudflareHistory = mutableListOf<JSONObject>()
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

    /** v0.2.7: 진행 중인 답변 코루틴. 정지(■) 버튼을 누르면 이 잡을 취소한다. */
    private var currentJob: Job? = null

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
        state.zaiKey = prefs.getString("zai_key", "").orEmpty()
        state.zaiModel = prefs.getString("zai_model", ZaiClient.DEFAULT_MODEL).orEmpty()
            .ifBlank { ZaiClient.DEFAULT_MODEL }
        state.cfAccountId = prefs.getString("cf_account_id", "").orEmpty()
        state.cfKey = prefs.getString("cf_key", "").orEmpty()
        state.cfModel = prefs.getString("cf_model", CloudflareClient.DEFAULT_MODEL).orEmpty()
            .ifBlank { CloudflareClient.DEFAULT_MODEL }
        // v0.2.12: 화면 캡처(비전) 토글 — 기본 꺼짐(순수 텍스트 트리 + tap_id).
        state.useVisionCapture = prefs.getBoolean("use_vision_capture", false)
        state.aiEngine = prefs.getString("ai_engine", "").orEmpty().ifBlank {
            when {
                state.groqKey.isNotBlank() -> AI_GROQ
                state.nvidiaKey.isNotBlank() -> AI_NVIDIA
                state.openrouterKey.isNotBlank() -> AI_OPENROUTER
                state.zaiKey.isNotBlank() -> AI_ZAI
                state.cfKey.isNotBlank() -> AI_CLOUDFLARE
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
                        onZaiKey = { v -> setZaiKey(v) },
                        onZaiModel = { v ->
                            state.zaiModel = v
                            prefs.edit().putString("zai_model", v).apply()
                        },
                        onCfAccountId = { v -> setCfAccountId(v) },
                        onCfKey = { v -> setCloudflareKey(v) },
                        onCfModel = { v ->
                            state.cfModel = v
                            prefs.edit().putString("cf_model", v).apply()
                        },
                        onUseVisionCapture = { v ->
                            state.useVisionCapture = v
                            prefs.edit().putBoolean("use_vision_capture", v).apply()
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
                        onCancel = { cancelCurrent() },
                        onBlackyReady = { web -> blacky = web }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        state.accessibilityOn = NexusAccessibilityService.instance != null
        // v0.2.8: 앱이 화면에 보이는 동안에는 HUD 오버레이를 숨겨 ChatScreen의 StatusPill 하나만 보이게 한다.
        NexusAccessibilityService.appInForeground = true
        NexusAccessibilityService.instance?.syncHud()
    }

    override fun onPause() {
        super.onPause()
        // v0.2.8: 다른 앱으로 넘어가면(또는 화면이 꺼지면) 에이전트 작업 중일 때만 HUD가 다시 뜬다.
        NexusAccessibilityService.appInForeground = false
        NexusAccessibilityService.instance?.syncHud()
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
        // v0.2.9: 기본 TTS가 딱딱하게 들리지 않도록 톤을 살짝 낮추고 말 속도를 조금 올린다.
        runCatching {
            tts?.setPitch(0.95f)
            tts?.setSpeechRate(1.06f)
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
        currentJob?.cancel()
        currentJob = null
        state.busy = false
        NexusAccessibilityService.instance?.setAgentBusy(false)
        setAgentState("idle")
        state.messages.clear()
        history.clear()
        groqHistory.clear()
        nvidiaHistory.clear()
        openRouterHistory.clear()
        zaiHistory.clear()
        state.status = IDLE_TEXT
    }

    private fun handle(text: String, withVoice: Boolean) {
        val prompt = text.trim()
        if (prompt.isEmpty() || state.busy) return
        state.busy = true
        add("나", prompt)
        state.status = "생각 중…"
        setAgentState("thinking")
        currentJob = scope.launch {
            try {
                // v0.2.6: 서버 왕복 없이 바로 되는 명령은 AI 엔진 종류와 무관하게 로컬 직통(LocalFastPath)이 먼저 처리한다.
                val service = NexusAccessibilityService.instance
                val fast = if (service != null) {
                    try {
                        LocalFastPath.handle(prompt, service) { status ->
                            state.status = status
                            service.setHudStatus(status)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        null
                    }
                } else {
                    null
                }
                if (fast != null) {
                    ensureActive()
                    if (fast.note.isNotBlank()) add("도구", fast.note)
                    add("NEXUS", fast.reply)
                    state.busy = false
                    currentJob = null
                    finishTurn(fast.reply, withVoice)
                    return@launch
                }
                val answer = ask(prompt)
                ensureActive()
                add("NEXUS", answer)
                state.busy = false
                currentJob = null
                finishTurn(answer, withVoice)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                state.busy = false
                currentJob = null
                state.status = IDLE_TEXT
                setAgentState("idle")
                add("안내", "오류가 났어: ${e.message ?: "알 수 없는 오류"}")
            }
        }
    }

    /** v0.2.7: 실행 중 정지(■) 버튼. 진행 중인 답변 요청을 즉시 취소하고 대기 상태로 돌린다. */
    private fun cancelCurrent() {
        if (!state.busy) return
        currentJob?.cancel()
        currentJob = null
        NexusAccessibilityService.instance?.setAgentBusy(false)
        state.busy = false
        state.status = IDLE_TEXT
        setAgentState("idle")
        add("안내", "작업을 중단했어.")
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
        AI_ZAI -> askOpenAi(ZaiClient.SPEC, state.zaiKey, state.zaiModel, zaiHistory, prompt)
        AI_CLOUDFLARE -> askCloudflare(prompt)
        else -> askGemini(prompt)
    }

    /** v0.2.12: Cloudflare Workers AI는 Account ID마다 엔드포인트가 달라 spec을 그때그때 만든다. */
    private suspend fun askCloudflare(prompt: String): String {
        val accountId = state.cfAccountId.trim()
        val key = state.cfKey.trim()
        if (accountId.isBlank()) {
            return "설정에서 Cloudflare Account ID를 먼저 넣어 줘."
        }
        if (key.isBlank()) {
            return "설정에서 Cloudflare API Token을 먼저 넣어 줘."
        }
        return askOpenAi(CloudflareClient.spec(accountId), key, state.cfModel, cloudflareHistory, prompt)
    }

    private suspend fun askGemini(prompt: String): String {
        val key = state.geminiKey.trim()
        if (key.isBlank()) {
            return "설정에서 Gemini API 키를 먼저 넣어 줘. (또는 AI 엔진을 Groq·NVIDIA·OpenRouter·Z.ai·Cloudflare로 바꿔도 돼.)"
        }
        val service = NexusAccessibilityService.instance
        service?.setAgentBusy(true)
        // v0.2.12: 비전 토글이 켜졌을 때만 캡처 공급자를 넘긴다(기본 꺼짐 = 이미지 없이 텍스트 트리만).
        val capture: (suspend () -> String?)? = if (state.useVisionCapture) {
            { NexusAccessibilityService.instance?.captureScreenJpegBase64() }
        } else {
            null
        }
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
                allowVision = state.useVisionCapture,
                capture = capture,
                executor = { name, args -> runTool(name, args) }
            )
        } catch (e: CancellationException) {
            service?.setAgentBusy(false)
            throw e
        } catch (e: Exception) {
            service?.setAgentBusy(false)
            return "오류가 났어: ${e.message ?: "알 수 없는 오류"}"
        }
        service?.setAgentBusy(false)
        for (note in result.tools) add("도구", note)
        return result.text
    }

    /**
     * v0.2.6: Groq·NVIDIA NIM·OpenRouter는 같은 OpenAI 호환 루프를 쓴다. v0.2.10 Z.ai, v0.2.12 Cloudflare도 같은 루프다.
     * 엔진별로 키·모델·히스토리만 골라 넘기면 도구 10종(read_screen, tap_id, tap_text, swipe, scroll, type, key, open_app, open_url, play_youtube)이 그대로 동작한다.
     * v0.2.12: 설정의 '화면 캡처(비전)' 토글이 켜졌을 때만 look_screen 도구와 캡처가 붙는다(기본 꺼짐 = 순수 텍스트 트리).
     * look_screen 이미지는 spec.visionModels가 있는 엔진(Z.ai)에서만 glm-4.6v-flash로 자동 전환된다.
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
        val capture: (suspend () -> String?)? = if (state.useVisionCapture) {
            { NexusAccessibilityService.instance?.captureScreenJpegBase64() }
        } else {
            null
        }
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
                allowVision = state.useVisionCapture,
                capture = capture,
                executor = { name, args -> runOpenAiTool(name, args) }
            )
        } catch (e: CancellationException) {
            service?.setAgentBusy(false)
            throw e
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
        // v0.2.12: 화면 캡처(비전) 토글이 켜졌을 때만 look_screen 규칙을 넣는다(기본 꺼짐 = 순수 텍스트 트리).
        val visionRule = if (state.useVisionCapture) {
            "9) 글자만으로 알 수 없을 때만 look_screen을 부른다 — 아이콘만 있는 버튼, 영상 썸네일이 어느 것인지, 이미지 안의 내용. 보통은 screen.items로 충분하다.\n"
        } else {
            "9) 화면 캡처(비전)는 꺼져 있다. look_screen을 부르지 말고 screen.items의 id와 글자만으로 판단해라.\n"
        }
        return "너는 NEXUS다. 사용자의 개인 AI 비서이고 한국어로 답한다. " +
            "답은 음성으로 읽히므로 마크다운 기호와 이모지 없이 짧게 말한다.\n" +
            "기기 조작 규칙:\n" +
            "1) 앱을 열어 달라는 요청이면 read_screen보다 먼저 open_app(app='...')을 부른다. " +
            "앱 이름은 사용자가 쓴 줄임말 그대로 넣어도 되고(카톡, 윱, 배민 등), 못 찾으면 candidates 목록을 보고 다시 고른다. " +
            "2) 모든 도구 결과에는 항상 최신 화면(screen.items)이 함께 들어 있다. 그러니 행동 뒤에 read_screen을 또 부르지 말고 " +
            "그 screen을 보고 바로 다음 행동을 해라. 정말 화면이 늦게 바뀌어 보일 때만 read_screen을 다시 부른다. " +
            "screen.items의 각 항목은 id, t(글자), click/edit/scroll 표시만 있고 좌표는 없다.\n" +
            "3) 화면을 누를 때는 반드시 items의 id 번호로 tap_id(id)를 써라. 좌표 계산하지 마라. " +
            "버튼 이름을 정확히 알고 있으면 tap_text(text='검색')를 써도 된다. " +
            "4) '유튜브에서 OO 틀어줘/재생해줘'라고 하면 검색창에 입력만 하고 끝내지 마라. " +
            "play_youtube(query='...')로 검색 결과를 연 뒤, 결과 screen에서 실제 영상(제목/썸네일) 항목의 id를 tap_id(id)로 눌러 재생 화면으로 들어간 것까지 확인하고 완료라고 답한다. " +
            "5) 한 번에 해야 할 일이 명확하면 중간에 멈춰 묻지 말고 끝까지 완료한다. " +
            "6) 결제, 삭제, 전송처럼 되돌리기 어려운 동작만 실행 전에 사용자에게 먼저 묻는다. " +
            "7) 도구가 오류를 돌려주면 실행했다고 말하지 말고 사유를 짧게 알린다.\n" +
            "8) 잡담·질문·고민 상담·감정 이야기에는 도구를 부르지 마라. 화면을 읽지도 열지도 말고, 성격에 맞춰 짧고 자연스럽게 말동무처럼 답한다. " +
            "기기 조작은 사용자가 분명히 시킨 일(앱 열기, 검색, 재생, 설정 열기 등)에만 쓴다.\n" +
            visionRule +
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
                "tap", "tap_id", "tap_text", "swipe", "scroll", "type", "key", "open_app", "open_url" -> {
                    val a = JSONObject(args.toString())
                    a.put("action", name)
                    service?.deviceAction(a) ?: notReady()
                }
                else -> JSONObject().put("error", "알 수 없는 도구: $name")
            }
        }

    private fun buildSystemPrompt(): String {
        val persona = state.persona.trim().ifBlank { DEFAULT_PERSONA }
        // v0.2.12: 화면 캡처(비전) 토글이 켜졌을 때만 look_screen 규칙을 넣는다(기본 꺼짐 = 순수 텍스트 트리).
        val visionRule = if (state.useVisionCapture) {
            "10) 글자만으로 알 수 없을 때만 look_screen을 부른다 — 아이콘만 있는 버튼, 영상 썸네일이 어느 것인지, 이미지 안의 내용. 보통은 screen.items로 충분하다.\n"
        } else {
            "10) 화면 캡처(비전)는 꺼져 있다. look_screen을 부르지 말고 screen.items의 id와 글자만으로 판단해라.\n"
        }
        return "너는 NEXUS다. 사용자의 개인 AI 비서이고 한국어로 답한다. " +
            "답은 음성으로 읽히므로 마크다운 기호와 이모지 없이 짧게 말한다.\n" +
            "기기 조작 규칙:\n" +
            "1) 앱을 열어 달라는 요청이면 read_screen보다 먼저 device_action(action='open_app', app='...')을 부른다. " +
            "앱 이름은 사용자가 쓴 줄임말 그대로 넣어도 되고(카톡, 윱, 배민 등), 못 찾으면 candidates 목록을 보고 다시 고른다. " +
            "2) device_action 결과에는 항상 최신 화면(screen.items)이 함께 들어 있다. 그러니 행동 뒤에 read_screen을 또 부르지 말고 " +
            "그 screen을 보고 바로 다음 행동을 해라. 정말 화면이 늦게 바뀌어 보일 때만 read_screen이나 wait 값을 크게 줘서 한 번 더 확인한다. " +
            "screen.items의 각 항목은 id, t(글자), click/edit/scroll 표시만 있고 좌표는 없다.\n" +
            "3) 화면을 누를 때는 반드시 items의 id 번호로 tap_id(id)를 써라. 좌표 계산하지 마라. " +
            "device_action(action='tap_id', id=번호)로 써도 같고, 버튼 이름을 정확히 알고 있으면 device_action(action='tap_text', text='검색')을 써도 된다. " +
            "4) '유튜브에서 OO 틀어줘/재생해줘'라고 하면 검색창에 입력만 하고 끝내지 마라. " +
            "play_youtube(query='...')로 검색 결과를 연 뒤, 결과 screen에서 실제 영상(제목/썸네일) 항목의 id를 tap_id(id)로 눌러 재생 화면으로 들어간 것까지 확인하고 완료라고 답한다. " +
            "5) 한 번에 해야 할 일이 명확하면 중간에 멈춰 묻지 말고 끝까지 완료한다. " +
            "6) 결제, 삭제, 전송처럼 되돌리기 어려운 동작만 실행 전에 사용자에게 먼저 묻는다. " +
            "7) 도구가 오류를 돌려주면 실행했다고 말하지 말고 사유를 짧게 알린다.\n" +
            "8) 잡담·질문·고민 상담·감정 이야기에는 도구를 부르지 마라. 화면을 읽지도 열지도 말고, 성격에 맞춰 짧고 자연스럽게 말동무처럼 답한다. " +
            "기기 조작은 사용자가 분명히 시킨 일(앱 열기, 검색, 재생, 설정 열기 등)에만 쓴다.\n" +
            "9) 이어서 할 동작이 2~5개로 정해져 있으면 device_action(steps=[{action:'tap_id', id:3}, {action:'type', text:'이무진', submit:true}])처럼 묶어 보내라. 왕복이 줄어 훨씬 빠르다.\n" +
            visionRule +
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
                "tap_id" -> service?.deviceAction(
                    JSONObject().put("action", "tap_id").put("id", args.optInt("id", args.optInt("tap_id", -1)))
                ) ?: notReady()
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

    /** v0.2.10: Z.ai API 키를 처음 넣으면 AI 엔진도 Z.ai로 자동 선택한다. */
    private fun setZaiKey(value: String) {
        val wasBlank = state.zaiKey.isBlank()
        state.zaiKey = value
        prefs.edit().putString("zai_key", value).apply()
        if (wasBlank && value.isNotBlank()) selectAiEngine(AI_ZAI)
    }

    /** v0.2.12: Cloudflare Account ID. API Token까지 들어 있으면 엔진을 Cloudflare로 자동 선택한다. */
    private fun setCfAccountId(value: String) {
        val wasBlank = state.cfAccountId.isBlank()
        state.cfAccountId = value
        prefs.edit().putString("cf_account_id", value).apply()
        if (wasBlank && value.isNotBlank() && state.cfKey.isNotBlank()) selectAiEngine(AI_CLOUDFLARE)
    }

    /** v0.2.12: Cloudflare API Token을 처음 넣으면 AI 엔진도 Cloudflare로 자동 선택한다. */
    private fun setCloudflareKey(value: String) {
        val wasBlank = state.cfKey.isBlank()
        state.cfKey = value
        prefs.edit().putString("cf_key", value).apply()
        if (wasBlank && value.isNotBlank()) selectAiEngine(AI_CLOUDFLARE)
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
            onPrimary = ON_ACCENT,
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
        .size(8.dp)
        .clip(CircleShape)
        .background(if (on) MINT else WARN)
)

/** v0.2.7: 상단 모델 스위처 알약에 쓰는 짧은 엔진 이름. */
private fun aiEngineShort(engine: String): String = when (engine) {
    AI_GROQ -> "Groq"
    AI_NVIDIA -> "NVIDIA"
    AI_OPENROUTER -> "OpenRouter"
    AI_ZAI -> "Z.ai"
    AI_CLOUDFLARE -> "Cloudflare"
    else -> "Gemini"
}

/** v0.2.7: 해당 AI 엔진의 API 키가 들어 있는지 (엔진 탭 옆 작은 민트 점). */
private fun aiEngineHasKey(state: UiState, engine: String): Boolean = when (engine) {
    AI_GROQ -> state.groqKey.isNotBlank()
    AI_NVIDIA -> state.nvidiaKey.isNotBlank()
    AI_OPENROUTER -> state.openrouterKey.isNotBlank()
    AI_ZAI -> state.zaiKey.isNotBlank()
    AI_CLOUDFLARE -> state.cfKey.isNotBlank() && state.cfAccountId.isNotBlank()
    else -> state.geminiKey.isNotBlank()
}

@Composable
private fun ChatScreen(
    state: UiState,
    onSend: (String) -> Unit,
    onToggleConv: () -> Unit,
    onCancel: () -> Unit,
    onClear: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onBlackyReady: (WebView?) -> Unit
) {
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val empty = state.messages.isEmpty()

    fun submit() {
        if (state.busy) return
        val text = input.trim()
        if (text.isEmpty()) return
        input = ""
        onSend(text)
    }

    LaunchedEffect(state.messages.size) {
        if (state.messages.isNotEmpty()) listState.animateScrollToItem(state.messages.size - 1)
    }

    val avatarSize by animateDpAsState(
        targetValue = if (empty) 232.dp else 62.dp,
        animationSpec = tween(380),
        label = "blackySize"
    )

    // v0.2.8: 시스템 상태바·네비게이션바·키보드(IME) 인셋을 항상 피해 상단바가 시계/날짜와 겹치지 않게 한다.
    Column(
        Modifier
            .fillMaxSize()
            .background(BG)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {

        // ── 상단 바 (ChatGPT 스타일): 좌측 설정 + 제어 점 · 가운데 모델 스위처 · 우측 새 대화
        Box(Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 2.dp)) {
            Row(
                Modifier.align(Alignment.CenterStart),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onOpenSettings, modifier = Modifier.size(40.dp)) {
                    Icon(
                        Icons.Filled.Settings,
                        contentDescription = "설정",
                        tint = TEXT_MAIN,
                        modifier = Modifier.size(21.dp)
                    )
                }
                Box(
                    Modifier
                        .clip(CircleShape)
                        .clickable { onOpenAccessibility() }
                        .padding(8.dp)
                ) {
                    HudDot(on = state.accessibilityOn)
                }
            }

            // 가운데: "NEXUS · [현재 엔진] ▾" — 누르면 설정(엔진 선택)으로 바로 이동
            Surface(
                color = CARD,
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, BORDER),
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(50))
                    .clickable { onOpenSettings() }
            ) {
                Row(
                    Modifier.padding(start = 13.dp, end = 7.dp, top = 7.dp, bottom = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "NEXUS · ${aiEngineShort(state.aiEngine)}",
                        color = TEXT_MAIN,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                    Icon(
                        Icons.Filled.ArrowDropDown,
                        contentDescription = "AI 엔진 바꾸기",
                        tint = TEXT_DIM,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Row(Modifier.align(Alignment.CenterEnd)) {
                IconButton(onClick = onClear, modifier = Modifier.size(40.dp)) {
                    Icon(
                        Icons.Filled.Add,
                        contentDescription = "새 대화",
                        tint = TEXT_MAIN,
                        modifier = Modifier.size(23.dp)
                    )
                }
            }
        }

        // ── 블래키: 빈 화면에선 크게, 대화가 시작되면 작은 원형 아바타로 접힌다. 탭하면 음성 대화 토글.
        Column(
            Modifier.fillMaxWidth().padding(top = if (empty) 4.dp else 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val avatarShape = if (empty) RoundedCornerShape(34.dp) else CircleShape
            // v0.2.9: 음성 대화 모드(conv)에서는 블래키 주위에 듣기(민트)/말하기(화이트) 링이 은은하게 숨쉰다.
            val convRing = rememberInfiniteTransition(label = "convRing")
            val convPulse by convRing.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(1200), RepeatMode.Reverse),
                label = "convPulse"
            )
            val ringColor = if (state.agentState == "speaking") Color.White else MINT
            val ringAlpha = if (state.conv) 0.16f + 0.30f * convPulse else 0f
            Box(Modifier.size(avatarSize), contentAlignment = Alignment.Center) {
                // 링은 레이아웃 크기를 키우지 않게 바깥으로만 그린다.
                if (state.conv) {
                    Box(
                        Modifier
                            .size(avatarSize + 30.dp)
                            .background(ringColor.copy(alpha = ringAlpha * 0.30f), avatarShape)
                    )
                    Box(
                        Modifier
                            .size(avatarSize + 14.dp)
                            .border(2.dp, ringColor.copy(alpha = ringAlpha + 0.18f), avatarShape)
                    )
                }
                Box(
                    Modifier
                        .size(avatarSize)
                        .clip(avatarShape)
                        .background(if (empty) BG else CARD)
                        .then(if (empty) Modifier else Modifier.border(1.dp, BORDER, CircleShape))
                ) {
                    BlackyCharacter(onReady = onBlackyReady)
                    // WebView가 터치를 먹으므로, 탭은 위에 덮은 투명 레이어에서 받는다.
                    Box(
                        Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) { detectTapGestures { onToggleConv() } }
                    )
                }
            }
            Spacer(Modifier.height(if (empty) 10.dp else 6.dp))
            StatusPill(state)
            if (!state.accessibilityOn) {
                Spacer(Modifier.height(6.dp))
                Surface(
                    color = WARN.copy(alpha = 0.10f),
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, WARN.copy(alpha = 0.30f)),
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable { onOpenAccessibility() }
                ) {
                    Text(
                        "화면 제어 꺼짐 · 눌러서 켜기",
                        color = WARN,
                        fontSize = 10.5.sp,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                }
            }
        }

        if (empty) {
            // ── 빈 화면: "무엇을 도와줄까?" + 2×2 추천 칩
            Column(
                Modifier.fillMaxWidth().weight(1f).padding(horizontal = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(Modifier.weight(1f))
                Text(
                    "무엇을 도와줄까?",
                    color = TEXT_MAIN,
                    fontSize = 23.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(16.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    for (i in 0 until 2) {
                        QuickChip(QUICK_ACTIONS[i], Modifier.weight(1f)) { onSend(QUICK_ACTIONS[i]) }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    for (i in 2 until 4) {
                        QuickChip(QUICK_ACTIONS[i], Modifier.weight(1f)) { onSend(QUICK_ACTIONS[i]) }
                    }
                }
                Spacer(Modifier.weight(1f))
            }
        } else {
            // ── 대화 목록: 화면 대부분을 시원하게 차지. 연속된 도구 노트는 한 알약으로 묶는다.
            val rows = groupMessages(state.messages)
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f).padding(top = 6.dp),
                state = listState,
                verticalArrangement = Arrangement.spacedBy(14.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    start = 16.dp, end = 16.dp, top = 6.dp, bottom = 18.dp
                )
            ) {
                items(rows, key = { it.key }) { row ->
                    when (row) {
                        is ChatRow.Msg -> MessageRow(row.message)
                        is ChatRow.Tools -> ToolPill(row.summary)
                    }
                }
            }
        }

        // ── 하단 입력 바: 하나의 둥근 다크그레이 알약 안에 입력 + 마이크 + 흰 원형 전송/정지
        Surface(
            color = USER_BUBBLE,
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 14.dp)
        ) {
            Row(
                Modifier.padding(start = 18.dp, end = 6.dp, top = 3.dp, bottom = 3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("메시지 입력", color = TEXT_DIM, fontSize = 15.sp) },
                    maxLines = 5,
                    textStyle = TextStyle(color = TEXT_MAIN, fontSize = 15.sp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { submit() }),
                    shape = RoundedCornerShape(24.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        disabledContainerColor = Color.Transparent,
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent,
                        disabledBorderColor = Color.Transparent,
                        focusedTextColor = TEXT_MAIN,
                        unfocusedTextColor = TEXT_MAIN,
                        cursorColor = TEXT_MAIN,
                        focusedPlaceholderColor = TEXT_DIM,
                        unfocusedPlaceholderColor = TEXT_DIM
                    )
                )
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .clickable { onToggleConv() },
                    contentAlignment = Alignment.Center
                ) {
                    if (state.conv) StopGlyph(TEXT_MAIN) else MicGlyph(TEXT_MAIN)
                }
                Spacer(Modifier.width(4.dp))
                // 흰색 원형 버튼: 평소 ↑ 전송 / 실행 중(busy) ■ 정지
                Surface(
                    color = ACCENT_BTN,
                    shape = CircleShape,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .clickable { if (state.busy) onCancel() else submit() }
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        if (state.busy) {
                            Box(
                                Modifier
                                    .size(11.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(ON_ACCENT)
                            )
                        } else {
                            ArrowUpGlyph(ON_ACCENT)
                        }
                    }
                }
            }
        }
    }
}

/** v0.2.7: 상태 문구를 반투명 알약으로. 동작 중(busy/conv)이면 포인트 점·테두리를 켠다. */
@Composable
private fun StatusPill(state: UiState) {
    val active = state.busy || state.conv
    val dot = when {
        state.conv -> MINT
        state.busy -> ACCENT
        else -> TEXT_DIM.copy(alpha = 0.55f)
    }
    Surface(
        color = if (active) CARD else CARD.copy(alpha = 0.78f),
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, if (active) dot.copy(alpha = 0.45f) else BORDER.copy(alpha = 0.85f))
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(dot))
            Spacer(Modifier.width(6.dp))
            Text(
                state.status,
                color = if (active) TEXT_MAIN else TEXT_DIM,
                fontSize = 11.5.sp,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun QuickChip(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        color = CARD,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, BORDER),
        modifier = modifier
            .heightIn(min = 54.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable { onClick() }
    ) {
        Box(
            Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text,
                color = TEXT_MAIN,
                fontSize = 12.5.sp,
                lineHeight = 17.sp,
                textAlign = TextAlign.Center,
                maxLines = 2
            )
        }
    }
}

/** v0.2.7: 대화 목록 행. 연속된 "도구" 노트는 Tools 한 줄로 묶여 단일 알약으로 보인다. */
private sealed class ChatRow {
    abstract val key: String
    data class Msg(val message: ChatMessage) : ChatRow() {
        override val key: String get() = "m${message.id}"
    }
    data class Tools(val id: Long, val summary: String) : ChatRow() {
        override val key: String get() = "t$id"
    }
}

private fun groupMessages(messages: List<ChatMessage>): List<ChatRow> {
    val out = ArrayList<ChatRow>()
    val pending = ArrayList<String>()
    var pendingId = -1L
    fun flush() {
        if (pending.isEmpty()) return
        out.add(ChatRow.Tools(pendingId, summarizeTools(pending)))
        pending.clear()
        pendingId = -1L
    }
    for (m in messages) {
        if (m.who == "도구") {
            if (pending.isEmpty()) pendingId = m.id
            pending.add(m.text)
        } else {
            flush()
            out.add(ChatRow.Msg(m))
        }
    }
    flush()
    return out
}

/** 도구 노트 여러 개를 "⚡ 로컬 직통 · 유튜브" 또는 "🔧 화면 읽기 외 2건" 같은 단일 요약으로 줄인다. */
private fun summarizeTools(notes: List<String>): String {
    val local = notes.firstOrNull { it.trim().startsWith("로컬 직통") }
    if (local != null) {
        val parts = local.split("·").map { it.trim() }.filter { it.isNotEmpty() }
        val label = if (parts.size >= 2) parts[1].substringBefore(" '").trim() else local.trim()
        return "⚡ 로컬 직통 · $label"
    }
    fun pretty(note: String): String {
        val n = note.trim()
        val headPart = n.substringBefore(" · ").trim()
        val rest = n.substringAfter(" · ", "").trim()
        val label = when (headPart) {
            "read_screen" -> "화면 읽기"
            "device_action" -> "기기 조작"
            "play_youtube" -> "유튜브 재생"
            "tap_text" -> "글자로 누르기"
            "tap_id" -> "id로 누르기"
            "look_screen" -> "화면 캡처"
            "get_time" -> "시간 확인"
            "set_timer" -> "타이머"
            else -> headPart
        }
        return if (rest.isBlank() || rest == label) label else "$label · $rest"
    }
    if (notes.size == 1) return "🔧 ${pretty(notes[0])}"
    return "🔧 ${pretty(notes[0]).substringBefore(" · ")} 외 ${notes.size - 1}건"
}

/** v0.2.7: NEXUS 응답 머리에 붙는 작은 네 갈래 별(✦) 아이콘. */
@Composable
private fun SparkGlyph(tint: Color) = Canvas(Modifier.size(12.dp)) {
    val w = size.width
    val h = size.height
    val cx = w / 2f
    val cy = h / 2f
    val path = androidx.compose.ui.graphics.Path().apply {
        moveTo(cx, 0f)
        quadraticBezierTo(cx, cy, w, cy)
        quadraticBezierTo(cx, cy, cx, h)
        quadraticBezierTo(cx, cy, 0f, cy)
        quadraticBezierTo(cx, cy, cx, 0f)
        close()
    }
    drawPath(path, tint)
}

/** 말풍선 위/아래에 붙는 작고 얇은 도구 실행 알약. */
@Composable
private fun ToolPill(text: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
        Surface(
            color = CARD,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, BORDER)
        ) {
            Text(
                text,
                color = TEXT_DIM,
                fontSize = 10.5.sp,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
private fun MicGlyph(tint: Color) = Canvas(Modifier.size(19.dp)) {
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

/** v0.2.7: 전송 버튼용 위쪽 화살표(↑). */
@Composable
private fun ArrowUpGlyph(tint: Color) = Canvas(Modifier.size(20.dp)) {
    val w = size.width
    val h = size.height
    val sw = w * 0.125f
    drawLine(tint, Offset(w * 0.5f, h * 0.80f), Offset(w * 0.5f, h * 0.22f), strokeWidth = sw, cap = StrokeCap.Round)
    drawLine(tint, Offset(w * 0.24f, h * 0.48f), Offset(w * 0.5f, h * 0.22f), strokeWidth = sw, cap = StrokeCap.Round)
    drawLine(tint, Offset(w * 0.76f, h * 0.48f), Offset(w * 0.5f, h * 0.22f), strokeWidth = sw, cap = StrokeCap.Round)
}

@Composable
private fun StopGlyph(tint: Color, modifier: Modifier = Modifier) = Canvas(modifier.size(16.dp)) {
    drawRoundRect(
        color = tint,
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.width * 0.18f)
    )
}

@Composable
private fun MessageRow(message: ChatMessage) {
    val mine = message.who == "나"
    val notice = message.who == "안내"

    when {
        notice -> Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center
        ) {
            Surface(
                color = WARN.copy(alpha = 0.10f),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, WARN.copy(alpha = 0.25f)),
                modifier = Modifier.widthIn(max = 460.dp)
            ) {
                Text(
                    message.text,
                    color = WARN.copy(alpha = 0.92f),
                    fontSize = 11.5.sp,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }

        // 사용자: 오른쪽 정렬 둥근 다크그레이 말풍선 (#2F2F2F)
        mine -> Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            Surface(
                color = USER_BUBBLE,
                shape = RoundedCornerShape(22.dp, 22.dp, 6.dp, 22.dp),
                modifier = Modifier.widthIn(max = 520.dp)
            ) {
                Text(
                    message.text,
                    color = TEXT_MAIN,
                    fontSize = 15.sp,
                    lineHeight = 22.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp)
                )
            }
        }

        // NEXUS: ChatGPT처럼 말풍선 박스 없이 왼쪽 정렬 본문 + 작은 별(블래키) 아이콘 & 이름
        else -> Column(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SparkGlyph(MINT)
                Spacer(Modifier.width(6.dp))
                Text(
                    "NEXUS",
                    color = TEXT_MAIN,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.5.sp
                )
            }
            Spacer(Modifier.height(5.dp))
            Text(
                message.text,
                color = TEXT_MAIN,
                fontSize = 15.sp,
                lineHeight = 23.sp,
                modifier = Modifier.fillMaxWidth()
            )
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

/** 음성 엔진 탭에 쓰는 표시 이름. */
private fun engineTitle(engine: String): String = when (engine) {
    ENGINE_FISH -> "Fish Audio (무료 · ${FishAudioClient.MODEL})"
    ENGINE_ELEVEN -> "ElevenLabs"
    else -> "기기 기본 TTS"
}

/** v0.2.6 AI 엔진 표시 이름. */
private fun aiEngineTitle(engine: String): String = when (engine) {
    AI_GROQ -> "Groq (초고속)"
    AI_NVIDIA -> "NVIDIA NIM (무료)"
    AI_OPENROUTER -> "OpenRouter (무료)"
    AI_ZAI -> "Z.ai (무료)"
    AI_CLOUDFLARE -> "Cloudflare Workers AI (무료)"
    else -> "Gemini"
}

/** v0.2.7: 설정 시트의 엔진 탭. 선택 시 흰색, 키가 들어 있으면 앞에 작은 민트 점. */
@Composable
private fun EngineTab(text: String, selected: Boolean, hasKey: Boolean, onClick: () -> Unit) {
    Surface(
        color = if (selected) ACCENT else CARD_SOFT,
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, if (selected) ACCENT else BORDER),
        modifier = Modifier.clip(RoundedCornerShape(50)).clickable { onClick() }
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (hasKey) {
                Box(
                    Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (selected) Color(0xFF0E9F7A) else MINT)
                )
                Spacer(Modifier.width(5.dp))
            }
            Text(
                text,
                color = if (selected) ON_ACCENT else TEXT_DIM,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        color = TEXT_DIM,
        fontSize = 10.5.sp,
        letterSpacing = 1.6.sp,
        modifier = Modifier.padding(start = 4.dp, top = 4.dp)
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
    focusedBorderColor = ACCENT.copy(alpha = 0.55f),
    unfocusedBorderColor = BORDER,
    cursorColor = TEXT_MAIN,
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
    onZaiKey: (String) -> Unit,
    onZaiModel: (String) -> Unit,
    onCfAccountId: (String) -> Unit,
    onCfKey: (String) -> Unit,
    onCfModel: (String) -> Unit,
    onUseVisionCapture: (Boolean) -> Unit,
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
    // v0.2.7: 탭으로 나눠서 선택한 엔진의 입력칸만 카드 안에 딱 보여 준다.
    var aiTab by remember { mutableStateOf(state.aiEngine) }
    var voiceTab by remember { mutableStateOf(state.engine) }

    Column(
        Modifier.fillMaxSize().background(BG)
            .statusBarsPadding().navigationBarsPadding().imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // ── 헤더: 설정 + 닫기(✕)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("설정", color = TEXT_MAIN, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
                Text("AI 엔진 · 목소리 · 캐릭터를 여기서 바꿔", color = TEXT_DIM, fontSize = 11.5.sp)
            }
            Surface(
                color = CARD,
                shape = CircleShape,
                border = BorderStroke(1.dp, BORDER),
                modifier = Modifier.size(38.dp).clip(CircleShape).clickable { onClose() }
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = "닫기",
                        tint = TEXT_MAIN,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        // ── AI 엔진: 탭을 누르면 그 엔진의 키·모델 칸만 보인다
        SectionLabel("AI 엔진")
        GlassCard {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                EngineTab("Gemini", aiTab == AI_GEMINI, aiEngineHasKey(state, AI_GEMINI)) {
                    aiTab = AI_GEMINI
                    onAiEngine(AI_GEMINI)
                }
                EngineTab("OpenRouter", aiTab == AI_OPENROUTER, aiEngineHasKey(state, AI_OPENROUTER)) {
                    aiTab = AI_OPENROUTER
                    onAiEngine(AI_OPENROUTER)
                }
                EngineTab("Groq", aiTab == AI_GROQ, aiEngineHasKey(state, AI_GROQ)) {
                    aiTab = AI_GROQ
                    onAiEngine(AI_GROQ)
                }
                EngineTab("NVIDIA", aiTab == AI_NVIDIA, aiEngineHasKey(state, AI_NVIDIA)) {
                    aiTab = AI_NVIDIA
                    onAiEngine(AI_NVIDIA)
                }
                EngineTab("Z.ai", aiTab == AI_ZAI, aiEngineHasKey(state, AI_ZAI)) {
                    aiTab = AI_ZAI
                    onAiEngine(AI_ZAI)
                }
                EngineTab("Cloudflare", aiTab == AI_CLOUDFLARE, aiEngineHasKey(state, AI_CLOUDFLARE)) {
                    aiTab = AI_CLOUDFLARE
                    onAiEngine(AI_CLOUDFLARE)
                }
            }
            Text(
                "지금 쓰는 AI 엔진 · ${aiEngineTitle(state.aiEngine)}",
                color = TEXT_DIM,
                fontSize = 11.sp
            )
            when (aiTab) {
                AI_GROQ -> {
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
                }
                AI_NVIDIA -> {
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
                }
                AI_OPENROUTER -> {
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
                AI_CLOUDFLARE -> {
                    OutlinedTextField(
                        value = state.cfAccountId,
                        onValueChange = onCfAccountId,
                        label = { Text("Cloudflare Account ID") },
                        placeholder = { Text("32자리 계정 ID", color = TEXT_DIM, fontSize = 12.sp) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = fieldColors()
                    )
                    OutlinedTextField(
                        value = state.cfKey,
                        onValueChange = onCfKey,
                        label = { Text("Cloudflare API Token") },
                        placeholder = { Text("Workers AI 읽기 권한 토큰", color = TEXT_DIM, fontSize = 12.sp) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = fieldColors()
                    )
                    OutlinedTextField(
                        value = state.cfModel,
                        onValueChange = onCfModel,
                        label = { Text("Cloudflare 모델") },
                        placeholder = { Text(CloudflareClient.DEFAULT_MODEL, color = TEXT_DIM, fontSize = 12.sp) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = fieldColors()
                    )
                    Text(
                        "Cloudflare Workers AI 무료: 하루 10,000 Neurons · 기본 ${CloudflareClient.DEFAULT_MODEL} → " +
                            "${CloudflareClient.FALLBACK_MODELS.drop(1).joinToString(" → ")} 순으로 자동 폴백해. " +
                            "Account ID와 API Token을 처음 넣으면 엔진이 Cloudflare로 자동 선택돼. " +
                            "상단 알약에는 NEXUS · Cloudflare로 표시돼.",
                        color = TEXT_DIM,
                        fontSize = 11.sp
                    )
                }
                AI_ZAI -> {
                    OutlinedTextField(
                        value = state.zaiKey,
                        onValueChange = onZaiKey,
                        label = { Text("Z.ai API 키") },
                        placeholder = { Text("id.secret", color = TEXT_DIM, fontSize = 12.sp) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = fieldColors()
                    )
                    OutlinedTextField(
                        value = state.zaiModel,
                        onValueChange = onZaiModel,
                        label = { Text("Z.ai 모델") },
                        placeholder = { Text(ZaiClient.DEFAULT_MODEL, color = TEXT_DIM, fontSize = 12.sp) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = fieldColors()
                    )
                    Text(
                        "z.ai 무료: glm-4.7-flash / 4.6v-flash — " +
                            "기본 glm-4.7-flash → 404/429/5xx면 glm-4.5-flash로 자동 폴백하고, " +
                            "look_screen 이미지가 들어오면 무료 비전 모델 glm-4.6v-flash로 바꿔. " +
                            "무료 티어는 동시 요청 1개 제한이라 429가 나면 1.5초 쉬었다가 한 번 재시도해. " +
                            "키(id.secret)를 처음 넣으면 엔진이 Z.ai로 자동 선택돼.",
                        color = TEXT_DIM,
                        fontSize = 11.sp
                    )
                }
                else -> {
                    OutlinedTextField(
                        value = state.geminiKey,
                        onValueChange = onGeminiKey,
                        label = { Text("Gemini API 키") },
                        placeholder = { Text("AIza...", color = TEXT_DIM, fontSize = 12.sp) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = fieldColors()
                    )
                    Text(
                        "Google AI Studio(aistudio.google.com)에서 무료로 발급받는 키야. " +
                            "503·429가 나면 실패한 모델을 건너뛰고 최대 3개 모델만 빠르게 시도해(25초 타임아웃).",
                        color = TEXT_DIM,
                        fontSize = 11.sp
                    )
                }
            }
        }

        // ── 화면 인식: v0.2.12 순수 텍스트 트리(tap_id) 기본 + 화면 캡처(비전)는 토글로
        SectionLabel("화면 인식")
        GlassCard {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "화면 캡처(비전) 사용",
                        color = TEXT_MAIN,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "끄면 순수 텍스트 트리만 써서 훨씬 빨라요",
                        color = TEXT_DIM,
                        fontSize = 11.sp
                    )
                }
                Spacer(Modifier.width(8.dp))
                Switch(
                    checked = state.useVisionCapture,
                    onCheckedChange = onUseVisionCapture
                )
            }
            Text(
                if (state.useVisionCapture) {
                    "켜짐: 화면 이미지를 찍어 보는 look_screen을 쓸 수 있어요. 글자만으로 알 수 없을 때만 드물게 씁니다."
                } else {
                    "꺼짐(기본): 화면 이미지를 찍지 않고 screen.items의 id 번호로 tap_id(id)만 써요."
                },
                color = TEXT_DIM,
                fontSize = 11.sp
            )
        }

        // ── 목소리: 탭을 누르면 그 엔진의 설정칸만 보인다
        SectionLabel("목소리")
        GlassCard {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                EngineTab("기본", voiceTab == ENGINE_ANDROID, false) {
                    voiceTab = ENGINE_ANDROID
                    onEngine(ENGINE_ANDROID)
                }
                EngineTab("Fish Audio", voiceTab == ENGINE_FISH, state.fishKey.isNotBlank()) {
                    voiceTab = ENGINE_FISH
                    onEngine(ENGINE_FISH)
                }
                EngineTab("ElevenLabs", voiceTab == ENGINE_ELEVEN, state.elevenKey.isNotBlank()) {
                    voiceTab = ENGINE_ELEVEN
                    onEngine(ENGINE_ELEVEN)
                }
            }
            Text(
                "지금 쓰는 목소리 · ${engineTitle(state.engine)}",
                color = TEXT_DIM,
                fontSize = 11.sp
            )
            when (voiceTab) {
                ENGINE_FISH -> {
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
                }
                ENGINE_ELEVEN -> {
                    OutlinedTextField(
                        value = state.elevenKey,
                        onValueChange = onElevenKey,
                        label = { Text("ElevenLabs API 키") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = fieldColors()
                    )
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
                        PillButton(text = "음성 테스트", onClick = onTestVoice, enabled = true)
                    }
                    if (state.voiceNote.isNotBlank()) {
                        Text(state.voiceNote, color = WARN.copy(alpha = 0.9f), fontSize = 11.sp)
                    }
                    for (voice in state.voices) {
                        val picked = voice.id == state.voiceId
                        Surface(
                            color = if (picked) USER_BUBBLE else CARD_SOFT,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, if (picked) ACCENT.copy(alpha = 0.45f) else BORDER),
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { onPickVoice(voice) }
                        ) {
                            Row(
                                Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        if (picked) "${voice.name} · 사용 중" else voice.name,
                                        color = TEXT_MAIN,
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
                else -> {
                    Text(
                        "기기 기본 TTS — 키 없이 안드로이드 음성 엔진으로 바로 말해.",
                        color = TEXT_DIM,
                        fontSize = 11.5.sp
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        PillButton(text = "음성 테스트", onClick = onTestVoice, enabled = true)
                    }
                }
            }
            if (state.ttsNote.isNotBlank()) {
                Text(state.ttsNote, color = TEXT_DIM, fontSize = 10.5.sp)
            }
        }

        // ── 캐릭터 · 말투: 이름 / 성격 칩 / 커스텀 프롬프트
        SectionLabel("캐릭터 · 말투")
        GlassCard {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("이름", color = TEXT_DIM, fontSize = 10.5.sp)
                    Text(
                        "NEXUS",
                        color = TEXT_MAIN,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Surface(
                    color = CARD_SOFT,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, BORDER)
                ) {
                    Text(
                        "블래키",
                        color = TEXT_DIM,
                        fontSize = 10.5.sp,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
            Text("성격 프리셋", color = TEXT_DIM, fontSize = 10.5.sp)
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for ((name, text) in PERSONA_PRESETS) {
                    EngineTab(name, state.persona == text, false) { onPersona(text) }
                }
            }
            OutlinedTextField(
                value = state.persona,
                onValueChange = onPersona,
                label = { Text("커스텀 프롬프트 (직접 입력)") },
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

        Spacer(Modifier.height(2.dp))
        // ── 하단: 저장하고 닫기 풀와이드 버튼 (설정은 즉시 저장돼서 이 버튼은 닫기 역할)
        Surface(
            color = ACCENT_BTN,
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .clickable { onClose() }
        ) {
            Text(
                "저장하고 닫기",
                color = ON_ACCENT,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(vertical = 15.dp)
            )
        }
        Text(
            "NEXUS AI · v0.2.12",
            color = TEXT_DIM.copy(alpha = 0.6f),
            fontSize = 10.sp,
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun PillButton(text: String, onClick: () -> Unit, enabled: Boolean) {
    Surface(
        color = if (enabled) ACCENT.copy(alpha = 0.12f) else CARD_SOFT,
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, if (enabled) ACCENT.copy(alpha = 0.5f) else BORDER),
        modifier = Modifier.then(if (enabled) Modifier.clip(RoundedCornerShape(50)).clickable { onClick() } else Modifier)
    ) {
        Text(
            text,
            color = if (enabled) TEXT_MAIN else TEXT_DIM,
            fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
        )
    }
}
