package com.vocable.recorder.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vocable.recorder.ui.theme.VocableTheme
import com.vocable.recorder.ui.theme.vocableColors
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Live capture waveform.
 *
 * Mirrored round-capped bars, newest on the right, drawn with a single vertical
 * gradient across the whole canvas rather than per bar - so the gradient reads as
 * one object instead of 40 small ones. Older bars fade out to the left, which
 * gives the strip a direction without animating anything.
 *
 * The bar count is derived from the measured width, so this works at any size
 * from a list row to a full-bleed panel.
 */
@Composable
fun LiveWaveform(
    amplitudes: List<Float>,
    modifier: Modifier = Modifier,
    isPaused: Boolean = false,
    barWidth: Dp = 4.dp,
    barGap: Dp = 3.dp,
    minBarFraction: Float = 0.06f,
) {
    val colors = MaterialTheme.vocableColors
    val idleColor = colors.waveformInactive
    val pausedAlpha by animateFloatAsState(
        targetValue = if (isPaused) 0.45f else 1f,
        label = "waveformPausedAlpha",
    )

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = "Audio level" },
    ) {
        val barWidthPx = barWidth.toPx()
        val barGapPx = barGap.toPx()
        val slot = barWidthPx + barGapPx
        if (slot <= 0f || size.width <= 0f || size.height <= 0f) return@Canvas

        val barCount = max(1, ((size.width + barGapPx) / slot).roundToInt())
        val centerY = size.height / 2f
        val corner = CornerRadius(barWidthPx / 2f, barWidthPx / 2f)

        val brush = Brush.verticalGradient(
            colors = listOf(colors.waveformEnd, colors.waveformStart, colors.waveformEnd),
            startY = 0f,
            endY = size.height,
        )

        // Right-align the window so the newest sample sits at the right edge.
        val window = if (amplitudes.size > barCount) {
            amplitudes.subList(amplitudes.size - barCount, amplitudes.size)
        } else {
            amplitudes
        }
        val leadingEmpty = barCount - window.size

        for (index in 0 until barCount) {
            val amplitude = (index - leadingEmpty)
                .takeIf { it >= 0 }
                ?.let { window.getOrNull(it) }

            val fraction = (amplitude ?: 0f).coerceIn(0f, 1f)
            val barHeight = max(size.height * minBarFraction, size.height * fraction)
            val left = index * slot
            val top = centerY - barHeight / 2f

            // Fade the oldest third of the strip.
            val positional = if (barCount <= 1) 1f else index.toFloat() / (barCount - 1)
            val alpha = (0.3f + 0.7f * positional) * pausedAlpha

            if (amplitude == null) {
                drawRoundRect(
                    color = idleColor,
                    topLeft = Offset(left, centerY - size.height * minBarFraction / 2f),
                    size = Size(barWidthPx, size.height * minBarFraction),
                    cornerRadius = corner,
                    alpha = 0.5f * pausedAlpha,
                )
            } else {
                drawRoundRect(
                    brush = brush,
                    topLeft = Offset(left, top),
                    size = Size(barWidthPx, barHeight),
                    cornerRadius = corner,
                    alpha = alpha,
                )
            }
        }
    }
}

/**
 * Static envelope for a saved recording, with playback progress.
 *
 * The envelope is the real one: peak amplitudes are captured while recording and
 * stored with the file, so this is the shape of the audio and not a decorative
 * pattern generated from the id. Recordings imported from an older index have no
 * envelope, and render as a flat bar - honest, rather than invented.
 */
@Composable
fun ProgressWaveform(
    envelope: List<Float>,
    progress: Float,
    modifier: Modifier = Modifier,
    barWidth: Dp = 3.dp,
    barGap: Dp = 2.dp,
) {
    val colors = MaterialTheme.vocableColors
    val playedColor = MaterialTheme.colorScheme.primary
    val remainingColor = colors.waveformInactive

    Canvas(modifier = modifier.fillMaxWidth()) {
        val barWidthPx = barWidth.toPx()
        val barGapPx = barGap.toPx()
        val slot = barWidthPx + barGapPx
        if (slot <= 0f || size.width <= 0f || size.height <= 0f) return@Canvas

        val barCount = max(1, ((size.width + barGapPx) / slot).roundToInt())
        val centerY = size.height / 2f
        val corner = CornerRadius(barWidthPx / 2f, barWidthPx / 2f)
        val clampedProgress = progress.coerceIn(0f, 1f)

        for (index in 0 until barCount) {
            val sampleIndex = if (envelope.isEmpty()) {
                -1
            } else {
                (index.toFloat() / barCount * envelope.size).toInt().coerceIn(0, envelope.size - 1)
            }
            val fraction = if (sampleIndex < 0) 0.12f else envelope[sampleIndex].coerceIn(0f, 1f)
            val barHeight = max(size.height * 0.1f, size.height * fraction)
            val left = index * slot
            val played = (index + 0.5f) / barCount <= clampedProgress

            drawRoundRect(
                color = if (played) playedColor else remainingColor,
                topLeft = Offset(left, centerY - barHeight / 2f),
                size = Size(barWidthPx, barHeight),
                cornerRadius = corner,
                alpha = if (played) 1f else 0.8f,
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun LiveWaveformPreview() {
    VocableTheme {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(120.dp),
        ) {
            LiveWaveform(
                amplitudes = List(90) { index ->
                    val t = index / 90f
                    (0.15f + 0.85f * kotlin.math.abs(kotlin.math.sin(t * 9f))) * (0.4f + 0.6f * t)
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun ProgressWaveformPreview() {
    VocableTheme {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
        ) {
            ProgressWaveform(
                envelope = List(64) { index -> 0.2f + 0.8f * kotlin.math.abs(kotlin.math.cos(index / 6f)) },
                progress = 0.42f,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
