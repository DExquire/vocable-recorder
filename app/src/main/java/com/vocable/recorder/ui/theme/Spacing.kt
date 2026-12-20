package com.vocable.recorder.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * One spacing scale for the whole app.
 *
 * Hard-coded `16.dp` sprinkled through 20 composables is how a layout drifts;
 * a named scale makes "why is this gap different" an answerable question.
 */
@Immutable
data class Spacing(
    val none: Dp = 0.dp,
    val xxs: Dp = 2.dp,
    val xs: Dp = 4.dp,
    val sm: Dp = 8.dp,
    val md: Dp = 12.dp,
    val lg: Dp = 16.dp,
    val xl: Dp = 24.dp,
    val xxl: Dp = 32.dp,
    val xxxl: Dp = 48.dp,
    /** Default horizontal page inset. */
    val screen: Dp = 20.dp,
)

internal val LocalSpacing = staticCompositionLocalOf { Spacing() }
