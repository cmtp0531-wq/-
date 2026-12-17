package com.nexus.agent.ui

import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.nexus.agent.ai.ChainItem
import com.nexus.agent.ai.CustomProvider
import com.nexus.agent.ai.ModelInfo
import com.nexus.agent.ai.Provider
import com.nexus.agent.ai.Providers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun ModelsScreen(activity: MainActivity) {
    val app = activity.app
    val ver by app.settings.version.collectAsState()
    val keyVer by app.secure.version.collectAsState()
    val status by app.router.status.collectAsState()
    val scope = rememberCoroutineScope()
    var picker by remember { mutableStateOf<Provider?>(null) }
    var testResult by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    var showGuide by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }

    val s = app.settings
    val chain = remember(ver) { s.chain }
    val providers = remember(ver) { app.catalog.allProviders() }
    @Suppress("UNUSED_VARIABLE") val k = keyVer

    Box(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Column(Modifier.fillMaxSize().navigationBarsPadding().verticalScroll(rememberScrollState())) {
            ScreenTitle("AI 모델", "무료 AI 를 여러 개 묶어서 써. 한 곳이 막히면 다음 모델로 넘어가.")

            // ── 작동 방식 ──
            SectionCard("작동 방식", null) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PillButton("자동 전환", s.routingMode == "auto", accent = NexusColors.Cyan) { s.routingMode = "auto" }
                    PillButton("단일 모델", s.routingMode == "single", accent = NexusColors.Cyan) {
                        if (s.singleModelKey.isBlank()) chain.firstOrNull { it.enabled }?.let { s.singleModelKey = it.key }
                        s.routingMode = "single"
                    }
                    Spacer(Modifier.weight(1f))
                    PillButton(if (showGuide) "안내 닫기" else "무료 한도 안내") { showGuide = !showGuide }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    if (s.routingMode == "auto") "위에서부터 시도하고, 한도(429)·오류가 나면 그 모델을 잠시 쉬게 한 뒤 바로 다음 모델로 넘어가."
                    else "아래에서 고른 모델 하나만 써.",
                    fontSize = 12.sp,
                    color = NexusColors.Faint,
                    lineHeight = 17.sp,
                )
                if (showGuide) {
                    Spacer(Modifier.height(10.dp))
                    Divider()
                    Spacer(Modifier.height(10.dp))
                    GuideRow("Google Gemini", "정확도 최고 · 화면 이미지 분석", "Flash 하루 ~20회, Lite ~500회")
                    GuideRow("NVIDIA NIM", "오픈 모델 다수 · 비전 있음", "분당 ~40회")
                    GuideRow("Groq", "가장 빠름 · 텍스트 전용", "분당 30회")
                    GuideRow("OpenRouter", "무료 모델 자동 선택 · 비전", "분당 20회 · 하루 50회")
                    GuideRow("Mistral", "한국어 무난 · 비전", "Free 모드")
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "추천: Gemini(정확도) + NVIDIA(한도) + Groq(속도). 👁 는 화면 이미지를 볼 수 있는 모델이야.",
                        fontSize = 11.sp,
                        color = NexusColors.Dim,
                        lineHeight = 16.sp,
                    )
                }
            }

            // ── 체인 ──
            SectionCard("모델 순서", "위에 있을수록 먼저 써. 키가 없는 회사는 건너뛴다.") {
                chain.forEachIndexed { idx, item ->
                    val p = app.catalog.provider(item.providerId)
                    val hasKey = p != null && app.catalog.hasKey(p)
                    val st = status[item.key]
                    val usage = s.usageToday(item.key)
                    ChainRow(
                        idx = idx,
                        label = app.catalog.labelFor(item),
                        modelId = item.modelId,
                        vision = item.vision,
                        enabled = item.enabled,
                        hasKey = hasKey,
                        single = s.routingMode == "single",
                        selectedSingle = s.singleModelKey == item.key,
                        usage = usage,
                        lastMs = st?.lastMs ?: 0L,
                        cooldownSec = if (st != null && st.cooldownUntil > now) (st.cooldownUntil - now) / 1000 else 0,
                        lastError = st?.lastError.orEmpty(),
                        testLine = testResult[item.key],
                        canUp = idx > 0,
                        canDown = idx < chain.lastIndex,
                        onToggle = { on -> s.chain = chain.toMutableList().also { it[idx] = item.copy(enabled = on) } },
                        onPickSingle = { s.singleModelKey = item.key },
                        onVision = { s.chain = chain.toMutableList().also { it[idx] = item.copy(vision = !item.vision) } },
                        onUp = { s.chain = chain.toMutableList().also { l -> val t = l[idx - 1]; l[idx - 1] = l[idx]; l[idx] = t } },
                        onDown = { s.chain = chain.toMutableList().also { l -> val t = l[idx + 1]; l[idx + 1] = l[idx]; l[idx] = t } },
                        onRemove = { s.chain = chain.filterIndexed { i, _ -> i != idx } },
                        onTest = {
                            testResult = testResult + (item.key to "시험 중…")
                            scope.launch { val r = app.router.test(item); testResult = testResult + (item.key to r) }
                        },
                    )
                    if (idx < chain.lastIndex) Spacer(Modifier.height(8.dp))
                }
                if (chain.isEmpty()) Text("모델이 하나도 없어. 아래에서 제공업체를 골라 추가해.", fontSize = 12.sp, color = NexusColors.Faint)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PillButton("추천 순서로 초기화") { s.chain = Providers.recommendedChain() }
                    PillButton("쉬는 중 해제") { app.router.resetCooldowns() }
                }
            }

            GroupLabel("제공업체 · API 키")
            Text(
                "키는 이 기기 안에 Android Keystore 로 암호화해서 저장되고 APK 에는 들어가지 않아.",
                fontSize = 11.sp,
                color = NexusColors.Faint,
                modifier = Modifier.padding(start = 6.dp, bottom = 10.dp),
            )
            providers.forEach { p ->
                ProviderCard(activity, p, onPick = { picker = p }, onAddManual = { id ->
                    if (id.isNotBlank() && s.chain.none { it.providerId == p.id && it.modelId == id }) {
                        s.chain = s.chain + ChainItem(p.id, id, Providers.guessVision(p.id, id))
                    }
                })
            }
            CustomProviderCard(activity)
            Spacer(Modifier.height(30.dp))
        }
    }

    picker?.let { p ->
        ModelPickerDialog(activity, p, onDismiss = { picker = null }, onAdd = { m ->
            val cur = app.settings.chain
            if (cur.none { it.providerId == p.id && it.modelId == m.id }) {
                app.settings.chain = cur + ChainItem(p.id, m.id, m.vision)
                activity.toast("추가됨: ${m.id}")
            } else activity.toast("이미 목록에 있습니다")
        })
    }
}

