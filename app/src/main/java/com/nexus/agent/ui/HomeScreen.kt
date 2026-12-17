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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
            androidx.compose.animation.AnimatedVisibility(
                visible = showStage,
                enter = fadeIn(tween(320)) + scaleIn(initialScale = 0.94f, animationSpec = spring(dampingRatio = 0.85f, stiffness = 380f)),
                exit = fadeOut(tween(200)) + scaleOut(targetScale = 0.9f, animationSpec = tween(200)),
            ) {
                EmptyStage(
                    mood = mood,
                    usableCount = usableCount,
                    onSuggestion = { input = it },
                    onOpenModels = { go(Screen.MODELS) },
                )
            }

            androidx.compose.animation.AnimatedVisibility(
                visible = !showStage,
                enter = fadeIn(tween(280)),
                exit = fadeOut(tween(160)),
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    itemsIndexed(chat) { index, item ->
                        MessageRow(item, if (index == chat.lastIndex) mood else BlackyMood.IDLE)
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = state.running,
            enter = slideInVertically(spring(dampingRatio = 0.9f, stiffness = 420f)) { it / 2 } + fadeIn(tween(140)),
            exit = slideOutVertically(tween(160)) { it / 3 } + fadeOut(tween(120)),
        ) {
            RunningRow(activity)
        }

        AnimatedVisibility(
            visible = state.pendingApproval != null,
            enter = slideInVertically(spring(dampingRatio = 0.9f, stiffness = 420f)) { it / 2 } + fadeIn(tween(140)),
            exit = slideOutVertically(tween(160)) { it / 3 } + fadeOut(tween(120)),
        ) {
            ApprovalRow(activity)
        }

        state.pendingQuestion?.let { q ->
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("블래키 · ", fontSize = 12.sp, color = NexusColors.Faint)
                Text(q, fontSize = 12.sp, color = NexusColors.Text, maxLines = 2)
            }
        }

        InputBar(
            value = input,
            onValueChange = { input = it },
            onSend = { send() },
            placeholder = when {
                state.pendingQuestion != null -> "답을 입력해 줘"
                state.running -> "작업 중…"
                else -> "NEXUS 에게 무엇이든 시켜 봐"
            },
            listening = listening,
            partial = partial,
            running = state.running,
            hasQuestion = state.pendingQuestion != null,
            onMic = { if (listening) activity.stopListening() else activity.startListening() },
            onStop = { app.agent.stop() },
        )
    }
}

// ─────────────────────────── 빈 화면: 가운데 블래키 ───────────────────────────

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
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Blacky(size = 168.dp, mood = mood)
        Spacer(Modifier.height(18.dp))
        Text(
            when (mood) {
                BlackyMood.LISTENING -> "듣고 있어"
                BlackyMood.THINKING -> "생각하는 중"
                BlackyMood.SPEAKING -> "말하는 중"
                BlackyMood.IDLE -> "무엇을 도와줄까?"
            },
            fontSize = 22.sp,
            fontWeight = FontWeight.SemiBold,
            color = NexusColors.Text,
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
            Spacer(Modifier.height(14.dp))
            PillButton("AI 키 넣으러 가기", accent = NexusColors.Amber) { onOpenModels() }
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
    Row(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(NexusColors.Panel)
            .clickable { onClick() }
            .padding(horizontal = 13.dp, vertical = 12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(text, fontSize = 12.sp, color = NexusColors.Dim, lineHeight = 17.sp, maxLines = 3)
    }
}

// ─────────────────────────── 말풍선 ───────────────────────────

@Composable
private fun MessageRow(item: ChatItem, mood: BlackyMood) {
    val time = remember(item.time) { SimpleDateFormat("HH:mm", Locale.KOREAN).format(Date(item.time)) }
    when (item.role) {
        Role.USER -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Column(
                Modifier
                    .weight(1f, fill = false)
                    .widthIn(max = 560.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(NexusColors.PanelHigh)
                    .padding(horizontal = 16.dp, vertical = 11.dp),
            ) {
                SelectionContainer {
                    Text(item.text, color = NexusColors.Text, fontSize = 15.sp, lineHeight = 22.sp)
                }
            }
        }

        Role.NEXUS -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            BlackyAvatar(size = 26.dp, mood = mood)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f).padding(top = 2.dp)) {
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

        Role.SYSTEM -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Box(Modifier.padding(top = 8.dp).size(6.dp).clip(CircleShape).background(NexusColors.Amber))
            Spacer(Modifier.width(10.dp))
            Text(item.text, color = NexusColors.Dim, fontSize = 13.sp, lineHeight = 19.sp)
        }
    }
}

// ─────────────────────────── 실행 중 / 승인 ───────────────────────────

