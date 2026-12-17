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
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nexus.agent.R
import kotlinx.coroutines.delay
import kotlin.math.sin
import kotlin.random.Random

/** 블래키의 상태. 화면과 애니메이션이 이 값에 따라 달라진다. */
enum class BlackyMood { IDLE, LISTENING, THINKING, SPEAKING }

/** 사용자가 분리해 둔 원본 파츠 기준 좌표계 (blacky.html 과 동일) */
private const val VW = 870f
private const val VH = 1184f

private val EAR_L = intArrayOf(1, 2, 322, 592)
private val EAR_R = intArrayOf(532, 7, 318, 588)
private val HEAD = intArrayOf(73, 494, 721, 690)
private val RING = intArrayOf(321, 550, 209, 299)
private val MOUTH = intArrayOf(405, 943, 65, 31)
private val EYE0 = intArrayOf(125, 838, 233, 167)
private val EYE1 = intArrayOf(504, 831, 233, 167)

/** 작은 배지(아바타) 좌표계 */
private const val BW = 512f
private const val BH = 490f
private val BADGE_EYE0 = intArrayOf(37, 244, 165, 119)
private val BADGE_EYE1 = intArrayOf(306, 239, 165, 119)

/**
 * NEXUS 의 얼굴, 블래키.
 *
 * 사용자가 직접 분리한 실제 블래키 PNG 파츠(head · earL · earR · ring · eye0/1 · mouth)를
 * blacky.html 과 똑같은 비율·위치로 겹쳐 그린다. 새로 그리지 않는다.
 * 애니메이션만 Compose 로 얹는다: 떠 있는 호흡, 눈 깜박임, 시선 이동, 귀 흔들림, 말할 때 입.
 */
@Composable
fun Blacky(
    size: Dp,
    mood: BlackyMood,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    if (compact) BadgeBlacky(size, modifier) else FullBlacky(size, mood, modifier)
}

/** 말풍선·상단바에 붙는 작은 블래키 얼굴 (배지 파츠). */
@Composable
fun BlackyAvatar(size: Dp = 30.dp, mood: BlackyMood = BlackyMood.IDLE) {
    BadgeBlacky(size, Modifier)
}

@Composable
private fun BadgeBlacky(size: Dp, modifier: Modifier = Modifier) {
    val h = size * (BH / BW)
    BoxWithConstraints(modifier.size(width = size, height = h)) {
        val cw = maxWidth
        val ch = maxHeight
        Part(R.drawable.blacky_badge_base, intArrayOf(0, 0, 512, 490), cw, ch, BW, BH)
        Part(R.drawable.blacky_badge_eye0, BADGE_EYE0, cw, ch, BW, BH)
        Part(R.drawable.blacky_badge_eye1, BADGE_EYE1, cw, ch, BW, BH)
    }
}

@Composable
private fun FullBlacky(size: Dp, mood: BlackyMood, modifier: Modifier = Modifier) {
    val h = size * (VH / VW)
    val inf = rememberInfiniteTransition(label = "blacky")

    // 숨쉬기 (3.2초 주기로 아주 천천히 떠오른다)
    val breathe by inf.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(3200, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "breathe",
    )
    // 시선·귀의 아주 느린 흔들림
    val slow by inf.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(9000, easing = LinearEasing), RepeatMode.Restart),
        label = "slow",
    )
    // 말할 때 입 벌림
    val talk by inf.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(260, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "talk",
    )

    // 눈 깜박임 (불규칙한 간격)
    val blink = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(2000L + Random.nextLong(0L, 3000L))
            blink.animateTo(1f, tween(70, easing = FastOutSlowInEasing))
            blink.animateTo(0f, tween(130, easing = FastOutSlowInEasing))
        }
    }

    val glow by animateFloatAsState(
        targetValue = when (mood) {
            BlackyMood.IDLE -> 0.30f
            BlackyMood.LISTENING -> 0.70f
            BlackyMood.THINKING -> 0.55f
            BlackyMood.SPEAKING -> 0.80f
        },
        animationSpec = spring(dampingRatio = 0.9f, stiffness = 160f),
        label = "glow",
    )

    val lift = -7f * breathe
    val swing = sin(slow * Math.PI * 2.0).toFloat() * 2.0f
    val mouthScale = if (mood == BlackyMood.SPEAKING) 1f + 1.3f * talk else 1f + 0.15f * breathe

    BoxWithConstraints(modifier.size(width = size, height = h)) {
        val cw = maxWidth
        val ch = maxHeight

        // 뒤편의 은은한 빛 (얼굴이 아니라 배경)
        Canvas(Modifier.fillMaxSize()) {
            val center = Offset(this.size.width / 2f, this.size.height * 0.52f)
            val r = this.size.minDimension * 0.60f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFF7FE3FF).copy(alpha = 0.10f * glow),
                        Color(0xFF7FE3FF).copy(alpha = 0.03f * glow),
                        Color.Transparent,
                    ),
                    center = center,
                    radius = r,
                ),
                radius = r,
                center = center,
            )
        }

        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { translationY = lift * density }
        ) {
            // 귀 (아주 살짝 흔들린다)
            Part(R.drawable.blacky_ear_l, EAR_L, cw, ch, VW, VH, rotate = swing, origin = TransformOrigin(0.85f, 0.95f))
            Part(R.drawable.blacky_ear_r, EAR_R, cw, ch, VW, VH, rotate = -swing, origin = TransformOrigin(0.15f, 0.95f))
            // 머리
            Part(R.drawable.blacky_head, HEAD, cw, ch, VW, VH)
            // 이마 고리
            Part(R.drawable.blacky_ring, RING, cw, ch, VW, VH, alpha = 0.88f + 0.12f * breathe)
            // 눈: 뜬 눈 ↔ 감은 눈 (같은 윤곽이라 겹쳐 섞어도 겹침이 안 보인다)
            Part(R.drawable.blacky_eye0_open, EYE0, cw, ch, VW, VH, alpha = 1f - blink.value)
            Part(R.drawable.blacky_eye0_closed, EYE0, cw, ch, VW, VH, alpha = blink.value)
            Part(R.drawable.blacky_eye1_open, EYE1, cw, ch, VW, VH, alpha = 1f - blink.value)
            Part(R.drawable.blacky_eye1_closed, EYE1, cw, ch, VW, VH, alpha = blink.value)
            // 입
            Part(
                R.drawable.blacky_mouth, MOUTH, cw, ch, VW, VH,
                scaleY = mouthScale,
                origin = TransformOrigin(0.5f, 0.15f),
            )
        }
    }
}

/** 파츠 하나를 원본 좌표 비율 그대로 놓는다. */
@Composable
private fun Part(
    res: Int,
    rect: IntArray,
    cw: Dp,
    ch: Dp,
    vw: Float = VW,
    vh: Float = VH,
    alpha: Float = 1f,
    rotate: Float = 0f,
    scaleY: Float = 1f,
    origin: TransformOrigin = TransformOrigin.Center,
) {
    val x = cw * (rect[0] / vw)
    val y = ch * (rect[1] / vh)
    val w = cw * (rect[2] / vw)
    val h = ch * (rect[3] / vh)
    Image(
        painter = painterResource(res),
        contentDescription = null,
        contentScale = ContentScale.FillBounds,
        modifier = Modifier
            .offset(x, y)
            .size(w, h)
            .alpha(alpha)
            .graphicsLayer {
                rotationZ = rotate
                this.scaleY = scaleY
                transformOrigin = origin
            },
    )
}
