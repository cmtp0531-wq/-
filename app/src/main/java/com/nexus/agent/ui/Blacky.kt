package com.nexus.agent.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** 블래키의 상태. 화면과 애니메이션이 이 값에 따라 달라진다. */
enum class BlackyMood { IDLE, LISTENING, THINKING, SPEAKING }

/**
 * NEXUS 의 얼굴, 블래키.
 * Compose Canvas 로 직접 그린다 (이미지 리소스 없음 → 어떤 해상도에서도 선명하다).
 *  - 대기: 잔잔한 호흡, 가끔 눈 깜박임, 느린 시선 이동
 *  - 듣는 중: 음성 파동 링이 퍼져 나간다
 *  - 생각 중: 머리 둘레를 도는 시안 헤일로
 *  - 말하는 중: 턱 아래 리드미컬한 음파
 */
@Composable
fun Blacky(
    size: Dp,
    mood: BlackyMood,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    if (compact) {
        // 말풍선 아바타는 정지 그림으로 그린다 (목록에 여러 개 떠도 프레임을 잡아먹지 않게)
        Canvas(modifier.size(size)) {
            val s = this.size.minDimension / 1000f
            if (s <= 0f) return@Canvas
            withTransform({ scale(s, s, Offset.Zero) }) {
                drawBlacky(
                    mood = mood,
                    breathe = 0.5f,
                    blink = 1f,
                    phase = 0f,
                    spin = 35f,
                    glow = 1f,
                    compact = true,
                )
            }
        }
        return
    }

    val inf = rememberInfiniteTransition(label = "blacky")
    val breathe by inf.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "breathe",
    )
    val phase by inf.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(3400, easing = LinearEasing), RepeatMode.Restart),
        label = "phase",
    )
    val spin by inf.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(16000, easing = LinearEasing), RepeatMode.Restart),
        label = "spin",
    )

    // 눈 깜박임: 불규칙한 간격으로 아주 짧게 감았다 뜬다
    val blink = remember { Animatable(1f) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(2100L + Random.nextLong(0L, 2800L))
            blink.animateTo(0.04f, tween(85, easing = FastOutSlowInEasing))
            blink.animateTo(1f, tween(150, easing = FastOutSlowInEasing))
        }
    }

    val moodGlow by animateFloatAsState(
        targetValue = when (mood) {
            BlackyMood.IDLE -> 0.55f
            BlackyMood.LISTENING -> 0.9f
            BlackyMood.THINKING -> 0.78f
            BlackyMood.SPEAKING -> 1f
        },
        animationSpec = spring(dampingRatio = 0.9f, stiffness = 180f),
        label = "moodGlow",
    )

    Canvas(modifier.size(size)) {
        val s = this.size.minDimension / 1000f
        if (s <= 0f) return@Canvas
        withTransform({ scale(s, s, Offset.Zero) }) {
            drawBlacky(
                mood = mood,
                breathe = breathe,
                blink = blink.value,
                phase = phase,
                spin = spin,
                glow = moodGlow,
                compact = false,
            )
        }
    }
}

/** 대화 말풍선 옆에 붙는 작은 블래키 얼굴. */
@Composable
fun BlackyAvatar(size: Dp = 30.dp, mood: BlackyMood = BlackyMood.IDLE) {
    Blacky(size = size, mood = mood, compact = true)
}

// ─────────────────────────── 그리기 ───────────────────────────

private const val CX = 500f
private const val CY = 545f

private fun rot(cx: Float, cy: Float, deg: Float, x: Float, y: Float): Offset {
    val r = Math.toRadians(deg.toDouble())
    val c = cos(r).toFloat()
    val s = sin(r).toFloat()
    return Offset(cx + x * c - y * s, cy + x * s + y * c)
}

/** 블래키 머리 실루엣 (넓은 볼 + 둥근 턱). */
private fun headPath(): Path = Path().apply {
    moveTo(500f, 292f)
    cubicTo(575f, 292f, 640f, 320f, 676f, 372f)
    cubicTo(716f, 428f, 760f, 520f, 768f, 610f)
    cubicTo(776f, 690f, 700f, 764f, 600f, 784f)
    cubicTo(560f, 792f, 530f, 796f, 500f, 796f)
    cubicTo(470f, 796f, 440f, 792f, 400f, 784f)
    cubicTo(300f, 764f, 224f, 690f, 232f, 610f)
    cubicTo(240f, 520f, 284f, 428f, 324f, 372f)
    cubicTo(360f, 320f, 425f, 292f, 500f, 292f)
    close()
}