@Composable
private fun GuideRow(name: String, good: String, limit: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(name, Modifier.width(104.dp), fontSize = 12.sp, color = NexusColors.Text, fontWeight = FontWeight.Medium)
        Text(good, Modifier.weight(1f), fontSize = 11.sp, color = NexusColors.Faint, lineHeight = 15.sp)
        Text(limit, Modifier.weight(1f), fontSize = 11.sp, color = NexusColors.Cyan.copy(alpha = 0.8f), lineHeight = 15.sp)
    }
}

/** 모델 체인 한 줄. */
@Composable
private fun ChainRow(
    idx: Int,
    label: String,
    modelId: String,
    vision: Boolean,
    enabled: Boolean,
    hasKey: Boolean,
    single: Boolean,
    selectedSingle: Boolean,
    usage: Int,
    lastMs: Long,
    cooldownSec: Long,
    lastError: String,
    testLine: String?,
    canUp: Boolean,
    canDown: Boolean,
    onToggle: (Boolean) -> Unit,
    onPickSingle: () -> Unit,
    onVision: () -> Unit,
    onUp: () -> Unit,
    onDown: () -> Unit,
    onRemove: () -> Unit,
    onTest: () -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(NexusColors.PanelSoft.copy(alpha = 0.9f))
            .border(1.dp, if (selectedSingle) NexusColors.Cyan.copy(alpha = 0.3f) else NexusColors.Line, shape)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${idx + 1}", fontSize = 11.sp, color = NexusColors.Faint, modifier = Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = NexusColors.Text, maxLines = 1)
                    if (vision) Badge("👁", NexusColors.Violet)
                    if (!hasKey) Badge("키 없음", NexusColors.Red)
                    if (cooldownSec > 0) Badge("쉬는 중 ${cooldownSec}s", NexusColors.Amber)
                }
                Text(
                    "$modelId · 오늘 ${usage}회" + if (lastMs > 0) " · 최근 ${"%.1f".format(lastMs / 1000.0)}초" else "",
                    fontSize = 10.sp,
                    color = NexusColors.Faint,
                    maxLines = 1,
                )
            }
            if (single) {
                Box(
                    Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .border(1.5.dp, if (selectedSingle) NexusColors.Cyan else NexusColors.LineStrong, CircleShape)
                        .clickable { onPickSingle() },
                    contentAlignment = Alignment.Center,
                ) {
                    if (selectedSingle) Box(Modifier.size(12.dp).clip(CircleShape).background(NexusColors.Cyan))
                }
            } else {
                NexusSwitch(checked = enabled, onCheckedChange = onToggle)
            }
        }
        if (lastError.isNotBlank()) {
            Text("최근 오류: ${lastError.take(120)}", fontSize = 10.sp, color = NexusColors.Amber.copy(alpha = 0.85f), modifier = Modifier.padding(top = 6.dp))
        }
        testLine?.let {
            Text(it, fontSize = 10.sp, color = if (it.startsWith("성공")) NexusColors.Green else NexusColors.Red, modifier = Modifier.padding(top = 4.dp))
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            PillButton("시험", enabled = hasKey) { onTest() }
            PillButton(if (vision) "비전 켜짐" else "비전 꺼짐", selected = vision, accent = NexusColors.Violet) { onVision() }
            Spacer(Modifier.weight(1f))
            IconCircle(NIcon.CHEVRON, 28.dp, 13.dp, tint = NexusColors.Faint, enabled = canUp, rotate = 180f) { onUp() }
            IconCircle(NIcon.CHEVRON, 28.dp, 13.dp, tint = NexusColors.Faint, enabled = canDown) { onDown() }
            IconCircle(NIcon.CLOSE, 28.dp, 12.dp, tint = NexusColors.Red) { onRemove() }
        }
    }
}

