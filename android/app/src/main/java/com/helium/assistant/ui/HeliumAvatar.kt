package com.helium.assistant.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

enum class AvatarState {
    IDLE,
    LISTENING,
    THINKING,
    TALKING
}

@Composable
fun HeliumAvatar(
    state: AvatarState,
    modifier: Modifier = Modifier,
    size: Dp = 112.dp
) {
    val infinite = rememberInfiniteTransition(label = "helium_avatar")

    val bob by infinite.animateFloat(
        initialValue = -3f,
        targetValue = 3f,
        animationSpec = infiniteRepeatable(
            animation = tween(1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "bob"
    )

    val pulse by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse"
    )

    val talkPhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(180, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "talk"
    )

    val orbit by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(2600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orbit"
    )

    val blinkPhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(3600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "blink"
    )

    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val cx = w / 2f
        val cy = h / 2f + when (state) {
            AvatarState.TALKING -> bob * 1.4f
            AvatarState.IDLE -> bob
            else -> bob * 0.5f
        }
        val r = minOf(w, h) * 0.34f

        // Listening halo rings
        if (state == AvatarState.LISTENING) {
            drawCircle(
                color = Color(0xFF00ACC1).copy(alpha = 0.25f * (1f - pulse)),
                radius = r * (1.25f + pulse * 0.35f),
                center = Offset(cx, cy)
            )
            drawCircle(
                color = Color(0xFFFF6F61).copy(alpha = 0.28f),
                radius = r * 1.18f,
                center = Offset(cx, cy),
                style = Stroke(width = 4f)
            )
        }

        // Background retro pastel badge
        drawCircle(
            color = Color(0xFFE0F7FA),
            radius = r * 1.12f,
            center = Offset(cx, cy)
        )

        val tilt = when (state) {
            AvatarState.THINKING -> -6f
            AvatarState.LISTENING -> 4f
            else -> 0f
        }

        rotate(degrees = tilt, pivot = Offset(cx, cy)) {
            // Retro 1950s hair (back & victory rolls)
            val hairColor = Color(0xFF5D3A29)
            drawCircle(
                color = hairColor,
                radius = r * 0.88f,
                center = Offset(cx, cy - r * 0.06f)
            )
            drawCircle(
                color = hairColor,
                radius = r * 0.34f,
                center = Offset(cx - r * 0.52f, cy - r * 0.52f)
            )
            drawCircle(
                color = hairColor,
                radius = r * 0.34f,
                center = Offset(cx + r * 0.52f, cy - r * 0.52f)
            )

            // Retro mint headband
            drawArc(
                color = Color(0xFFFF6F61),
                startAngle = 205f,
                sweepAngle = 130f,
                useCenter = false,
                topLeft = Offset(cx - r * 0.72f, cy - r * 0.78f),
                size = Size(r * 1.44f, r * 1.1f),
                style = Stroke(width = r * 0.14f, cap = StrokeCap.Round)
            )

            // Face
            drawCircle(
                color = Color(0xFFFFE0C8),
                radius = r * 0.68f,
                center = Offset(cx, cy + r * 0.06f)
            )

            // Pearl earrings
            drawCircle(
                color = Color(0xFFFFF8E1),
                radius = r * 0.10f,
                center = Offset(cx - r * 0.68f, cy + r * 0.22f)
            )
            drawCircle(
                color = Color(0xFFFFF8E1),
                radius = r * 0.10f,
                center = Offset(cx + r * 0.68f, cy + r * 0.22f)
            )

            // Rosy cheeks
            drawCircle(
                color = Color(0xFFFF8A80).copy(alpha = 0.35f),
                radius = r * 0.13f,
                center = Offset(cx - r * 0.36f, cy + r * 0.20f)
            )
            drawCircle(
                color = Color(0xFFFF8A80).copy(alpha = 0.35f),
                radius = r * 0.13f,
                center = Offset(cx + r * 0.36f, cy + r * 0.20f)
            )

            // Eyes (blink near blinkPhase > 0.94)
            val isBlinking = blinkPhase > 0.94f && state != AvatarState.LISTENING
            val eyeY = cy - r * 0.02f
            val eyeDx = r * 0.25f
            if (isBlinking) {
                drawLine(
                    color = Color(0xFF263238),
                    start = Offset(cx - eyeDx - r * 0.09f, eyeY),
                    end = Offset(cx - eyeDx + r * 0.09f, eyeY),
                    strokeWidth = r * 0.06f,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = Color(0xFF263238),
                    start = Offset(cx + eyeDx - r * 0.09f, eyeY),
                    end = Offset(cx + eyeDx + r * 0.09f, eyeY),
                    strokeWidth = r * 0.06f,
                    cap = StrokeCap.Round
                )
            } else {
                val eyeRadius = if (state == AvatarState.LISTENING) r * 0.10f else r * 0.085f
                val lookOffset = if (state == AvatarState.THINKING) Offset(r * 0.04f, -r * 0.04f) else Offset.Zero
                drawCircle(Color(0xFF263238), eyeRadius, Offset(cx - eyeDx, eyeY) + lookOffset)
                drawCircle(Color(0xFF263238), eyeRadius, Offset(cx + eyeDx, eyeY) + lookOffset)
                // Eye sparkles
                drawCircle(Color.White, eyeRadius * 0.35f, Offset(cx - eyeDx - r * 0.02f, eyeY - r * 0.02f) + lookOffset)
                drawCircle(Color.White, eyeRadius * 0.35f, Offset(cx + eyeDx - r * 0.02f, eyeY - r * 0.02f) + lookOffset)
            }

            // Mouth
            val mouthY = cy + r * 0.32f
            when (state) {
                AvatarState.TALKING -> {
                    val openH = r * (0.08f + talkPhase * 0.14f)
                    drawRoundRect(
                        color = Color(0xFFE53935),
                        topLeft = Offset(cx - r * 0.16f, mouthY - openH / 2f),
                        size = Size(r * 0.32f, openH),
                        cornerRadius = CornerRadius(r * 0.12f, r * 0.12f)
                    )
                }
                AvatarState.THINKING -> {
                    drawLine(
                        color = Color(0xFFE53935),
                        start = Offset(cx - r * 0.10f, mouthY),
                        end = Offset(cx + r * 0.12f, mouthY - r * 0.03f),
                        strokeWidth = r * 0.06f,
                        cap = StrokeCap.Round
                    )
                }
                else -> {
                    val smilePath = Path().apply {
                        moveTo(cx - r * 0.18f, mouthY - r * 0.02f)
                        quadraticBezierTo(cx, mouthY + r * 0.16f, cx + r * 0.18f, mouthY - r * 0.02f)
                    }
                    drawPath(
                        path = smilePath,
                        color = Color(0xFFE53935),
                        style = Stroke(width = r * 0.07f, cap = StrokeCap.Round)
                    )
                }
            }
        }

        // Thinking orbiting stars
        if (state == AvatarState.THINKING) {
            for (i in 0 until 3) {
                val angleRad = Math.toRadians((orbit + i * 120f).toDouble())
                val sx = cx + cos(angleRad).toFloat() * (r * 1.15f)
                val sy = cy + sin(angleRad).toFloat() * (r * 1.15f)
                drawCircle(
                    color = if (i % 2 == 0) Color(0xFFFFB300) else Color(0xFFFF6F61),
                    radius = r * 0.09f,
                    center = Offset(sx, sy)
                )
            }
        }
    }
}
