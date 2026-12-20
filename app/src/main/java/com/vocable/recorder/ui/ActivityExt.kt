package com.vocable.recorder.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper

/**
 * Walks the `ContextWrapper` chain to find the hosting activity.
 *
 * Needed because Play's purchase sheet is activity-scoped and Compose only hands
 * out a `Context`. Returns null rather than throwing: a composable can be
 * previewed or hosted in something that is not an activity, and the call sites
 * treat "no activity" as a purchase failure they can report.
 */
tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
