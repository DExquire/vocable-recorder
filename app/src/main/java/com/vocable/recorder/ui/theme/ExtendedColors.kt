package com.vocable.recorder.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Colours Material's role set has no slot for.
 *
 * Exposed through a [staticCompositionLocalOf] so components read them the same
 * way they read `MaterialTheme.colorScheme`, instead of importing raw colour
 * constants and quietly breaking in dark mode.
 */
@Immutable
data class VocableColors(
    val record: Color,
    val onRecord: Color,
    val recordContainer: Color,
    val onRecordContainer: Color,
    val waveformStart: Color,
    val waveformEnd: Color,
    val waveformInactive: Color,
    val pro: Color,
    val onPro: Color,
    val proContainer: Color,
    val onProContainer: Color,
)

internal val LightVocableColors = VocableColors(
    record = RecordLight,
    onRecord = PaperN100,
    recordContainer = RecordContainerLight,
    onRecordContainer = Color(0xFF410009),
    waveformStart = WaveStartLight,
    waveformEnd = WaveEndLight,
    waveformInactive = Color(0xFFCFC9DC),
    pro = ProLight,
    onPro = PaperN100,
    proContainer = ProContainerLight,
    onProContainer = Color(0xFF2B1800),
)

internal val DarkVocableColors = VocableColors(
    record = RecordDark,
    onRecord = Color(0xFF410009),
    recordContainer = RecordContainerDark,
    onRecordContainer = Color(0xFFFFDADD),
    waveformStart = WaveStartDark,
    waveformEnd = WaveEndDark,
    waveformInactive = Color(0xFF3C3A49),
    pro = ProDark,
    onPro = Color(0xFF3A2600),
    proContainer = ProContainerDark,
    onProContainer = Color(0xFFFFE9C2),
)

internal val LocalVocableColors = staticCompositionLocalOf { LightVocableColors }
