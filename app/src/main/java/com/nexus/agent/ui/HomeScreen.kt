package com.nexus.agent.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexus.agent.agent.ChatItem
import com.nexus.agent.agent.Role
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val examples = listOf(
    "오늘 일정 알려주고 할 일 순서 정리해 줘",
    "인공지능의 미래를 조사해서 보고서 초안 만들어 줘",
    "다운로드 폴더에서 최근 PDF 찾아 정리해 줘",
    "유튜브 열어서 내가 좋아하는 노래 틀어 줘",
)

@Composable
fun HomeScreen(activity: MainActivity, go: (Screen) -> Unit) {
    val app = activity.app
    val state by app.agent.state.collectAsState()
    val chat by app.agent.chat.collectAsState()
    val listening by activity.listening
    val partial by activity.partial
    val speaking by app.speaker.speaking.collectAsState()
    val settingsVer by app.settings.version.collectAsState()
    val keysVer by app.secure.version.collectAsState()
    val usableCount = remember(settingsVer, keysVer) { app.router.candidates().size }

    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    val hasUserMessage = chat.any { it.role == Role.USER }
    val showStage = !hasUserMessage && !state.running

    val mood = when {
        listening -> BlackyMood.LISTENING
        state.running -> BlackyMood.THINKING
        speaking -> BlackyMood.SPEAKING
        else -> BlackyMood.IDLE
    }

    LaunchedEffect(chat.size, state.running) {
        if (chat.size > 1) listState.animateScrollToItem(chat.size - 1)
    }

    fun send() {
        val t = input.trim()
        if (t.isEmpty()) return
        app.agent.submit(t)
        input = ""
    }

    Column(Modifier.fillMaxSize().imePadding()) {

        Box(Modifier.weight(1f).fillMaxWidth()) {
            // ── 빈 화면: 가운데 블래키 ──
            androidx.compose.animation.AnimatedVisibility(
                visible = showStage,
                enter = fadeIn(tween(380)) + scaleIn(initialScale = 0.92f, animationSpec = spring(dampingRatio = 0.82f, stiffness = 380f)),
                exit = fadeOut(tween(220)) + scaleOut(targetScale = 0.88f, animationSpec = tween(220)),
            ) {
                EmptyStage(
                    mood = mood,
                    usableCount = usableCount,
                    onSuggestion = { input = it },
                    onOpenModels = { go(Screen.MODELS) },
                )
            }

            // ── 대화 ──
            androidx.compose.animation.AnimatedVisibility(
                visible = !showStage,
                enter = fadeIn(tween(320)),
                exit = fadeOut(tween(180)),
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    itemsIndexed(chat) { index, item ->
                        MessageRow(item, if (index == chat.lastIndex) mood else BlackyMood.IDLE)
                    }
                }
            }
        }

        // ── 실행 중 카드 ──
        AnimatedVisibility(
            visible = state.running,
            enter = slideInVertically(spring(dampingRatio = 0.85f, stiffness = 400f)) { it / 2 } + fadeIn(tween(150)),
            exit = slideOutVertically(tween(180)) { it / 3 } + fadeOut(tween(140)),
        ) {
            RunningCard(activity)
        }

        // ── 승인 요청 ──
        AnimatedVisibility(
            visible = state.pendingApproval != null,
            enter = slideInVertically(spring(dampingRatio = 0.85f, stiffness = 400f)) { it / 2 } + fadeIn(tween(150)),
            exit = slideOutVertically(tween(180)) { it / 3 } + fadeOut(tween(140)),
        ) {
            ApprovalCard(activity)
        }

        // ── 질문 ──
        state.pendingQuestion?.let { q ->
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(NexusColors.Amber))
                Spacer(Modifier.width(8.dp))
                Text("블래키가 묻습니다 · $q", fontSize = 12.sp, color = NexusColors.Amber, maxLines = 2)
            }
        }

        // ── 입력 ──
        InputBar(
            value = input,
            onValueChange = { input = it },
            onSend = { send() },
            placeholder = when {
                state.pendingQuestion != null -> "질문에 답하기"
                state.running -> "작업이 끝날 때까지 기다려 주세요"
                else -> "NEXUS 에게 무엇이든 시켜 보세요"
            },
            listening = listening,
            partial = partial,
            running = state.running,
            hasQuestion = state.pendingQuestion != null,
            compact = !showStage,
            onMic = { if (listening) activity.stopListening() else activity.startListening() },
            onStop = { app.agent.stop() },
        )
    }
}

