package com.vocable.recorder.data.analytics

import android.util.Log
import com.vocable.recorder.domain.analytics.Analytics
import com.vocable.recorder.domain.analytics.AnalyticsEvent
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Writes the funnel to logcat.
 *
 * Deliberately the only implementation in this repo. A real build binds a
 * second implementation (or a fan-out of several) in [com.vocable.recorder.di.AnalyticsModule]
 * and nothing else in the app changes - no call site imports an SDK, so there
 * is no vendor to rip out later.
 *
 * Filter with: `adb logcat -s VocableAnalytics`
 */
@Singleton
class LogcatAnalytics @Inject constructor() : Analytics {

    override fun track(event: AnalyticsEvent) {
        val params = event.params
            .filterValues { it != null }
            .entries
            .joinToString(separator = " ") { (k, v) -> "$k=$v" }
        if (params.isEmpty()) {
            Log.i(TAG, event.name)
        } else {
            Log.i(TAG, "${event.name} { $params }")
        }
    }

    private companion object {
        const val TAG = "VocableAnalytics"
    }
}
