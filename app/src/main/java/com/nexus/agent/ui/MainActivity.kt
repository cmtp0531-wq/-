package com.nexus.agent.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexus.agent.BuildConfig
import com.nexus.agent.NexusApp
import com.nexus.agent.agent.ChatItem
import com.nexus.agent.agent.NexusAccessibilityService
import com.nexus.agent.agent.Role
import com.nexus.agent.voice.SpeechInput
import androidx.compose.runtime.collectAsState

enum class Screen(val label: String, val desc: String, val icon: NIcon) {
    HOME("NEXUS", "블래키와 대화하기", NIcon.HOME),
    TASKS("작업", "지금 실행 중인 단계", NIcon.TASK),
    MODELS("AI 모델", "엔진 체인과 API 키", NIcon.MODEL),
    DEVICE("기기", "화면 제어·권한", NIcon.DEVICE),
    MEMORY("기억", "NEXUS 가 기억하는 것", NIcon.MEMORY),
    HISTORY("기록", "지난 작업 다시 보기", NIcon.HISTORY),
    SETTINGS("설정", "동작·음성·정보", NIcon.SETTINGS),
}

class MainActivity : ComponentActivity() {

    val app: NexusApp get() = application as NexusApp

    /** 화면이 다시 보일 때마다 올라간다 (권한 상태 새로 읽기용) */
    val resumeTick = mutableIntStateOf(0)
    val listening = mutableStateOf(false)
    val partial = mutableStateOf("")

    private lateinit var speech: SpeechInput
    private var pendingListen = false

    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && pendingListen) startListening()
        else if (!granted) toast("마이크 권한이 없어 음성 입력을 쓸 수 없습니다")
        pendingListen = false
    }

    val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        resumeTick.intValue++
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        speech = SpeechInput(
            this,
            onPartial = { partial.value = it },
            onResult = { text -> partial.value = ""; app.agent.submit(text) },
            onListening = { listening.value = it },
            onError = { msg -> partial.value = ""; app.agent.addChat(ChatItem(Role.SYSTEM, msg)) },
        )
        setContent {
            NexusTheme {
                LaunchedEffect(Unit) {
                    app.speaker.listenRequests.collect { startListening() }
                }
                NexusRoot(this)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumeTick.intValue++
    }

    override fun onDestroy() {
        speech.destroy()
        super.onDestroy()
    }

    fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    fun startListening() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            pendingListen = true
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        app.speaker.stop()
        partial.value = ""
        speech.start()
    }

    fun stopListening() = speech.stop()
}

// ─────────────────────────── 앱 껍데기 ───────────────────────────

@Composable
fun NexusRoot(activity: MainActivity) {
    var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
    var menuOpen by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize()) {
        NexusBackground()
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth >= 720.dp
            Row(Modifier.fillMaxSize()) {
                if (wide) SideRail(screen) { screen = it }
                Column(Modifier.weight(1f).fillMaxHeight().statusBarsPadding()) {
                    NexusTopBar(
                        activity = activity,
                        screen = screen,
                        onMenu = { menuOpen = true },
                        onBack = { screen = Screen.HOME },
                        onSettings = { screen = Screen.SETTINGS },
                        onDevice = { screen = Screen.DEVICE },
                    )
                    Crossfade(targetState = screen, animationSpec = tween(220), label = "screen") { s ->
                        Box(Modifier.fillMaxSize()) {
                            when (s) {
                                Screen.HOME -> HomeScreen(activity) { screen = it }
                                Screen.TASKS -> TasksScreen(activity)
                                Screen.MODELS -> ModelsScreen(activity)
                                Screen.DEVICE -> DeviceScreen(activity)
                                Screen.MEMORY -> MemoryScreen(activity)
                                Screen.HISTORY -> HistoryScreen(activity) { screen = it }
                                Screen.SETTINGS -> SettingsScreen(activity) { screen = it }
                            }
                        }
                    }
                }
            }
            MenuSheet(
                visible = menuOpen,
                current = screen,
                onDismiss = { menuOpen = false },
                onSelect = { screen = it; menuOpen = false },
            )
        }
    }
}