@Composable
private fun ProviderCard(activity: MainActivity, p: Provider, onPick: () -> Unit, onAddManual: (String) -> Unit) {
    val app = activity.app
    val keyVer by app.secure.version.collectAsState()
    var keyInput by remember(p.id) { mutableStateOf("") }
    var manual by remember(p.id) { mutableStateOf("") }
    val hasKey = remember(keyVer, p.id) { app.catalog.hasKey(p) && (!p.needsKey || app.secure.has("key_${p.id}")) }
    val masked = remember(keyVer, p.id) { app.secure.masked("key_${p.id}") }

    GroupLabel(p.name + if (p.custom) " · 직접 추가" else "")
    GlassCard(Modifier.padding(bottom = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (hasKey && masked.isNotBlank()) Badge("키 저장됨 $masked", NexusColors.Green)
            else if (p.needsKey) Badge("키 없음", NexusColors.Red)
            else Badge("키 없이 사용 가능", NexusColors.Green)
            Spacer(Modifier.weight(1f))
            Text(p.baseUrl.removePrefix("https://"), fontSize = 10.sp, color = NexusColors.Faint, maxLines = 1)
        }
        if (p.freeNote.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(p.freeNote, fontSize = 11.sp, color = NexusColors.Faint, lineHeight = 16.sp)
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            KeyField(keyInput, { keyInput = it }, if (hasKey) "새 키로 바꾸려면 입력" else "API 키 붙여넣기", Modifier.weight(1f), keyboardType = KeyboardType.Ascii)
            Spacer(Modifier.width(6.dp))
            PillButton("저장", enabled = keyInput.isNotBlank(), accent = NexusColors.Cyan) {
                app.catalog.setKey(p.id, keyInput); keyInput = ""; app.router.resetCooldowns(); activity.toast("${p.name} 키 저장")
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (p.keyUrl.isNotBlank()) {
                PillButton("키 발급") {
                    runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(p.keyUrl))) }
                }
            }
            PillButton("모델 목록") { onPick() }
            Spacer(Modifier.weight(1f))
            if (app.secure.has("key_${p.id}")) {
                PillButton("키 삭제", accent = NexusColors.Red) { app.catalog.setKey(p.id, null) }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            KeyField(manual, { manual = it }, "모델 ID 직접 입력 (예: ${p.defaultModels.firstOrNull()?.id ?: "model-name"})", Modifier.weight(1f), keyboardType = KeyboardType.Ascii)
            Spacer(Modifier.width(6.dp))
            PillButton("추가", enabled = manual.isNotBlank(), accent = NexusColors.Cyan) { onAddManual(manual); manual = "" }
        }
        if (p.custom) {
            Spacer(Modifier.height(8.dp))
            PillButton("이 제공업체 삭제", accent = NexusColors.Red) {
                app.settings.customProviders = app.settings.customProviders.filterNot { it.id == p.id }
                app.settings.chain = app.settings.chain.filterNot { it.providerId == p.id }
            }
        }
    }
}

