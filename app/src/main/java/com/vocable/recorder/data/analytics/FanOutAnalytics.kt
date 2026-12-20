package com.vocable.recorder.data.analytics

import android.util.Log
import com.vocable.recorder.domain.analytics.Analytics
import com.vocable.recorder.domain.analytics.AnalyticsEvent

/**
 * Sends each event to several sinks, isolating failures.
 *
 * This is the seam a production build uses: bind
 * `FanOutAnalytics(listOf(LogcatAnalytics(), FirebaseAnalyticsSink(...)))` and
 * one SDK throwing on a malformed parameter cannot take down the others or the
 * calling screen.
 */
class FanOutAnalytics(
    private val sinks: List<Analytics>,
) : Analytics {

    override fun track(event: AnalyticsEvent) {
        sinks.forEach { sink ->
            runCatching { sink.track(event) }
                .onFailure { Log.w(TAG, "Analytics sink ${sink::class.java.simpleName} failed", it) }
        }
    }

    private companion object {
        const val TAG = "VocableAnalytics"
    }
}