@Composable
private fun NexusTopBar(
    activity: MainActivity,
    screen: Screen,
    onMenu: () -> Unit,
    onBack: () -> Unit,
    onSettings: () -> Unit,
    onDevice: () -> Unit,
) {
    val connected by NexusAccessibilityService.connected.collectAsState()
    val chat by activity.app.agent.chat.collectAsState()
    val agentState by activity.app.agent.state.collectAsState()
    val chatting = chat.any { it.role == Role.USER }
    val mood = when {
        activity.listening.value -> BlackyMood.LISTENING
        agentState.running -> BlackyMood.THINKING
        else -> BlackyMood.IDLE
    }
    Row(
        Modifier.fillMaxWidth().height(58.dp).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconCircle(if (screen == Screen.HOME) NIcon.MENU else NIcon.BACK, size = 42.dp, iconSize = 21.dp) {
            if (screen == Screen.HOME) onMenu() else onBack()
        }
        Spacer(Modifier.width(4.dp))
        if (screen == Screen.HOME) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AnimatedVisibility(
                    visible = chatting,
                    enter = fadeIn(tween(260)) + scaleIn(initialScale = 0.7f, animationSpec = spring(dampingRatio = 0.8f, stiffness = 380f)),
                    exit = fadeOut(tween(160)) + scaleOut(targetScale = 0.7f, animationSpec = tween(160)),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BlackyAvatar(size = 24.dp, mood = mood)
                        Spacer(Modifier.width(7.dp))
                    }
                }
                Text(
                    "NEXUS",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Black,
                    color = NexusColors.Text,
                    letterSpacing = 3.5.sp,
                )
                Spacer(Modifier.width(7.dp))
                Box(Modifier.size(5.dp).clip(CircleShape).background(NexusColors.Cyan))
            }
        } else {
            Text(
                screen.label,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = NexusColors.Text,
            )
        }
        Spacer(Modifier.weight(1f))
        if (screen == Screen.HOME) {
            ModelPill(activity)
            Spacer(Modifier.width(2.dp))
            Box(Modifier.clickable { onDevice() }.padding(horizontal = 6.dp, vertical = 8.dp)) {
                StatusDot(connected, if (connected) "제어" else "대기", if (connected) NexusColors.Green else NexusColors.Faint)
            }
        }
        if (screen != Screen.SETTINGS) {
            IconCircle(NIcon.SETTINGS, size = 42.dp, iconSize = 20.dp) { onSettings() }
        }
    }
}

/** 태블릿 가로 모드: 왼쪽 얇은 레일. */
@Composable
private fun SideRail(current: Screen, onSelect: (Screen) -> Unit) {
    Column(
        Modifier
            .width(78.dp)
            .fillMaxHeight()
            .statusBarsPadding()
            .padding(top = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Screen.entries.forEach { s ->
            val selected = s == current
            Column(
                Modifier
                    .clip(RoundedCornerShape(18.dp))
                    .clickable { onSelect(s) }
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (selected) NexusColors.Cyan.copy(alpha = 0.12f) else androidx.compose.ui.graphics.Color.Transparent)
                        .border(
                            1.dp,
                            if (selected) NexusColors.Cyan.copy(alpha = 0.30f) else androidx.compose.ui.graphics.Color.Transparent,
                            RoundedCornerShape(14.dp),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    NexusIcon(s.icon, 20.dp, if (selected) NexusColors.Cyan else NexusColors.Faint)
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    s.label,
                    fontSize = 10.sp,
                    color = if (selected) NexusColors.Cyan else NexusColors.Faint,
                    maxLines = 1,
                )
            }
        }
    }
}

/** 아래에서 올라오는 메뉴 시트 (iOS·ChatGPT 스타일). */
@Composable
private fun MenuSheet(visible: Boolean, current: Screen, onDismiss: () -> Unit, onSelect: (Screen) -> Unit) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(160)),
        exit = fadeOut(tween(160)),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.55f))
                .clickable { onDismiss() }
        )
    }
    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(animationSpec = spring(dampingRatio = 0.86f, stiffness = 380f)) { it } + fadeIn(tween(140)),
        exit = slideOutVertically(animationSpec = tween(200)) { it } + fadeOut(tween(180)),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 560.dp)
                    .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                    .background(NexusColors.PanelSoft)
                    .border(1.dp, NexusColors.Line, RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                    .navigationBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Box(
                    Modifier
                        .width(38.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(NexusColors.LineStrong)
                        .align(Alignment.CenterHorizontally)
                )
                Spacer(Modifier.height(16.dp))
                Screen.entries.filter { it != Screen.HOME }.forEach { s ->
                    MenuRow(s == current, onClick = { onSelect(s) }) {
                        NexusIcon(s.icon, 20.dp, NexusColors.Cyan, filled = true)
                        Text(s.label, fontSize = 15.sp, color = NexusColors.Text, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.weight(1f))
                        Text(s.desc, fontSize = 12.sp, color = NexusColors.Faint)
                    }
                    Spacer(Modifier.height(8.dp))
                }
                Spacer(Modifier.height(6.dp))
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("NEXUS ${BuildConfig.VERSION_NAME}", fontSize = 11.sp, color = NexusColors.Faint)
                    Spacer(Modifier.weight(1f))
                    Text("블래키가 대신 눌러 줍니다", fontSize = 11.sp, color = NexusColors.Faint)
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun MenuRow(selected: Boolean, onClick: () -> Unit, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) NexusColors.Cyan.copy(alpha = 0.10f) else NexusColors.Panel.copy(alpha = 0.65f))
            .border(1.dp, if (selected) NexusColors.Cyan.copy(alpha = 0.25f) else NexusColors.Line, shape)
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}
