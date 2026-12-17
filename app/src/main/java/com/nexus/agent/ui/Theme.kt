package com.nexus.agent.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * NEXUS 1.0.1 디자인 시스템.
 * ChatGPT 같은 깊은 다크 배경 + 유리질 패널 + 시안/은빛 포인트.
 */
object NexusColors {
    val Bg = Color(0xFF0A0A0C)
    val BgDeep = Color(0xFF070708)
    val Panel = Color(0xFF18181D)
    val PanelSoft = Color(0xFF131317)
    val PanelHigh = Color(0xFF202027)
    val Line = Color(0x14FFFFFF)      // 흰색 8%
    val LineStrong = Color(0x26FFFFFF) // 흰색 15%
    val Text = Color(0xFFF3F4F8)
    val Dim = Color(0xFF9B9BA7)
    val Faint = Color(0xFF6A6A76)
    val Cyan = Color(0xFF5BE7F5)
    val CyanDeep = Color(0xFF22D3EE)
    val Violet = Color(0xFFA78BFA)
    val Gold = Color(0xFFFFD429)
    val Green = Color(0xFF4ADE80)
    val Amber = Color(0xFFFBBF24)
    val Red = Color(0xFFFF6B6B)
}

private val scheme = darkColorScheme(
    primary = NexusColors.Cyan,
    onPrimary = Color(0xFF00161B),
    secondary = NexusColors.Violet,
    onSecondary = Color(0xFF14092E),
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

/** 화면 맨 뒤: 깊은 검정 + 아주 옅은 시안·보라 빛무리. */
@Composable
fun NexusBackground(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().background(Brush.verticalGradient(listOf(NexusColors.Bg, NexusColors.BgDeep)))) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val r1 = size.maxDimension * 0.62f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(NexusColors.Cyan.copy(alpha = 0.09f), Color.Transparent),
                    center = Offset(w * 0.78f, h * 0.02f),
                    radius = r1,
                ),
                radius = r1,
                center = Offset(w * 0.78f, h * 0.02f),
            )
            val r2 = size.maxDimension * 0.55f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(NexusColors.Violet.copy(alpha = 0.06f), Color.Transparent),
                    center = Offset(w * 0.06f, h * 0.92f),
                    radius = r2,
                ),
                radius = r2,
                center = Offset(w * 0.06f, h * 0.92f),
            )
        }
    }
}

/** 유리질 카드: 반투명 패널 + 미세 보더 + 위쪽이 살짝 밝은 그라데이션. */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    corner: Dp = 22.dp,
    accent: Color? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(corner)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(NexusColors.PanelHigh.copy(alpha = 0.92f), NexusColors.PanelSoft.copy(alpha = 0.96f))
                )
            )
            .border(1.dp, accent?.copy(alpha = 0.35f) ?: NexusColors.Line, shape)
            .padding(16.dp),
        content = content,
    )
}

/** 설정 화면용: 제목 한 줄 + 설명 + 내용. */
@Composable
fun SectionCard(title: String, subtitle: String? = null, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    GroupLabel(title)
    GlassCard(modifier = modifier.padding(bottom = 14.dp)) {
        if (subtitle != null) {
            Text(subtitle, fontSize = 12.sp, color = NexusColors.Faint, lineHeight = 17.sp)
            Spacer(Modifier.height(10.dp))
        }
        content()
    }
}

/** 섹션 위 작은 라벨 (iOS 설정 스타일). */
@Composable
fun GroupLabel(text: String) {
    Text(
        text.uppercase(),
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        color = NexusColors.Faint,
        letterSpacing = 1.2.sp,
        modifier = Modifier.padding(start = 6.dp, bottom = 6.dp, top = 2.dp),
    )
}

@Composable
fun Badge(text: String, color: Color) {
    Box(
        Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(color.copy(alpha = 0.14f))
            .border(1.dp, color.copy(alpha = 0.35f), RoundedCornerShape(7.dp))
            .padding(horizontal = 7.dp, vertical = 2.dp)
    ) {
        Text(text, color = color, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}

/** 작은 상태 점 (숨쉬듯 은은하게 깜빡인다). */
@Composable
fun StatusDot(on: Boolean, label: String? = null, color: Color? = null) {
    val c = color ?: if (on) NexusColors.Green else NexusColors.Faint
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        val t by rememberInfiniteTransition(label = "dot").animateFloat(
            initialValue = 0.45f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "dotAlpha",
        )
        Box(
            Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(if (on) c.copy(alpha = 0.35f + 0.65f * t) else c)
        )
        if (label != null) Text(label, fontSize = 12.sp, color = NexusColors.Dim)
    }
}

/** 알약형 칩 버튼 (선택 상태 지원). */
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
        selected -> accent.copy(alpha = 0.16f)
        else -> NexusColors.PanelHigh.copy(alpha = 0.7f)
    }
    val fg = when {
        !enabled -> NexusColors.Faint
        selected -> accent
        else -> NexusColors.Dim
    }
    Box(
        Modifier
            .clip(shape)
            .background(bg)
            .border(1.dp, if (selected) accent.copy(alpha = 0.45f) else NexusColors.Line, shape)
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 14.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = fg, fontSize = 13.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
    }
}

/** 화면 제목 (다른 화면 상단). */
@Composable
fun ScreenTitle(title: String, subtitle: String? = null) {
    Column(Modifier.padding(top = 4.dp, bottom = 14.dp)) {
        Text(title, fontSize = 25.sp, fontWeight = FontWeight.Bold, color = NexusColors.Text, letterSpacing = (-0.4).sp)
        if (subtitle != null) {
            Spacer(Modifier.height(3.dp))
            Text(subtitle, fontSize = 13.sp, color = NexusColors.Faint, lineHeight = 18.sp)
        }
    }
}

@Composable
fun KeyValueRow(label: String, value: String, valueColor: Color = NexusColors.Text) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.Top) {
        Text(label, Modifier.width(112.dp), fontSize = 13.sp, color = NexusColors.Faint)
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
        Modifier.fillMaxWidth().padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, fontSize = 14.sp, color = if (enabled) NexusColors.Text else NexusColors.Faint)
            if (sub != null) {
                Spacer(Modifier.height(2.dp))
                Text(sub, fontSize = 12.sp, color = NexusColors.Faint, lineHeight = 16.sp)
            }
        }
        NexusSwitch(checked = value, enabled = enabled, onCheckedChange = onChange)
    }
}
