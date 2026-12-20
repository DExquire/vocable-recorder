package com.vocable.recorder.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.vocable.recorder.core.DurationFormat
import com.vocable.recorder.domain.model.PauseCause
import com.vocable.recorder.domain.model.RecorderPhase
import com.vocable.recorder.domain.model.RecorderSnapshot
import com.vocable.recorder.ui.components.LiveWaveform
import com.vocable.recorder.ui.components.RecordButton
import com.vocable.recorder.ui.components.CircleControlButton
import com.vocable.recorder.ui.theme.TimerTextStyle
import com.vocable.recorder.ui.theme.spacing
import com.vocable.recorder.ui.theme.vocableColors

/**
 * The capture surface: timer, live waveform, and the transport controls.
 *
 * It keeps a fixed height whether or not a capture is running, so starting a
 * recording does not shove the library down the screen. The waveform area holds
 * a flat resting strip when idle, which also makes it obvious where the level
 * meter will appear.
 */
@Composable
fun RecorderPanel(
    snapshot: RecorderSnapshot,
    isPro: Boolean,
    hasPermission: Boolean,
    remainingFreeSlots: Int?,
    onRecordClick: () -> Unit,
    onPauseResumeClick: () -> Unit,
    onDiscardClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val phase = snapshot.phase
    val isPaused = phase is RecorderPhase.Paused
    val isActive = phase.isActive
    val interrupted = (phase as? RecorderPhase.Paused)?.cause == PauseCause.Interruption

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(
                horizontal = MaterialTheme.spacing.lg,
                vertical = MaterialTheme.spacing.xl,
            ),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = DurationFormat.clockWithTenths(snapshot.elapsedMs),
                style = TimerTextStyle,
                color = if (isActive) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                },
            )

            Text(
                text = statusLabel(phase, hasPermission, interrupted),
                style = MaterialTheme.typography.labelMedium,
                color = when {
                    interrupted -> MaterialTheme.colorScheme.tertiary
                    isActive -> MaterialTheme.vocableColors.record
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
                textAlign = TextAlign.Center,
            )

            Spacer(modifier = Modifier.height(MaterialTheme.spacing.lg))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(96.dp),
                contentAlignment = Alignment.Center,
            ) {
                LiveWaveform(
                    amplitudes = snapshot.amplitudes,
                    isPaused = isPaused,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            // Free-tier countdown, only once it is close enough to matter.
            val limit = snapshot.maxDurationMs
            val remaining = snapshot.remainingMs
            AnimatedVisibility(
                visible = isActive && limit != null,
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                val progress by animateFloatAsState(
                    targetValue = if (limit == null || limit <= 0L) {
                        0f
                    } else {
                        (snapshot.elapsedMs.toFloat() / limit).coerceIn(0f, 1f)
                    },
                    label = "limitProgress",
                )
                Column(
                    modifier = Modifier.padding(top = MaterialTheme.spacing.md),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(MaterialTheme.shapes.extraSmall),
                        color = MaterialTheme.vocableColors.record,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        gapSize = 0.dp,
                        drawStopIndicator = {},
                    )
                    Text(
                        text = "${DurationFormat.clock(remaining ?: 0L)} left on the free plan",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = MaterialTheme.spacing.xs),
                    )
                }
            }

            Spacer(modifier = Modifier.height(MaterialTheme.spacing.xl))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier.fillMaxWidth(),
            ) {
                // Left slot: discard. Reserved even when empty so the record
                // button never shifts horizontally when a capture starts.
                Box(modifier = Modifier.size(52.dp), contentAlignment = Alignment.Center) {
                    AnimatedVisibility(visible = isActive, enter = fadeIn(), exit = fadeOut()) {
                        CircleControlButton(
                            icon = Icons.Rounded.Close,
                            contentDescription = "Discard recording",
                            onClick = onDiscardClick,
                        )
                    }
                }

                Spacer(modifier = Modifier.width(MaterialTheme.spacing.xl))

                RecordButton(
                    isRecording = isActive,
                    enabled = true,
                    onClick = onRecordClick,
                )

                Spacer(modifier = Modifier.width(MaterialTheme.spacing.xl))

                Box(modifier = Modifier.size(52.dp), contentAlignment = Alignment.Center) {
                    AnimatedVisibility(visible = isActive, enter = fadeIn(), exit = fadeOut()) {
                        CircleControlButton(
                            icon = if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                            contentDescription = if (isPaused) "Resume recording" else "Pause recording",
                            onClick = onPauseResumeClick,
                            container = MaterialTheme.colorScheme.secondaryContainer,
                            content = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
            }

            if (!isPro && remainingFreeSlots != null && !isActive) {
                Spacer(modifier = Modifier.height(MaterialTheme.spacing.lg))
                Box(
                    modifier = Modifier
                        .clip(MaterialTheme.shapes.small)
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    MaterialTheme.colorScheme.surfaceContainerHigh,
                                    MaterialTheme.colorScheme.surfaceContainerHighest,
                                ),
                            ),
                        )
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                ) {
                    Text(
                        text = when (remainingFreeSlots) {
                            0 -> "Free plan is full - upgrade to keep recording"
                            1 -> "1 free recording slot left"
                            else -> "$remainingFreeSlots free recording slots left"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private fun statusLabel(
    phase: RecorderPhase,
    hasPermission: Boolean,
    interrupted: Boolean,
): String = when {
    !hasPermission -> "MICROPHONE ACCESS NEEDED"
    interrupted -> "PAUSED BY ANOTHER APP - WILL RESUME"
    phase is RecorderPhase.Paused -> "PAUSED"
    phase is RecorderPhase.Recording -> "RECORDING"
    else -> "READY"
}