// ─────────────────────────── 빈 화면 (가운데 블래키) ───────────────────────────

@Composable
private fun EmptyStage(
    mood: BlackyMood,
    usableCount: Int,
    onSuggestion: (String) -> Unit,
    onOpenModels: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Blacky(size = 236.dp, mood = mood)
        Spacer(Modifier.height(10.dp))
        Text(
            when (mood) {
                BlackyMood.LISTENING -> "듣는 중…"
                BlackyMood.THINKING -> "생각하는 중…"
                BlackyMood.SPEAKING -> "말하는 중…"
                BlackyMood.IDLE -> "무엇이든 시켜 줘"
            },
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
            color = NexusColors.Text,
            letterSpacing = (-0.5).sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "말하거나 적으면 블래키가 태블릿을 직접 눌러서 끝까지 해",
            fontSize = 13.sp,
            color = NexusColors.Faint,
            textAlign = TextAlign.Center,
            lineHeight = 18.sp,
        )

        if (usableCount == 0) {
            Spacer(Modifier.height(16.dp))
            Row(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(NexusColors.Amber.copy(alpha = 0.12f))
                    .border(1.dp, NexusColors.Amber.copy(alpha = 0.35f), RoundedCornerShape(50))
                    .clickable { onOpenModels() }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("AI 키를 아직 안 넣었어 · 넣으러 가기", fontSize = 12.sp, color = NexusColors.Amber)
            }
        }

        Spacer(Modifier.height(26.dp))
        examples.chunked(2).forEach { row ->
            Row(
                Modifier.fillMaxWidth().padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                row.forEach { text ->
                    SuggestionCard(text, Modifier.weight(1f)) { onSuggestion(text) }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun SuggestionCard(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier
            .clip(shape)
            .background(NexusColors.Panel.copy(alpha = 0.7f))
            .border(1.dp, NexusColors.Line, shape)
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text,
            fontSize = 12.sp,
            color = NexusColors.Dim,
            lineHeight = 17.sp,
            maxLines = 3,
        )
    }
}

// ─────────────────────────── 대화 말풍선 ───────────────────────────

@Composable
private fun MessageRow(item: ChatItem, mood: BlackyMood) {
    val time = remember(item.time) { SimpleDateFormat("HH:mm", Locale.KOREAN).format(Date(item.time)) }
    when (item.role) {
        Role.USER -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Column(
                Modifier
                    .weight(1f, fill = false)
                    .widthIn(max = 560.dp)
                    .clip(RoundedCornerShape(22.dp, 22.dp, 8.dp, 22.dp))
                    .background(NexusColors.PanelHigh)
                    .border(1.dp, NexusColors.Line, RoundedCornerShape(22.dp, 22.dp, 8.dp, 22.dp))
                    .padding(horizontal = 15.dp, vertical = 11.dp),
                horizontalAlignment = Alignment.End,
            ) {
                SelectionContainer {
                    Text(item.text, color = NexusColors.Text, fontSize = 15.sp, lineHeight = 22.sp)
                }
                Spacer(Modifier.height(3.dp))
                Text(time, color = NexusColors.Faint, fontSize = 10.sp)
            }
        }

        Role.NEXUS -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Box(
                Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(NexusColors.Panel),
                contentAlignment = Alignment.Center,
            ) {
                BlackyAvatar(size = 30.dp, mood = mood)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f).padding(top = 3.dp)) {
                SelectionContainer {
                    Text(
                        item.text.ifBlank { "…" },
                        color = NexusColors.Text,
                        fontSize = 15.sp,
                        lineHeight = 23.sp,
                    )
                }
                Spacer(Modifier.height(5.dp))
                Text(
                    time + if (item.model.isNotBlank()) " · ${item.model}" else "",
                    color = NexusColors.Faint,
                    fontSize = 10.sp,
                )
            }
        }

        Role.SYSTEM -> Row(Modifier.fillMaxWidth()) {
            Row(
                Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(NexusColors.Amber.copy(alpha = 0.10f))
                    .border(1.dp, NexusColors.Amber.copy(alpha = 0.22f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 9.dp),
            ) {
                Text(item.text, color = NexusColors.Amber, fontSize = 13.sp, lineHeight = 19.sp)
            }
        }
    }
}

