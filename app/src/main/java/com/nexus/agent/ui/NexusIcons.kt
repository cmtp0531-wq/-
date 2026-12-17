package com.nexus.agent.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

/** NEXUS 전용 얇은 선 아이콘 (24x24 좌표계). 이모지 대신 써서 화면을 깔끔하게 유지한다. */
enum class NIcon { MENU, BACK, CLOSE, SETTINGS, HOME, TASK, MODEL, DEVICE, MEMORY, HISTORY, MIC, SEND, STOP, PLUS, CHECK, WAVE, CHEVRON }

@Composable
fun NexusIcon(
    icon: NIcon,
    size: Dp = 22.dp,
    tint: Color = NexusColors.Dim,
    filled: Boolean = false,
    strokeWidth: Float = 1.9f,
    rotate: Float = 0f,
) {
    Canvas(Modifier.size(size).graphicsLayer(rotationZ = rotate)) {
        val s = this.size.minDimension / 24f
        withTransform({ scale(s, s, Offset.Zero) }) {
            drawIcon(icon, tint, filled, strokeWidth)
        }
    }
}

private fun DrawScope.drawIcon(icon: NIcon, tint: Color, filled: Boolean, sw: Float) {
    val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
    when (icon) {
        NIcon.MENU -> {
            drawLine(tint, Offset(4f, 9f), Offset(20f, 9f), sw, StrokeCap.Round)
            drawLine(tint, Offset(4f, 15f), Offset(20f, 15f), sw, StrokeCap.Round)
        }
        NIcon.BACK -> {
            val p = Path().apply { moveTo(14.5f, 5f); lineTo(7.8f, 12f); lineTo(14.5f, 19f) }
            drawPath(p, tint, style = stroke)
        }
        NIcon.CLOSE -> {
            drawLine(tint, Offset(6.5f, 6.5f), Offset(17.5f, 17.5f), sw, StrokeCap.Round)
            drawLine(tint, Offset(17.5f, 6.5f), Offset(6.5f, 17.5f), sw, StrokeCap.Round)
        }
        NIcon.SETTINGS -> {
            for (i in 0 until 8) {
                val a = Math.toRadians(i * 45.0)
                val x1 = 12f + (6.4f * cos(a)).toFloat()
                val y1 = 12f + (6.4f * sin(a)).toFloat()
                val x2 = 12f + (9.4f * cos(a)).toFloat()
                val y2 = 12f + (9.4f * sin(a)).toFloat()
                drawLine(tint, Offset(x1, y1), Offset(x2, y2), sw, StrokeCap.Round)
            }
            drawCircle(tint, 5.2f, Offset(12f, 12f), style = Stroke(width = sw))
        }
        NIcon.HOME -> {
            val p = Path().apply {
                moveTo(3.8f, 11.4f); lineTo(12f, 4.2f); lineTo(20.2f, 11.4f)
                moveTo(6.2f, 10.2f); lineTo(6.2f, 19.6f); lineTo(17.8f, 19.6f); lineTo(17.8f, 10.2f)
            }
            drawPath(p, tint, style = stroke)
        }
        NIcon.TASK -> {
            for (i in 0 until 3) {
                val y = 6.5f + i * 5.5f
                drawCircle(tint, 1.3f, Offset(5.6f, y), style = Stroke(width = sw * 0.8f))
                drawLine(tint, Offset(9.6f, y), Offset(19f, y), sw * 0.85f, StrokeCap.Round)
            }
        }
        NIcon.MODEL -> {
            val p = Path().apply {
                moveTo(12f, 3f)
                cubicTo(12.9f, 8.1f, 15.9f, 11.1f, 21f, 12f)
                cubicTo(15.9f, 12.9f, 12.9f, 15.9f, 12f, 21f)
                cubicTo(11.1f, 15.9f, 8.1f, 12.9f, 3f, 12f)
                cubicTo(8.1f, 11.1f, 11.1f, 8.1f, 12f, 3f)
                close()
            }
            if (filled) drawPath(p, tint) else drawPath(p, tint, style = Stroke(sw * 0.8f, cap = StrokeCap.Round))
        }
        NIcon.DEVICE -> {
            drawRoundRect(tint, Offset(5.2f, 3.2f), Size(13.6f, 17.6f), CornerRadius(3f), style = stroke)
            drawCircle(tint, 1.1f, Offset(12f, 17.6f))
        }
        NIcon.MEMORY -> {
            drawRoundRect(tint, Offset(7f, 7f), Size(10f, 10f), CornerRadius(2f), style = stroke)
            for (i in 0 until 3) {
                val v = 9.5f + i * 2.5f
                drawLine(tint, Offset(4.2f, v), Offset(7f, v), sw * 0.8f, StrokeCap.Round)
                drawLine(tint, Offset(17f, v), Offset(19.8f, v), sw * 0.8f, StrokeCap.Round)
                drawLine(tint, Offset(v, 4.2f), Offset(v, 7f), sw * 0.8f, StrokeCap.Round)
                drawLine(tint, Offset(v, 17f), Offset(v, 19.8f), sw * 0.8f, StrokeCap.Round)
            }
        }
        NIcon.HISTORY -> {
            drawArc(
                color = tint,
                startAngle = 35f,
                sweepAngle = 275f,
                useCenter = false,
                topLeft = Offset(4f, 4f),
                size = Size(16f, 16f),
                style = stroke,
            )
            val p = Path().apply { moveTo(4.6f, 6.4f); lineTo(8.6f, 8.4f); lineTo(5.2f, 10.6f) }
            drawPath(p, tint, style = Stroke(sw * 0.85f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawCircle(tint, 1.7f, Offset(12f, 12f))
        }
        NIcon.MIC -> {
            drawRoundRect(tint, Offset(9.2f, 3.2f), Size(5.6f, 10.2f), CornerRadius(2.8f), style = stroke)
            drawArc(tint, 0f, 180f, false, Offset(6.4f, 6.6f), Size(11.2f, 11.2f), style = stroke)
            drawLine(tint, Offset(12f, 17.8f), Offset(12f, 20.6f), sw, StrokeCap.Round)
        }
        NIcon.SEND -> {
            drawLine(tint, Offset(12f, 19.5f), Offset(12f, 5f), sw, StrokeCap.Round)
            val p = Path().apply { moveTo(6.6f, 10.4f); lineTo(12f, 4.8f); lineTo(17.4f, 10.4f) }
            drawPath(p, tint, style = stroke)
        }
        NIcon.STOP -> {
            drawRoundRect(tint, Offset(7.4f, 7.4f), Size(9.2f, 9.2f), CornerRadius(2.6f))
        }
        NIcon.PLUS -> {
            drawLine(tint, Offset(12f, 5f), Offset(12f, 19f), sw, StrokeCap.Round)
            drawLine(tint, Offset(5f, 12f), Offset(19f, 12f), sw, StrokeCap.Round)
        }
        NIcon.CHECK -> {
            val p = Path().apply { moveTo(5f, 12.6f); lineTo(9.8f, 17.4f); lineTo(19f, 6.6f) }
            drawPath(p, tint, style = stroke)
        }
        NIcon.WAVE -> {
            val hs = listOf(0.35f, 0.75f, 1f, 0.6f, 0.3f)
            hs.forEachIndexed { i, h ->
                val x = 4.5f + i * 3.8f
                val half = 8.5f * h
                drawLine(tint, Offset(x, 12f - half), Offset(x, 12f + half), sw, StrokeCap.Round)
            }
        }
        NIcon.CHEVRON -> {
            val p = Path().apply { moveTo(7.5f, 10f); lineTo(12f, 14.5f); lineTo(16.5f, 10f) }
            drawPath(p, tint, style = stroke)
        }
    }
}

/** 동그란 아이콘 버튼 (상단바·입력창용). */
@Composable
fun IconCircle(
    icon: NIcon,
    size: Dp = 40.dp,
    iconSize: Dp = 20.dp,
    background: Color = Color.Transparent,
    tint: Color = NexusColors.Dim,
    enabled: Boolean = true,
    rotate: Float = 0f,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(background)
            .clickable(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        NexusIcon(icon, iconSize, if (enabled) tint else NexusColors.Faint, rotate = rotate)
    }
}

/** iOS 스타일 스위치 (스프링으로 부드럽게 움직인다). */
@Composable
fun NexusSwitch(checked: Boolean, enabled: Boolean = true, onCheckedChange: (Boolean) -> Unit) {
    val t by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 520f),
        label = "switch",
    )
    // 다크 배경에서도 또렷하게: 꺼짐은 회색 트랙 + 밝은 회색 썸, 켜짐은 초록 트랙 + 흰 썸.
    val track = lerpColor(Color(0xFF3A3A3C), Color(0xFF34C759), t)
        .copy(alpha = if (enabled) 1f else 0.45f)
    val thumb = lerpColor(Color(0xFFAEAEB2), Color(0xFFFFFFFF), t)
        .copy(alpha = if (enabled) 1f else 0.7f)
    Box(
        Modifier
            .size(width = 46.dp, height = 28.dp)
            .clip(RoundedCornerShape50)
            .background(track)
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(3.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        // 예전에는 11f·18f 같은 날 픽셀 상수로 그려서 고해상도 기기에서 썸이 점처럼 작아졌다.
        // Canvas 는 dp 를 이미 px 로 바꿔 주므로, 여기서는 size 로 반지름·이동거리를 계산한다.
        Canvas(Modifier.fillMaxSize()) {
            val r = size.height / 2f
            val travel = (size.width - size.height) * t
            drawCircle(thumb, radius = r, center = Offset(r + travel, r))
        }
    }
}

private val RoundedCornerShape50 = androidx.compose.foundation.shape.RoundedCornerShape(50)

private fun lerpColor(a: Color, b: Color, t: Float): Color = Color(
    red = a.red + (b.red - a.red) * t,
    green = a.green + (b.green - a.green) * t,
    blue = a.blue + (b.blue - a.blue) * t,
    alpha = a.alpha + (b.alpha - a.alpha) * t,
)
