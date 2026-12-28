package com.music.bitchord.ui.tv.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Animated mini 3-bar equalizer indicator that displays next to the active playing song title,
 * 1:1 matching Apple Music TV / BitChord player styling.
 */
@Composable
fun TvMiniEqualizer(
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    barColor: Color = Color.White,
    maxHeight: Dp = 10.dp,
    barWidth: Dp = 2.dp,
    barSpacing: Dp = 2.dp,
) {
    val heights = if (isPlaying) {
        val transition = rememberInfiniteTransition(label = "miniEqTransition")
        PlayingBars.map { (from, to, millis) ->
            transition.animateFloat(
                initialValue = from,
                targetValue = to,
                animationSpec = infiniteRepeatable(tween(millis, easing = LinearEasing), RepeatMode.Reverse),
                label = "bar",
            )
        }
    } else {
        null
    }
    // Read while drawing, so the bars recompose nothing as they move.
    Canvas(modifier = modifier.size(width = barWidth * 3 + barSpacing * 2, height = maxHeight)) {
        PausedBars.forEachIndexed { i, paused ->
            val height = size.height * (heights?.get(i)?.value ?: paused)
            drawRoundRect(
                color = barColor,
                topLeft = Offset(i * (barWidth + barSpacing).toPx(), size.height - height),
                size = Size(barWidth.toPx(), height),
                cornerRadius = CornerRadius(1.5.dp.toPx()),
            )
        }
    }
}

/** Each bar's low, high and time between them. */
private val PlayingBars = listOf(Triple(0.35f, 0.95f, 420), Triple(0.85f, 0.25f, 350), Triple(0.40f, 1.0f, 480))
private val PausedBars = listOf(0.40f, 0.70f, 0.40f)
