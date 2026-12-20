package com.vocable.recorder.fakes

import com.vocable.recorder.domain.analytics.Analytics
import com.vocable.recorder.domain.analytics.AnalyticsEvent

/** Records every event so tests can assert on the funnel. */
class FakeAnalytics : Analytics {

    val events = mutableListOf<AnalyticsEvent>()

    override fun track(event: AnalyticsEvent) {
        events.add(event)
    }

    fun names(): List<String> = events.map { it.name }

    fun paramsFor(name: String): Map<String, Any?> =
        events.first { it.name == name }.params

    fun countOf(name: String): Int = events.count { it.name == name }

    fun clear() = events.clear()
}