/** 뾰족하고 살짝 밖으로 휜 귀. */
private fun earPath(mirror: Boolean): Path {
    fun x(v: Float) = if (mirror) 1000f - v else v
    return Path().apply {
        moveTo(x(472f), 318f)
        cubicTo(x(438f), 206f, x(362f), 104f, x(300f), 62f)
        cubicTo(x(288f), 54f, x(274f), 60f, x(270f), 80f)
        cubicTo(x(252f), 166f, x(272f), 274f, x(314f), 356f)
        close()
    }
}

/** 눈 모양 (CX-CY 기준 상대 좌표를 회전·이동해 만든다). */
private fun eyePath(cx: Float, cy: Float, deg: Float): Path {
    val p = Path()
    val p0 = rot(cx, cy, deg, -75f, -8f)
    val c1 = rot(cx, cy, deg, -33f, -51f)
    val c2 = rot(cx, cy, deg, 45f, -48f)
    val p1 = rot(cx, cy, deg, 75f, -21f)
    val c3 = rot(cx, cy, deg, 51f, 36f)
    val c4 = rot(cx, cy, deg, -42f, 46f)
    val p2 = rot(cx, cy, deg, -75f, 8f)
    p.moveTo(p0.x, p0.y)
    p.cubicTo(c1.x, c1.y, c2.x, c2.y, p1.x, p1.y)
    p.cubicTo(c3.x, c3.y, c4.x, c4.y, p2.x, p2.y)
    p.close()
    return p
}

