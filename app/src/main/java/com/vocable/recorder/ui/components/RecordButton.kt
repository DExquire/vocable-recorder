package com.vocable.recorder.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vocable.recorder.ui.theme.VocableTheme
import com.vocable.recorder.ui.theme.vocableColors

/**
 * The record control.
 *
 * The glyph morphs between a filled circle (idle) and a rounded square
 * (recording) by animating one radius and one corner value, rather than
 * cross-fading two icons - the shape stays a single continuous object, which is
 * what makes the transition feel like the button changed state instead of the
 * icon being swapped.
 *
 * While recording, a slow breathing ring sits behind it. It is the only
 * animation in the app that runs indefinitely, and it is there because a
 * recording that is easy to forget about is a recording that eats a battery.
 */
@Composable
fun RecordButton(
    isRecording: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    diameter: Dp = 84.dp,
) {
    val recordColor = MaterialTheme.vocableColors.record
    val ringColor = MaterialTheme.colorScheme.outlineVariant
    val baseColor = MaterialTheme.colorScheme.surfaceContainerLowest

    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    val glyphFraction by animateFloatAsState(
        targetValue = when {
            isRecording -> 0.40f
            else -> 0.74f
        },
        animationSpec = spring(dampingRatio = 0.62f, stiffness = 700f),
        label = "recordGlyphSize",
    )
    val cornerFraction by animateFloatAsState(
        targetValue = if (isRecording) 0.26f else 0.5f,
        animationSpec = spring(dampingRatio = 0.75f, stiffness = 600f),
        label = "recordGlyphCorner",
    )
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.93f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 900f),
        label = "recordPress",
    )

    val pulseTransition = rememberInfiniteTransition(label = "recordPulse")
    val pulse by pulseTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "recordPulseValue",
    )

    val description = if (isRecording) "Stop recording" else "Start recording"
    val alpha = if (enabled) 1f else 0.38f

    Box(
        modifier = modifier
            .size(diameter)
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = false, radius = diameter / 2),
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val outerRadius = size.minDimension / 2f
            val strokeWidth = outerRadius * 0.055f
            val ringRadius = (outerRadius - strokeWidth / 2f) * pressScale
            val baseRadius = ringRadius - strokeWidth * 2.2f
            val center = Offset(size.width / 2f, size.height / 2f)

            if (isRecording) {
                // Breathing halo. Stays inside the bounds so the button can sit
                // flush against other controls.
                drawCircle(
                    color = recordColor,
                    radius = ringRadius * (0.94f + 0.06f * pulse),
                    center = center,
                    alpha = (0.10f + 0.10f * pulse) * alpha,
                )
            }

            drawCircle(
                color = baseColor,
                radius = baseRadius,
                center = center,
                alpha = alpha,
            )

            drawCircle(
                color = ringColor,
                radius = ringRadius,
                center = center,
                alpha = 0.9f * alpha,
                style = Stroke(width = strokeWidth),
            )

            val glyphSide = baseRadius * 2f * glyphFraction * pressScale
            val glyphCorner = glyphSide * cornerFraction
            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        recordColor,
                        recordColor.copy(alpha = 0.82f),
                    ),
                    startY = center.y - glyphSide / 2f,
                    endY = center.y + glyphSide / 2f,
                ),
                topLeft = Offset(center.x - glyphSide / 2f, center.y - glyphSide / 2f),
                size = Size(glyphSide, glyphSide),
                cornerRadius = CornerRadius(glyphCorner, glyphCorner),
                alpha = alpha,
            )
        }
    }
}

/**
 * Secondary circular control (pause, resume, discard).
 *
 * Tonal rather than filled so it never competes with the record button, which
 * is the only control on the screen that should pull the eye.
 */
@Composable
fun CircleControlButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    diameter: Dp = 52.dp,
    container: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    content: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.9f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 900f),
        label = "circleControlPress",
    )
    val alpha = if (enabled) 1f else 0.38f

    Box(
        modifier = modifier
            .size(diameter)
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true),
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                color = container,
                radius = (size.minDimension / 2f) * scale,
                alpha = alpha,
            )
        }
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = content.copy(alpha = alpha),
            modifier = Modifier.size(diameter * 0.44f),
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun RecordButtonPreview() {
    VocableTheme {
        Row(
            modifier = Modifier.padding(24.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RecordButton(isRecording = false, enabled = true, onClick = {})
            RecordButton(isRecording = true, enabled = true, onClick = {})
            RecordButton(isRecording = false, enabled = false, onClick = {})
        }
    }
}