// ─────────────────────────── 실행 중 / 승인 ───────────────────────────

@Composable
private fun RunningCard(activity: MainActivity) {
    val app = activity.app
    val state by app.agent.state.collectAsState()
    val activeModel by app.router.active.collectAsState()
    val fraction = (state.stepNo.toFloat() / state.maxSteps.coerceAtLeast(1).toFloat()).coerceIn(0.02f, 1f)

    Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)) {
        GlassCard(accent = NexusColors.Cyan, corner = 20.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PulsingDot(NexusColors.Cyan)
                Spacer(Modifier.width(8.dp))
                Text(
                    "작업 중  ${state.stepNo}/${state.maxSteps}",
                    color = NexusColors.Cyan,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    (activeModel.ifBlank { state.activeModel }).take(26),
                    color = NexusColors.Faint,
                    fontSize = 11.sp,
                    maxLines = 1,
                )
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(NexusColors.Red.copy(alpha = 0.16f))
                        .clickable { app.agent.stop() },
                    contentAlignment = Alignment.Center,
                ) {
                    NexusIcon(NIcon.STOP, 14.dp, NexusColors.Red, filled = true)
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(state.status, color = NexusColors.Text, fontSize = 13.sp, maxLines = 3, lineHeight = 18.sp)
            Spacer(Modifier.height(10.dp))
            ThinProgress(fraction)
        }
    }
}

@Composable
private fun ApprovalCard(activity: MainActivity) {
    val app = activity.app
    val text = app.agent.state.collectAsState().value.pendingApproval
    if (text == null) return
    Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)) {
        GlassCard(accent = NexusColors.Amber, corner = 20.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(NexusColors.Amber))
                Spacer(Modifier.width(8.dp))
                Text("승인이 필요해", color = NexusColors.Amber, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(8.dp))
            Text(text, color = NexusColors.Text, fontSize = 13.sp, lineHeight = 19.sp)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(NexusColors.Cyan)
                        .clickable { app.agent.resolveApproval(true) }
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                ) {
                    Text("승인하고 실행", color = Color(0xFF00161B), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                PillButton("거부", accent = NexusColors.Red) { app.agent.resolveApproval(false) }
                Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
fun ThinProgress(fraction: Float) {
    val anim by animateFloatAsState(
        targetValue = fraction,
        animationSpec = spring(dampingRatio = 0.9f, stiffness = 180f),
        label = "progress",
    )
    Canvas(Modifier.fillMaxWidth().height(4.dp)) {
        val r = size.height / 2f
        drawRoundRect(NexusColors.LineStrong, size = size, cornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r))
        drawRoundRect(
            brush = Brush.horizontalGradient(listOf(NexusColors.Cyan, NexusColors.Violet)),
            size = androidx.compose.ui.geometry.Size(size.width * anim.coerceIn(0f, 1f), size.height),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r),
        )
    }
}

@Composable
private fun PulsingDot(color: Color) {
    val t by rememberInfiniteTransition(label = "pulse").animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "pulseAlpha",
    )
    Box(Modifier.size(9.dp).clip(CircleShape).background(color.copy(alpha = t)))
}

// ─────────────────────────── 입력창 ───────────────────────────