private fun DrawScope.drawBlacky(
    mood: BlackyMood,
    breathe: Float,
    blink: Float,
    phase: Float,
    spin: Float,
    glow: Float,
    compact: Boolean,
) {
    val gold = NexusColors.Gold
    val cyan = NexusColors.Cyan
    val lift = -10f * breathe

    if (!compact) {
        // ── 뒤편 오라 ──
        val auraColor = when (mood) {
            BlackyMood.LISTENING -> cyan
            BlackyMood.THINKING -> NexusColors.Violet
            BlackyMood.SPEAKING -> gold
            BlackyMood.IDLE -> cyan
        }
        val auraR = 330f + 18f * breathe
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(auraColor.copy(alpha = 0.20f * glow), auraColor.copy(alpha = 0.05f * glow), Color.Transparent),
                center = Offset(CX, CY + 60f),
                radius = auraR,
            ),
            radius = auraR,
            center = Offset(CX, CY + 60f),
        )

        // ── 미래형 궤도 링 ──
        rotate(-18f, Offset(CX, CY)) {
            drawOval(
                color = cyan.copy(alpha = 0.22f),
                topLeft = Offset(CX - 330f, CY - 118f),
                size = Size(660f, 236f),
                style = Stroke(width = 1.4f),
            )
        }
        rotate(24f, Offset(CX, CY)) {
            drawOval(
                color = NexusColors.Violet.copy(alpha = 0.16f),
                topLeft = Offset(CX - 300f, CY - 96f),
                size = Size(600f, 192f),
                style = Stroke(width = 1.2f),
            )
        }
        // 궤도를 도는 빛 입자
        for (i in 0 until 3) {
            val a = Math.toRadians(spin.toDouble() * 0.55 + i * 120.0)
            val ex = 330f * cos(a).toFloat()
            val ey = 118f * sin(a).toFloat()
            val r = Math.toRadians(-18.0).toFloat()
            val px = CX + ex * cos(r) - ey * sin(r)
            val py = CY + ex * sin(r) + ey * cos(r)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(cyan.copy(alpha = 0.9f), Color.Transparent),
                    center = Offset(px, py),
                    radius = 16f,
                ),
                radius = 16f,
                center = Offset(px, py),
            )
            drawCircle(Color(0xFFDFFCFF).copy(alpha = 0.85f), radius = 2.2f, center = Offset(px, py))
        }

        // ── 듣는 중: 퍼져 나가는 음성 링 ──
        if (mood == BlackyMood.LISTENING) {
            for (i in 0 until 3) {
                val p = ((phase + i / 3f) % 1f)
                val r = 190f + p * 300f
                drawCircle(
                    color = cyan.copy(alpha = (1f - p) * 0.42f),
                    radius = r,
                    center = Offset(CX, CY),
                    style = Stroke(width = 2.5f + 2f * (1f - p)),
                )
            }
        }
    }

    withTransform({
        translate(0f, lift)
        scale(1f + 0.010f * breathe, 1f + 0.010f * breathe, Offset(CX, CY))
    }) {
        // ── 가슴·몸통 ──
        val body = Path().apply {
            moveTo(368f, 748f)
            cubicTo(318f, 826f, 296f, 912f, 306f, 1000f)
            lineTo(694f, 1000f)
            cubicTo(704f, 912f, 682f, 826f, 632f, 748f)
            close()
        }
        drawPath(
            body,
            Brush.verticalGradient(
                colors = listOf(Color(0xFF191920), Color(0xFF07070A)),
                startY = 740f,
                endY = 1000f,
            ),
        )

        // ── 귀 ──
        val earGrad = Brush.verticalGradient(
            colors = listOf(Color(0xFF26262E), Color(0xFF0C0C10)),
            startY = 60f,
            endY = 360f,
        )
        val bandGrad = Brush.verticalGradient(
            colors = listOf(Color(0xFFFFE97A), Color(0xFFFFD429), Color(0xFFE0AC00)),
            startY = 170f,
            endY = 246f,
        )
        for (mirror in listOf(false, true)) {
            val ear = earPath(mirror)
            drawPath(ear, earGrad)
            clipPath(ear) {
                val cxBand = if (mirror) 700f else 300f
                val deg = if (mirror) 12.6f else -12.6f
                rotate(deg, Offset(cxBand, 208f)) {
                    drawRoundRect(
                        brush = bandGrad,
                        topLeft = Offset(cxBand - 150f, 170f),
                        size = Size(300f, 76f),
                        cornerRadius = CornerRadius(26f, 26f),
                    )
                }
            }
        }

        // ── 머리 ──
        val head = headPath()
        drawPath(
            head,
            Brush.verticalGradient(
                colors = listOf(Color(0xFF24242C), Color(0xFF141419), Color(0xFF08080B)),
                startY = 292f,
                endY = 800f,
            ),
        )
        // 위쪽 시안 림 라이트
        clipPath(head) {
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(cyan.copy(alpha = 0.16f), Color.Transparent),
                    startY = 292f,
                    endY = 560f,
                ),
                topLeft = Offset(232f, 292f),
                size = Size(536f, 280f),
            )
        }
        drawPath(head, cyan.copy(alpha = 0.22f), style = Stroke(width = 1.6f))

        // ── 이마의 노란 고리 (블래키 표식) ──
        val ringTopLeft = Offset(CX - 44f, 350f)
        val ringSize = Size(88f, 124f)
        drawOval(gold.copy(alpha = 0.18f * (0.7f + 0.3f * breathe)), ringTopLeft, ringSize, style = Stroke(30f))
        drawOval(gold.copy(alpha = 0.38f), ringTopLeft, ringSize, style = Stroke(21f))
        drawOval(gold, ringTopLeft, ringSize, style = Stroke(14f))

        // ── 눈 ──
        val eyePairs = listOf(Triple(394f, 562f, -11.5f), Triple(606f, 562f, 11.5f))
        val gaze = sin(spin * Math.PI / 180.0 * 1.1).toFloat() * 4f
        for ((cx, cy, deg) in eyePairs) {
            val ex = cx + gaze
            if (compact) {
                // 작은 얼굴: 빛 없이 눈만 또렷하게
                val smallEye = eyePath(ex, cy, deg)
                if (blink < 0.16f) {
                    val line = Path().apply {
                        moveTo(ex - 50f, cy + 2f)
                        quadraticBezierTo(ex, cy - 18f, ex + 50f, cy + 2f)
                    }
                    drawPath(line, gold.copy(alpha = 0.9f), style = Stroke(width = 8f, cap = StrokeCap.Round))
                } else {
                    drawPath(smallEye, gold)
                    rotate(deg, Offset(ex + 2f, cy)) {
                        drawOval(
                            color = Color(0xFF07070A),
                            topLeft = Offset(ex + 2f - 13f, cy - 26f),
                            size = Size(26f, 52f),
                        )
                    }
                }
                continue
            }
            if (blink < 0.16f) {
                // 감은 눈: 살짝 휜 한 줄
                val p = Path().apply {
                    moveTo(ex - 50f, cy + 2f)
                    quadraticBezierTo(ex, cy - 18f, ex + 50f, cy + 2f)
                }
                drawPath(p, gold.copy(alpha = 0.9f), style = Stroke(width = 7f, cap = StrokeCap.Round))
                continue
            }
            // 눈에서 새어 나오는 빛
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(gold.copy(alpha = 0.30f * glow), Color.Transparent),
                    center = Offset(ex, cy),
                    radius = 105f,
                ),
                radius = 105f,
                center = Offset(ex, cy),
            )
            val eye = eyePath(ex, cy, deg)
            drawPath(eye, gold.copy(alpha = 0.22f), style = Stroke(width = 16f, cap = StrokeCap.Round))
            drawPath(
                eye,
                Brush.radialGradient(
                    colors = listOf(Color(0xFFFFF0A8), Color(0xFFFFC81E), Color(0xFFFF7A2F), Color(0xFFE23B2E)),
                    center = Offset(ex, cy - 8f),
                    radius = 96f,
                ),
            )
            // 동공
            withTransform({ scale(1f, blink, Offset(ex, cy)) }) {
                rotate(deg, Offset(ex + 2f, cy)) {
                    drawOval(
                        color = Color(0xFF07070A),
                        topLeft = Offset(ex + 2f - 17f, cy - 34f),
                        size = Size(34f, 68f),
                    )
                }
            }
            // 반짝임
            val hl = rot(ex, cy, deg, -28f, -24f)
            drawCircle(Color.White.copy(alpha = 0.92f), radius = 9f, center = hl)
        }

        // ── 코와 입 ──
        val nose = Path().apply {
            moveTo(500f, 646f)
            lineTo(511f, 659f)
            lineTo(489f, 659f)
            close()
        }
        drawPath(nose, Color(0xFF4A4A57))
        val mouth = Path().apply {
            moveTo(500f, 659f)
            moveTo(500f, 668f)
            cubicTo(493f, 681f, 481f, 682f, 476f, 675f)
            moveTo(500f, 668f)
            cubicTo(507f, 681f, 519f, 682f, 524f, 675f)
        }
        drawPath(mouth, Color(0xFF43434E), style = Stroke(width = 3.5f, cap = StrokeCap.Round))
    }

    if (compact) return

    // ── 생각 중: 머리를 감싸 도는 헤일로 ──
    if (mood == BlackyMood.THINKING) {
        rotate(spin, Offset(CX, CY)) {
            drawArc(
                brush = Brush.sweepGradient(
                    listOf(
                        Color.Transparent,
                        cyan.copy(alpha = 0.15f),
                        cyan,
                        NexusColors.Violet.copy(alpha = 0.9f),
                        Color.Transparent,
                    ),
                    center = Offset(CX, CY),
                ),
                startAngle = 0f,
                sweepAngle = 200f,
                useCenter = false,
                topLeft = Offset(CX - 258f, CY - 258f),
                size = Size(516f, 516f),
                style = Stroke(width = 5f, cap = StrokeCap.Round),
            )
        }
    }

    // ── 말하는 중: 턱 아래 음파 ──
    if (mood == BlackyMood.SPEAKING) {
        for (i in 0 until 5) {
            val h = 12f + 30f * abs(sin(phase * Math.PI * 2 * 3.5 + i * 0.9)).toFloat()
            drawRoundRect(
                color = gold.copy(alpha = 0.9f),
                topLeft = Offset(468f + i * 16f, 846f - h / 2f),
                size = Size(7f, h),
                cornerRadius = CornerRadius(3.5f, 3.5f),
            )
        }
    }
}