@Composable
private fun KeyField(
    value: String,
    onChange: (String) -> Unit,
    hint: String,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    val shape = RoundedCornerShape(14.dp)
    BasicTextField(
        value = value,
        onValueChange = onChange,
        // 값이 비어 있을 때도 히트 영역이 박스 전체가 되도록 폭을 꽉 채운다.
        modifier = modifier.fillMaxWidth(),
        singleLine = true,
        textStyle = TextStyle(color = NexusColors.Text, fontSize = 12.sp),
        cursorBrush = SolidColor(NexusColors.Cyan),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        decorationBox = { inner ->
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(NexusColors.Panel)
                    .border(1.dp, NexusColors.Line, shape)
                    .padding(horizontal = 12.dp, vertical = 11.dp),
            ) {
                if (value.isEmpty()) {
                    Text(hint, color = NexusColors.Faint, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                inner()
            }
        },
    )
}

@Composable
private fun CustomProviderCard(activity: MainActivity) {
    val app = activity.app
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    GroupLabel("직접 추가")
    GlassCard(Modifier.padding(bottom = 12.dp)) {
        Text(
            "Cloudflare Workers AI, Together, 내 PC 의 Ollama·LM Studio 처럼 /v1/chat/completions 형식이면 다 연결돼.",
            fontSize = 11.sp,
            color = NexusColors.Faint,
            lineHeight = 16.sp,
        )
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            KeyField(name, { name = it }, "이름 (예: 내 PC Ollama)", Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            KeyField(url, { url = it.trim() }, "기본 주소 (…/v1 까지)", Modifier.weight(1f), keyboardType = KeyboardType.Uri)
        }
        Spacer(Modifier.height(10.dp))
        PillButton("제공업체 추가", enabled = name.isNotBlank() && url.startsWith("http"), accent = NexusColors.Cyan) {
            val id = "custom_" + System.currentTimeMillis()
            app.settings.customProviders = app.settings.customProviders + CustomProvider(id, name.trim(), url.trimEnd('/'))
            name = ""; url = ""
            activity.toast("추가됨. 아래에서 키(필요하면)와 모델을 넣어.")
        }
    }
}

@Composable
private fun ModelPickerDialog(activity: MainActivity, p: Provider, onDismiss: () -> Unit, onAdd: (ModelInfo) -> Unit) {
    val app = activity.app
    val scope = rememberCoroutineScope()
    var models by remember(p.id) { mutableStateOf(app.catalog.models(p.id)) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var freeOnly by remember { mutableStateOf(p.id == "openrouter") }
    var visionOnly by remember { mutableStateOf(false) }

    fun refresh() {
        loading = true; error = ""
        scope.launch {
            try {
                models = app.catalog.refresh(p.id)
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
            } finally {
                loading = false
            }
        }
    }
    LaunchedEffect(p.id) {
        if (app.catalog.catalogFetchedAt(p.id) == 0L && app.catalog.hasKey(p)) refresh()
    }

    val shown = models.filter {
        (query.isBlank() || it.id.contains(query, true) || it.label.contains(query, true)) &&
            (!freeOnly || it.free != false) && (!visionOnly || it.vision)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("닫기") } },
        dismissButton = { TextButton(enabled = !loading, onClick = { refresh() }) { Text("새로 불러오기") } },
        title = { Text("${p.name} 모델 (${shown.size}/${models.size})") },
        text = {
            Column {
                if (!app.catalog.hasKey(p)) {
                    Text("키를 먼저 저장해야 최신 목록을 불러올 수 있어. 지금은 기본 목록이야.", color = NexusColors.Amber, fontSize = 12.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PillButton("무료만", freeOnly, accent = NexusColors.Green) { freeOnly = !freeOnly }
                    PillButton("비전만", visionOnly, accent = NexusColors.Violet) { visionOnly = !visionOnly }
                    if (loading) Text("불러오는 중…", fontSize = 11.sp, color = NexusColors.Cyan)
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    KeyField(query, { query = it }, "검색 (예: flash, llama, qwen)", Modifier.weight(1f))
                }
                if (error.isNotBlank()) Text("불러오기 실패: $error", color = NexusColors.Red, fontSize = 11.sp)
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 380.dp)) {
                    items(shown, key = { it.id }) { m ->
                        val shape = RoundedCornerShape(14.dp)
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 3.dp)
                                .clip(shape)
                                .background(NexusColors.Panel)
                                .border(1.dp, NexusColors.Line, shape)
                                .clickable { onAdd(m) }
                                .padding(10.dp)
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(m.label, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.weight(1f, fill = false))
                                if (m.free == true) Badge("무료", NexusColors.Green)
                                if (m.vision) Badge("👁", NexusColors.Violet)
                                if (m.context > 0) Badge("${m.context / 1000}K", NexusColors.Dim)
                            }
                            Text(m.id, fontSize = 10.sp, color = NexusColors.Faint)
                            if (m.note.isNotBlank()) Text(m.note, fontSize = 10.sp, color = NexusColors.Faint, maxLines = 2)
                        }
                    }
                }
            }
        },
    )
}
