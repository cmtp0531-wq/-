package com.nexus.agent.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * NEXUS 디자인 시스템 (v1.0.2).
 * ChatGPT 앱처럼 정갈한 다크: #0D0D0D 바탕, #2F2F2F 말풍선·입력창, 무채색 중심.
 * 색은 상태 표시(성공·주의·오류)에만 아주 조금 쓴다.
 */
object NexusColors {
    val Bg = Color(0xFF0D0D0D)
    val BgDeep = Color(0xFF0A0A0A)
    val Panel = Color(0xFF171717)
    val PanelSoft = Color(0xFF141414)
    val PanelHigh = Color(0xFF2F2F2F)
    val Line = Color(0x14FFFFFF)
    val LineStrong = Color(0x24FFFFFF)
    val Text = Color(0xFFECECEC)
    val Dim = Color(0xFFB4B4B4)
    val Faint = Color(0xFF8A8A8A)
    /** 강조(선택된 알약·진행 바). ChatGPT 처럼 무채색 흰색 계열 */
    val Cyan = Color(0xFFEDEDED)
    val CyanDeep = Color(0xFF66D19E)
    val Violet = Color(0xFFB9A8FF)
    val Gold = Color(0xFFFFD429)
    val Green = Color(0xFF7BD8A4)
    val Amber = Color(0xFFE3B341)
    val Red = Color(0xFFF0736A)
}

private val scheme = darkColorScheme(
    primary = NexusColors.Text,
    onPrimary = Color(0xFF0D0D0D),
    secondary = NexusColors.Dim,
    onSecondary = Color(0xFF0D0D0D),
    background = NexusColors.Bg,
    onBackground = NexusColors.Text,
    surface = NexusColors.Panel,
    onSurface = NexusColors.Text,
    surfaceVariant = NexusColors.PanelHigh,
    onSurfaceVariant = NexusColors.Dim,
    surfaceContainer = NexusColors.Panel,
    surfaceContainerHigh = NexusColors.PanelHigh,
    surfaceContainerHighest = NexusColors.PanelHigh,
    outline = NexusColors.LineStrong,
    error = NexusColors.Red,
)

@Composable
fun NexusTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, content = content)
}

/** 화면 바탕: 단색에 가까운 짙은 회색 (번쩍이는 광원 없음). */
@Composable
fun NexusBackground(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().background(NexusColors.Bg))
}

/** 카드: 테두리·그라데이션 없는 평평한 #171717 블록. */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    corner: Dp = 20.dp,
    accent: Color? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(corner)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(NexusColors.Panel)
            .padding(16.dp),
        content = content,
    )
}

/** 설정 화면용: 작은 라벨 + 카드. */
@Composable
fun SectionCard(title: String, subtitle: String? = null, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    GroupLabel(title)
    GlassCard(modifier = modifier.padding(bottom = 16.dp)) {
        if (subtitle != null) {
            Text(subtitle, fontSize = 12.sp, color = NexusColors.Faint, lineHeight = 17.sp)
            Spacer(Modifier.height(10.dp))
        }
        content()
    }
}

/** 섹션 위 작은 라벨. */
@Composable
fun GroupLabel(text: String) {
    Text(
        text,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        color = NexusColors.Faint,
        modifier = Modifier.padding(start = 4.dp, bottom = 8.dp, top = 2.dp),
    )
}

@Composable
fun Badge(text: String, color: Color) {
    Box(
        Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(text, color = color, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}

/** 작은 상태 점. */
@Composable
fun StatusDot(on: Boolean, label: String? = null, color: Color? = null) {
    val c = color ?: if (on) NexusColors.Green else NexusColors.Faint
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        val t by rememberInfiniteTransition(label = "dot").animateFloat(
            initialValue = 0.55f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "dotAlpha",
        )
        Box(
            Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(if (on) c.copy(alpha = 0.5f + 0.5f * t) else c)
        )
        if (label != null) Text(label, fontSize = 12.sp, color = NexusColors.Dim)
    }
}

/** 알약형 칩. 선택되면 흰 바탕 + 검은 글씨 (ChatGPT 칩 스타일). */
@Composable
fun PillButton(
    text: String,
    selected: Boolean = false,
    enabled: Boolean = true,
    accent: Color = NexusColors.Cyan,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(50)
    val bg = when {
        !enabled -> NexusColors.Panel
        selected -> NexusColors.Text
        else -> NexusColors.PanelHigh
    }
    val fg = when {
        !enabled -> NexusColors.Faint
        selected -> Color(0xFF0D0D0D)
        else -> NexusColors.Text
    }
    Box(
        Modifier
            .clip(shape)
            .background(bg)
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = fg, fontSize = 13.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
    }
}

/** 화면 제목. */
@Composable
fun ScreenTitle(title: String, subtitle: String? = null) {
    Column(Modifier.padding(top = 6.dp, bottom = 16.dp)) {
        Text(title, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = NexusColors.Text)
        if (subtitle != null) {
            Spacer(Modifier.height(4.dp))
            Text(subtitle, fontSize = 13.sp, color = NexusColors.Faint, lineHeight = 18.sp)
        }
    }
}

@Composable
fun KeyValueRow(label: String, value: String, valueColor: Color = NexusColors.Text) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.Top) {
        Text(label, Modifier.width(104.dp), fontSize = 13.sp, color = NexusColors.Faint)
        Text(value, Modifier.weight(1f), fontSize = 13.sp, color = valueColor, lineHeight = 18.sp)
    }
}

@Composable
fun Divider() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(NexusColors.Line))
}

@Composable
fun SwitchRow(
    title: String,
    sub: String? = null,
    value: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, fontSize = 14.sp, color = if (enabled) NexusColors.Text else NexusColors.Faint)
            if (sub != null) {
                Spacer(Modifier.height(2.dp))
                Text(sub, fontSize = 12.sp, color = NexusColors.Faint, lineHeight = 16.sp)
            }
        }
        NexusSwitch(checked = value, enabled = enabled, onCheckedChange = onChange)
    }
}
