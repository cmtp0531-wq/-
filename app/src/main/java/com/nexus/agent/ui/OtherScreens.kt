package com.nexus.agent.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexus.agent.BuildConfig
import com.nexus.agent.agent.DeviceTools
import com.nexus.agent.agent.NexusAccessibilityService
import com.nexus.agent.data.StepLog
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 다른 화면들의 공통 껍데기: 좌우 여백 + 아래 여백. */
@Composable
private fun ScreenScaffold(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Column(Modifier.fillMaxSize().navigationBarsPadding()) { content() }
    }
}

// ─────────────────────────── 작업 ───────────────────────────

@Composable
fun TasksScreen(activity: MainActivity) {
    val state by activity.app.agent.state.collectAsState()
    Column(Modifier.fillMaxSize()) {
        ScreenTitle("작업", "블래키가 세운 계획과 실행한 단계를 그대로 보여 줘")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Badge(
                if (state.running) "실행 중 ${state.stepNo}/${state.maxSteps}" else state.status,
                if (state.running) NexusColors.Cyan else if (state.lastStatus == "done") NexusColors.Green else NexusColors.Dim,
            )
            Text(
                state.goal.ifBlank { "아직 실행한 작업이 없어" },
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                color = NexusColors.Text,
                modifier = Modifier.weight(1f),
            )
        }
        if (state.running) {
            Spacer(Modifier.height(6.dp))
            Text(state.status, color = NexusColors.Faint, fontSize = 12.sp, maxLines = 2)
        }
        Spacer(Modifier.height(12.dp))
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(state.steps, key = { it.n }) { StepCard(it) }
        }
        if (state.running) {
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(50))
                    .background(NexusColors.Red.copy(alpha = 0.16f))
                    .border(1.dp, NexusColors.Red.copy(alpha = 0.4f), RoundedCornerShape(50))
                    .clickable { activity.app.agent.stop() }
                    .padding(vertical = 13.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("■  긴급 중지", color = NexusColors.Red, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
fun StepCard(s: StepLog) {
    var open by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(NexusColors.Panel.copy(alpha = 0.72f))
            .border(1.dp, NexusColors.Line, shape)
            .clickable { open = !open }
            .padding(13.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${s.n}", fontWeight = FontWeight.Bold, color = NexusColors.Cyan, fontSize = 13.sp)
            Badge(s.action, if (s.ok) NexusColors.Green else NexusColors.Red)
            Text(
                s.args.take(80),
                fontSize = 11.sp,
                color = NexusColors.Faint,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            Text("${"%.1f".format(s.ms / 1000.0)}초", fontSize = 10.sp, color = NexusColors.Faint)
        }
        if (s.thought.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(s.thought, fontSize = 12.sp, color = NexusColors.Dim, lineHeight = 17.sp)
        }
        SelectionContainer {
            Text(
                if (open) s.observation else s.observation.take(180).replace('\n', ' ') + if (s.observation.length > 180) " …" else "",
                fontSize = 12.sp,
                color = NexusColors.Dim,
                lineHeight = 17.sp,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        if (s.model.isNotBlank()) {
            Text(s.model, fontSize = 10.sp, color = NexusColors.Faint, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

// ─────────────────────────── 기기 ───────────────────────────

@Composable
fun DeviceScreen(activity: MainActivity) {
    val tick by activity.resumeTick
    val connected by NexusAccessibilityService.connected.collectAsState()
    val scope = rememberCoroutineScope()
    var dump by remember { mutableStateOf<String?>(null) }
    fun granted(p: String) = activity.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    val mic = remember(tick) { granted(Manifest.permission.RECORD_AUDIO) }
    val cal = remember(tick) { granted(Manifest.permission.READ_CALENDAR) && granted(Manifest.permission.WRITE_CALENDAR) }
    val files = remember(tick) { Environment.isExternalStorageManager() }

    ScreenScaffold {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            ScreenTitle("기기", "블래키가 태블릿을 직접 누르려면 아래 세 가지가 필요해")

            SectionCard("화면 제어 · 접근성 서비스", "앱 실행 후 화면 읽기, 누르기, 스크롤, 글자 입력, 화면 캡처를 해.") {
                PermissionHead(connected, if (connected) "켜져 있음" else "꺼져 있음")
                Spacer(Modifier.height(10.dp))
                Text(
                    "설정 → 접근성 → 설치된 앱 → 'NEXUS 화면 제어' → 켜기.\n" +
                        "스위치가 회색으로 막혀 있으면 설정 → 애플리케이션 → NEXUS → 오른쪽 위 ⋮ → '제한된 설정 허용'.",
                    fontSize = 12.sp,
                    color = NexusColors.Faint,
                    lineHeight = 17.sp,
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SolidButton("접근성 설정 열기") {
                        activity.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    }
                    PillButton("앱 정보") {
                        activity.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${activity.packageName}"))
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton("화면 읽기 시험", enabled = connected) {
                        activity.toast("3초 뒤 현재 화면을 읽습니다. 다른 앱으로 이동해 보세요.")
                        scope.launch {
                            delay(3000)
                            dump = NexusAccessibilityService.instance?.snapshot()?.text ?: "접근성 서비스가 꺼져 있습니다"
                        }
                    }
                }
            }

            SectionCard("마이크 · 음성 명령", "기기에 내장된 한국어 음성 인식을 써 (무료).") {
                PermissionHead(mic, if (mic) "허용됨" else "허용 안 됨")
                if (!mic) {
                    Spacer(Modifier.height(10.dp))
                    SolidButton("마이크 허용") {
                        activity.permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                    }
                }
            }

            SectionCard("캘린더 · 일정", "일정 등록은 실행 전에 항상 네 승인을 받아.") {
                PermissionHead(cal, if (cal) "허용됨" else "허용 안 됨")
                if (!cal) {
                    Spacer(Modifier.height(10.dp))
                    SolidButton("캘린더 허용") {
                        activity.permissionLauncher.launch(
                            arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
                        )
                    }
                }
            }

            SectionCard("모든 파일 접근", "다운로드 폴더의 PDF·텍스트 읽기에 필요해. 없으면 결과 저장만 돼.") {
                PermissionHead(files, if (files) "허용됨" else "허용 안 됨")
                if (!files) {
                    Spacer(Modifier.height(10.dp))
                    SolidButton("모든 파일 접근 허용") {
                        runCatching {
                            activity.startActivity(
                                Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${activity.packageName}"))
                            )
                        }.onFailure {
                            activity.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                        }
                    }
                }
            }

            GroupLabel("기기 정보")
            GlassCard(Modifier.padding(bottom = 28.dp)) {
                val dm = activity.resources.displayMetrics
                KeyValueRow("모델", "${Build.MANUFACTURER} ${Build.MODEL}")
                KeyValueRow("안드로이드", "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                KeyValueRow("화면", "${dm.widthPixels} x ${dm.heightPixels} · ${dm.densityDpi}dpi")
                KeyValueRow("화면 캡처", "접근성 캡처 (API 30+, 동의 화면 없음)")
                KeyValueRow("PDF 글자", if (Build.VERSION.SDK_INT >= 35) "지원" else "이미지 판독으로 대체")
                KeyValueRow("실행 가능 앱", "${DeviceTools.launchableApps(activity).size}개")
            }
        }
    }

    dump?.let { d ->
        AlertDialog(
            onDismissRequest = { dump = null },
            confirmButton = { TextButton(onClick = { dump = null }) { Text("닫기") } },
            title = { Text("블래키가 보는 화면") },
            text = {
                Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                    SelectionContainer { Text(d, fontSize = 12.sp) }
                }
            },
        )
    }
}

@Composable
private fun PermissionHead(on: Boolean, label: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (on) NexusColors.Green.copy(alpha = 0.08f) else NexusColors.Red.copy(alpha = 0.07f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(if (on) NexusColors.Green else NexusColors.Red)
        )
        Spacer(Modifier.width(8.dp))
        Text(label, fontSize = 13.sp, color = if (on) NexusColors.Green else NexusColors.Red, fontWeight = FontWeight.Medium)
        Spacer(Modifier.weight(1f))
        NexusIcon(if (on) NIcon.CHECK else NIcon.CLOSE, 14.dp, if (on) NexusColors.Green else NexusColors.Red)
    }
}

// ─────────────────────────── 기억 ───────────────────────────

@Composable
fun MemoryScreen(activity: MainActivity) {
    val app = activity.app
    val items by app.memory.items.collectAsState()
    var input by remember { mutableStateOf("") }

    Column(Modifier.fillMaxSize()) {
        ScreenTitle("기억", "블래키가 매번 참고하는 너에 대한 정보야. \"○○을 기억해\"라고 말해도 추가돼.")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(NexusColors.Panel)
                    .border(1.dp, NexusColors.Line, RoundedCornerShape(16.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                BasicTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    textStyle = TextStyle(color = NexusColors.Text, fontSize = 14.sp),
                    cursorBrush = SolidColor(NexusColors.Cyan),
                    decorationBox = { inner ->
                        Box(Modifier.fillMaxWidth()) {
                            if (input.isEmpty()) Text("예: 보고서는 마크다운으로 저장해 줘", color = NexusColors.Faint, fontSize = 14.sp)
                            inner()
                        }
                    },
                )
            }
            Spacer(Modifier.width(8.dp))
            SolidButton("추가", enabled = input.isNotBlank()) {
                app.memory.add(input); input = ""
            }
        }
        Spacer(Modifier.height(14.dp))
        LazyColumn(Modifier.weight(1f)) {
            items(items, key = { it.id }) { m ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(NexusColors.Panel.copy(alpha = 0.6f))
                            .padding(horizontal = 13.dp, vertical = 11.dp)
                    ) {
                        Text(m.text, fontSize = 14.sp, color = NexusColors.Text, lineHeight = 20.sp)
                    }
                    Spacer(Modifier.width(6.dp))
                    IconCircle(NIcon.CLOSE, 34.dp, 14.dp, tint = NexusColors.Red) { app.memory.delete(m.id) }
                }
            }
        }
        if (items.isNotEmpty()) {
            TextButton(onClick = { app.memory.clear() }) { Text("모두 지우기", color = NexusColors.Red, fontSize = 13.sp) }
        }
    }
}

// ─────────────────────────── 기록 ───────────────────────────

@Composable
fun HistoryScreen(activity: MainActivity, go: (Screen) -> Unit) {
    val app = activity.app
    val items by app.history.items.collectAsState()
    var openId by remember { mutableStateOf<Long?>(null) }
    val fmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.KOREAN) }

    Column(Modifier.fillMaxSize()) {
        ScreenTitle("기록", "지난 작업과 결과야 (최근 100개).")
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(items, key = { it.id }) { r ->
                val shape = RoundedCornerShape(18.dp)
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .background(NexusColors.Panel.copy(alpha = 0.72f))
                        .border(1.dp, NexusColors.Line, shape)
                        .clickable { openId = if (openId == r.id) null else r.id }
                        .padding(13.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Badge(
                            when (r.status) { "done" -> "완료"; "stopped" -> "중지"; else -> "실패" },
                            when (r.status) { "done" -> NexusColors.Green; "stopped" -> NexusColors.Dim; else -> NexusColors.Red },
                        )
                        Text(
                            r.goal,
                            fontWeight = FontWeight.Medium,
                            fontSize = 13.sp,
                            modifier = Modifier.weight(1f),
                            maxLines = 2,
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "${fmt.format(Date(r.startedAt))} · ${r.steps.size}단계 · ${(r.endedAt - r.startedAt) / 1000}초",
                        fontSize = 10.sp,
                        color = NexusColors.Faint,
                    )
                    SelectionContainer {
                        Text(
                            if (openId == r.id) r.result else r.result.take(140),
                            fontSize = 12.sp,
                            color = NexusColors.Dim,
                            lineHeight = 17.sp,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                    if (openId == r.id) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                            PillButton("다시 실행", accent = NexusColors.Cyan) { app.agent.submit(r.goal); go(Screen.HOME) }
                            PillButton("삭제", accent = NexusColors.Red) { app.history.delete(r.id) }
                        }
                        r.steps.forEach { StepCard(it); Spacer(Modifier.height(6.dp)) }
                    }
                }
            }
        }
        if (items.isNotEmpty()) {
            TextButton(onClick = { app.history.clear() }) { Text("기록 모두 지우기", color = NexusColors.Red, fontSize = 13.sp) }
        }
    }
}

// ─────────────────────────── 설정 ───────────────────────────

@Composable
fun SettingsScreen(activity: MainActivity, go: (Screen) -> Unit) {
    val app = activity.app
    val ver by app.settings.version.collectAsState()
    val keyVer by app.secure.version.collectAsState()
    val ttsErr by app.speaker.lastError.collectAsState()
    val connected by NexusAccessibilityService.connected.collectAsState()
    val scope = rememberCoroutineScope()
    val s = app.settings
    var elevenKey by remember { mutableStateOf("") }
    var listDialog by remember { mutableStateOf<Pair<String, List<Pair<String, String>>>?>(null) }
    var listErr by remember { mutableStateOf("") }
    val chain = remember(ver, keyVer) { s.chain.filter { item -> app.catalog.provider(item.providerId)?.let { app.catalog.hasKey(it) } == true } }
    val usable = remember(ver, keyVer) { app.router.candidates().size }

    ScreenScaffold {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            ScreenTitle("설정", "블래키의 행동과 말투를 다듬어")

            // ── AI 모델 ──
            SectionCard("AI 모델 · 키", "한 곳이 한도에 걸리면 다음 모델로 자동 전환해.") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (s.routingMode == "auto") "자동 전환 · ${chain.count { it.enabled }}개 모델" else "단일 모델",
                            fontSize = 14.sp,
                            color = NexusColors.Text,
                            fontWeight = FontWeight.Medium,
                        )
                        Text("키를 넣은 모델 ${usable}개 사용 가능", fontSize = 11.sp, color = NexusColors.Faint)
                    }
                    PillButton("관리", accent = NexusColors.Cyan) { go(Screen.MODELS) }
                }
                Spacer(Modifier.height(8.dp))
                Divider()
                Spacer(Modifier.height(8.dp))
                Text("한 작업의 최대 단계  ${s.maxSteps}", fontSize = 13.sp, color = NexusColors.Dim)
                Slider(
                    value = s.maxSteps.toFloat(),
                    onValueChange = { s.maxSteps = it.toInt() },
                    valueRange = 5f..80f,
                )
                Text("행동 후 화면을 기다리는 시간  ${s.settleMs}ms", fontSize = 13.sp, color = NexusColors.Dim)
                Slider(
                    value = s.settleMs.toFloat(),
                    onValueChange = { s.settleMs = (it / 50).toInt() * 50 },
                    valueRange = 200f..2500f,
                )
                SwitchRow("화면 캡처를 함께 보내기", "비전 모델일 때만. 정확도는 올라가지만 요청이 커져", s.sendScreenshot) { s.sendScreenshot = it }
            }

            // ── 화면 제어 ──
            SectionCard("화면 제어 · 권한", "태블릿을 직접 누르려면 접근성 서비스가 켜져 있어야 해.") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusDot(connected, if (connected) "접근성 켜짐" else "접근성 꺼짐", if (connected) NexusColors.Green else NexusColors.Red)
                    Spacer(Modifier.weight(1f))
                    PillButton("권한 열기") { go(Screen.DEVICE) }
                }
                Spacer(Modifier.height(6.dp))
                SwitchRow("작업 중 플로팅 패널", "다른 앱 위에 진행 상황과 중지 버튼을 띄워", s.showOverlay) { s.showOverlay = it }
                SwitchRow("끝나면 NEXUS 로 돌아오기", null, s.returnToAppWhenDone) { s.returnToAppWhenDone = it }
            }

            // ── 음성 ──
            SectionCard("음성 · 말하기", "기기 음성은 무료고, ElevenLabs 는 키를 넣으면 써.") {
                Text("언제 말할지", fontSize = 12.sp, color = NexusColors.Faint)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PillButton("끔", s.voiceFeedback == "off", accent = NexusColors.Cyan) { s.voiceFeedback = "off" }
                    PillButton("결과만", s.voiceFeedback == "final", accent = NexusColors.Cyan) { s.voiceFeedback = "final" }
                    PillButton("진행도", s.voiceFeedback == "progress", accent = NexusColors.Cyan) { s.voiceFeedback = "progress" }
                }
                Spacer(Modifier.height(10.dp))
                SwitchRow("연속 대화", "답을 읽은 뒤 자동으로 다시 들어", s.continuousVoice) { s.continuousVoice = it }
                Text("말하기 속도  ${"%.2f".format(s.speechRate)}", fontSize = 13.sp, color = NexusColors.Dim)
                Slider(value = s.speechRate, onValueChange = { s.speechRate = it }, valueRange = 0.6f..1.8f)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PillButton("기기 음성", s.ttsEngine == "system", accent = NexusColors.Cyan) { s.ttsEngine = "system" }
                    PillButton("ElevenLabs", s.ttsEngine == "elevenlabs", accent = NexusColors.Cyan) { s.ttsEngine = "elevenlabs" }
                    Spacer(Modifier.weight(1f))
                    PillButton("▶ 미리 듣기") { app.speaker.say("안녕. 나는 블래키야. 뭐든 시켜 봐.") }
                }
                if (ttsErr.isNotBlank()) Text(ttsErr, color = NexusColors.Amber, fontSize = 11.sp)

                Spacer(Modifier.height(10.dp))
                Divider()
                Spacer(Modifier.height(10.dp))
                val has = app.secure.has("key_elevenlabs")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("ElevenLabs", fontSize = 13.sp, color = NexusColors.Dim, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.width(8.dp))
                    if (has) Badge("키 저장됨 ${app.secure.masked("key_elevenlabs")}", NexusColors.Green) else Badge("키 없음", NexusColors.Red)
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicTextField(
                        value = elevenKey,
                        onValueChange = { elevenKey = it.trim() },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        singleLine = true,
                        textStyle = TextStyle(color = NexusColors.Text, fontSize = 13.sp),
                        cursorBrush = SolidColor(NexusColors.Cyan),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                        decorationBox = { inner ->
                            val shape = RoundedCornerShape(14.dp)
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(shape)
                                    .background(NexusColors.Panel)
                                    .border(1.dp, NexusColors.Line, shape)
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                if (elevenKey.isEmpty()) Text("ElevenLabs API 키", color = NexusColors.Faint, fontSize = 13.sp)
                                inner()
                            }
                        },
                    )
                    Spacer(Modifier.width(6.dp))
                    PillButton("저장", enabled = elevenKey.isNotBlank(), accent = NexusColors.Cyan) {
                        app.secure.put("key_elevenlabs", elevenKey); elevenKey = ""
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("Voice ID", fontSize = 11.sp, color = NexusColors.Faint)
                TextFieldPlain(s.elevenVoiceId, { s.elevenVoiceId = it }, "예: 21m00Tcm4TlvDq8ikWAM")
                Spacer(Modifier.height(8.dp))
                Text("모델 ID", fontSize = 11.sp, color = NexusColors.Faint)
                TextFieldPlain(s.elevenModelId, { s.elevenModelId = it }, "기본 eleven_multilingual_v2")
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PillButton("목소리 목록", enabled = has) {
                        listErr = ""
                        scope.launch {
                            runCatching { app.speaker.elevenVoices() }
                                .onSuccess { listDialog = "voice" to it }
                                .onFailure { listErr = it.message.orEmpty() }
                        }
                    }
                    PillButton("모델 목록", enabled = has) {
                        listErr = ""
                        scope.launch {
                            runCatching { app.speaker.elevenModels() }
                                .onSuccess { listDialog = "model" to it }
                                .onFailure { listErr = it.message.orEmpty() }
                        }
                    }
                }
                if (listErr.isNotBlank()) Text(listErr, color = NexusColors.Red, fontSize = 11.sp)
            }

            // ── 기억·기록 ──
            SectionCard("기억 · 기록", "블래키가 기억하는 것과 지난 작업을 정리해.") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("기억한 항목", fontSize = 13.sp, color = NexusColors.Dim)
                    Spacer(Modifier.width(8.dp))
                    Badge("${app.memory.items.value.size}개", NexusColors.Cyan)
                    Spacer(Modifier.weight(1f))
                    PillButton("기억 관리") { go(Screen.MEMORY) }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("지난 작업", fontSize = 13.sp, color = NexusColors.Dim)
                    Spacer(Modifier.width(8.dp))
                    Badge("${app.history.items.value.size}개", NexusColors.Cyan)
                    Spacer(Modifier.weight(1f))
                    PillButton("기록 보기") { go(Screen.HISTORY) }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PillButton("홈 대화 비우기", accent = NexusColors.Red) { app.agent.clearChat() }
                    PillButton("기록 모두 지우기", accent = NexusColors.Red) { app.history.clear() }
                }
            }

            // ── 정보 ──
            GroupLabel("정보")
            GlassCard(Modifier.padding(bottom = 30.dp)) {
                KeyValueRow("버전", "NEXUS ${BuildConfig.VERSION_NAME}")
                KeyValueRow("만든 방식", "명령 해석 → 계획 → 실행 → 검증")
                KeyValueRow("안전", "결제·송금은 하지 않고, 전송·삭제·일정은 승인 후 실행")
            }
        }
    }

    listDialog?.let { (kind, list) ->
        AlertDialog(
            onDismissRequest = { listDialog = null },
            confirmButton = { TextButton(onClick = { listDialog = null }) { Text("닫기") } },
            title = { Text(if (kind == "voice") "목소리 고르기" else "모델 고르기") },
            text = {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(list, key = { it.first }) { pair ->
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (kind == "voice") s.elevenVoiceId = pair.first else s.elevenModelId = pair.first
                                    listDialog = null
                                }
                                .padding(vertical = 9.dp)
                        ) {
                            Text(pair.second, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                            Text(pair.first, fontSize = 11.sp, color = NexusColors.Faint)
                        }
                        Divider()
                    }
                }
            },
        )
    }
}

// ─────────────────────────── 작은 부품 ───────────────────────────

@Composable
fun SolidButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (enabled) NexusColors.Cyan else NexusColors.PanelHigh)
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = if (enabled) Color(0xFF00161B) else NexusColors.Faint,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun TextFieldPlain(value: String, onChange: (String) -> Unit, hint: String) {
    val shape = RoundedCornerShape(14.dp)
    BasicTextField(
        value = value,
        onValueChange = onChange,
        // 값이 비어 있을 때도 박스 어디를 눌러도 포커스·붙여넣기가 되도록 폭을 꽉 채운다.
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        textStyle = TextStyle(color = NexusColors.Text, fontSize = 13.sp),
        cursorBrush = SolidColor(NexusColors.Cyan),
        decorationBox = { inner ->
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(NexusColors.Panel)
                    .border(1.dp, NexusColors.Line, shape)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                if (value.isEmpty()) {
                    Text(hint, color = NexusColors.Faint, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                inner()
            }
        },
    )
}