@Composable
private fun RunningRow(activity: MainActivity) {
    val app = activity.app
    val state by app.agent.state.collectAsState()
    val activeModel by app.router.active.collectAsState()
    val fraction = (state.stepNo.toFloat() / state.maxSteps.coerceAtLeast(1).toFloat()).coerceIn(0.02f, 1f)

    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PulsingDot()
            Spacer(Modifier.width(8.dp))
            Text("${state.stepNo}/${state.maxSteps}", fontSize = 12.sp, color = NexusColors.Dim)
            Spacer(Modifier.width(8.dp))
            Text(
                state.status,
                fontSize = 13.sp,
                color = NexusColors.Text,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(NexusColors.PanelHigh)
                    .clickable { app.agent.stop() },
                contentAlignment = Alignment.Center,
            ) {
                NexusIcon(NIcon.STOP, 13.dp, NexusColors.Text, filled = true)
            }
        }
        Spacer(Modifier.height(4.dp))
        if (activeModel.isNotBlank() || state.activeModel.isNotBlank()) {
            Text(
                (activeModel.ifBlank { state.activeModel }).take(30),
                fontSize = 10.sp,
                color = NexusColors.Faint,
                maxLines = 1,
            )
            Spacer(Modifier.height(4.dp))
        }
        ThinProgress(fraction)
    }
}

@Composable
private fun ApprovalRow(activity: MainActivity) {
    val app = activity.app
    val text = app.agent.state.collectAsState().value.pendingApproval
    if (text == null) return
    GlassCard(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
        Text("승인이 필요해", color = NexusColors.Amber, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text(text, color = NexusColors.Text, fontSize = 13.sp, lineHeight = 19.sp)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(NexusColors.Text)
                    .clickable { app.agent.resolveApproval(true) }
                    .padding(horizontal = 16.dp, vertical = 9.dp),
            ) {
                Text("승인하고 실행", color = Color(0xFF0D0D0D), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            PillButton("거부") { app.agent.resolveApproval(false) }
        }
    }
}

@Composable
fun ThinProgress(fraction: Float) {
    val anim by animateFloatAsState(
        targetValue = fraction,
        animationSpec = spring(dampingRatio = 0.9f, stiffness = 200f),
        label = "progress",
    )
    Canvas(Modifier.fillMaxWidth().height(3.dp)) {
        val r = size.height / 2f
        drawRoundRect(NexusColors.LineStrong, size = size, cornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r))
        drawRoundRect(
            color = NexusColors.Text,
            size = androidx.compose.ui.geometry.Size(size.width * anim.coerceIn(0f, 1f), size.height),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r),
        )
    }
}

@Composable
private fun PulsingDot() {
    val t by rememberInfiniteTransition(label = "pulse").animateFloat(
        initialValue = 0.3f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "pulseAlpha",
    )
    Box(Modifier.size(8.dp).clip(CircleShape).background(NexusColors.Text.copy(alpha = t)))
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
    onMic: () -> Unit,
    onStop: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(26.dp)

    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp)) {
        AnimatedVisibility(visible = listening || partial.isNotBlank()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(NexusColors.Panel)
                    .padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NexusIcon(NIcon.WAVE, 14.dp, NexusColors.Dim)
                Spacer(Modifier.width(8.dp))
                Text(partial.ifBlank { "듣고 있어…" }, color = NexusColors.Dim, fontSize = 13.sp, maxLines = 2)
            }
        }

        Row(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(NexusColors.PanelHigh)
                .padding(start = 18.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                textStyle = TextStyle(color = NexusColors.Text, fontSize = 15.sp, lineHeight = 21.sp),
                cursorBrush = SolidColor(NexusColors.Text),
                maxLines = 5,
                interactionSource = interaction,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSend() }),
                decorationBox = { inner ->
                    // 위아래 여백까지 포함해 입력창 어디를 눌러도 포커스가 잡힌다.
                    Box(Modifier.fillMaxWidth().padding(vertical = 11.dp)) {
                        if (value.isEmpty()) {
                            Text(placeholder, color = NexusColors.Faint, fontSize = 15.sp, maxLines = 1)
                        }
                        inner()
                    }
                },
            )
            Spacer(Modifier.width(4.dp))
            when {
                running && !hasQuestion -> RoundAction(NIcon.STOP, filled = true) { onStop() }
                value.isNotBlank() -> RoundAction(NIcon.SEND, filled = true) { onSend() }
                else -> RoundAction(NIcon.MIC, tint = if (listening) NexusColors.Text else NexusColors.Dim) { onMic() }
            }
        }
    }
}

/** 오른쪽 동그란 버튼: 보내기는 흰 원 + 검은 화살표. */
@Composable
private fun RoundAction(icon: NIcon, tint: Color = NexusColors.Dim, filled: Boolean = false, onClick: () -> Unit) {
    val bg = if (filled) NexusColors.Text else Color.Transparent
    val fg = if (filled) Color(0xFF0D0D0D) else tint
    Box(
        Modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(bg)
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        NexusIcon(icon, if (icon == NIcon.STOP) 13.dp else 18.dp, fg, filled = filled)
    }
}

// ─────────────────────────── 모델 선택 ───────────────────────────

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
                .clickable { open = true }
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label.take(16), color = NexusColors.Dim, fontSize = 13.sp, maxLines = 1)
            Spacer(Modifier.width(2.dp))
            NexusIcon(NIcon.CHEVRON, 13.dp, NexusColors.Faint)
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