@Composable
private fun InputBar(
    value: String,
    onValueChange: (String) -> Unit,
    onSend: () -> Unit,
    placeholder: String,
    listening: Boolean,
    partial: String,
    running: Boolean,
    hasQuestion: Boolean,
    compact: Boolean,
    onMic: () -> Unit,
    onStop: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(28.dp)

    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp)) {
        AnimatedVisibility(visible = listening || partial.isNotBlank()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(NexusColors.Cyan.copy(alpha = 0.08f))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NexusIcon(NIcon.WAVE, 14.dp, NexusColors.Cyan)
                Spacer(Modifier.width(8.dp))
                Text(
                    partial.ifBlank { "듣고 있어…" },
                    color = NexusColors.Cyan,
                    fontSize = 13.sp,
                    maxLines = 2,
                )
            }
        }

        Row(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(NexusColors.Panel.copy(alpha = 0.94f))
                .border(
                    1.dp,
                    when {
                        focused -> NexusColors.Cyan.copy(alpha = 0.45f)
                        listening -> NexusColors.Cyan.copy(alpha = 0.35f)
                        else -> NexusColors.Line
                    },
                    shape,
                )
                .padding(start = 18.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.weight(1f).padding(vertical = if (compact) 10.dp else 9.dp),
                textStyle = TextStyle(color = NexusColors.Text, fontSize = 15.sp, lineHeight = 21.sp),
                cursorBrush = SolidColor(NexusColors.Cyan),
                maxLines = 5,
                interactionSource = interaction,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSend() }),
                decorationBox = { inner ->
                    Box {
                        if (value.isEmpty()) {
                            Text(placeholder, color = NexusColors.Faint, fontSize = 15.sp, maxLines = 1)
                        }
                        inner()
                    }
                },
            )
            Spacer(Modifier.width(6.dp))
            when {
                running && !hasQuestion -> RoundAction(NIcon.STOP, NexusColors.Red, filled = true) { onStop() }
                value.isNotBlank() -> RoundAction(NIcon.SEND, NexusColors.Cyan, filled = true) { onSend() }
                else -> RoundAction(NIcon.MIC, if (listening) NexusColors.Cyan else NexusColors.Dim, active = listening) { onMic() }
            }
        }
        if (!compact) {
            Spacer(Modifier.height(8.dp))
            Text(
                "NEXUS 는 결제·송금을 하지 않고, 전송·삭제는 네 승인을 받아",
                color = NexusColors.Faint,
                fontSize = 10.sp,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun RoundAction(icon: NIcon, tint: Color, filled: Boolean = false, active: Boolean = false, onClick: () -> Unit) {
    val pulse by rememberInfiniteTransition(label = "mic").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "micPulse",
    )
    val bg = when {
        filled && tint == NexusColors.Cyan -> tint
        filled -> tint.copy(alpha = 0.18f)
        else -> NexusColors.PanelHigh
    }
    Box(
        Modifier
            .size(42.dp)
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, tint.copy(alpha = if (active) 0.3f + 0.5f * pulse else 0.28f), CircleShape)
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        NexusIcon(
            icon,
            if (icon == NIcon.STOP) 15.dp else 19.dp,
            if (filled && tint == NexusColors.Cyan) Color(0xFF00161B) else tint,
            filled = filled,
        )
    }
}

// ─────────────────────────── 모델 선택 알약 ───────────────────────────

@Composable
fun ModelPill(activity: MainActivity) {
    val app = activity.app
    val ver by app.settings.version.collectAsState()
    val keyVer by app.secure.version.collectAsState()
    var open by remember { mutableStateOf(false) }
    val s = app.settings
    val chain = remember(ver, keyVer) {
        s.chain.filter { item -> app.catalog.provider(item.providerId)?.let { app.catalog.hasKey(it) } == true }
    }
    val label = if (s.routingMode == "single") {
        chain.firstOrNull { it.key == s.singleModelKey }?.let { app.catalog.labelFor(it) } ?: "모델"
    } else "자동 ${chain.count { it.enabled }}"

    Box {
        Row(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(NexusColors.Panel.copy(alpha = 0.8f))
                .border(1.dp, NexusColors.Line, RoundedCornerShape(50))
                .clickable { open = true }
                .padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NexusIcon(NIcon.MODEL, 12.dp, NexusColors.Cyan, filled = true)
            Spacer(Modifier.width(5.dp))
            Text(label.take(14), color = NexusColors.Dim, fontSize = 11.sp, maxLines = 1)
            NexusIcon(NIcon.CHEVRON, 12.dp, NexusColors.Faint)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text("자동 전환 · 한도에 걸리면 다음 모델", fontSize = 13.sp, fontWeight = FontWeight.SemiBold) },
                onClick = { s.routingMode = "auto"; open = false },
            )
            if (chain.isEmpty()) {
                DropdownMenuItem(
                    text = { Text("키를 넣은 모델이 없어 → AI 모델 화면", fontSize = 13.sp) },
                    onClick = { open = false },
                )
            }
            chain.forEach { item ->
                DropdownMenuItem(
                    text = { Text((if (item.vision) "👁 " else "") + app.catalog.labelFor(item).take(34), fontSize = 13.sp) },
                    onClick = { s.singleModelKey = item.key; s.routingMode = "single"; open = false },
                )
            }
        }
    }
}
