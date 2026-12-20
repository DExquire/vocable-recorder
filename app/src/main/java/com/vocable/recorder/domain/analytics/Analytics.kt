package com.vocable.recorder.domain.analytics

/**
 * The only analytics surface the app knows about.
 *
 * Nothing above the data layer imports an SDK. Swapping the logging
 * implementation for Firebase/Amplitude/an in-house endpoint is a change to one
 * Hilt binding, and every call site keeps compiling.
 */
interface Analytics {
    fun track(event: AnalyticsEvent)
}

/**
 * Closed set of events. A sealed hierarchy rather than free-form strings so a
 * typo cannot silently kill a funnel step, and so the parameter names for one
 * event are defined in exactly one place.
 */
sealed class AnalyticsEvent(
    val name: String,
    val params: Map<String, Any?> = emptyMap(),
) {

    // ---- Paywall funnel -------------------------------------------------

    data class PaywallShown(
        val variant: String,
        val source: String,
    ) : AnalyticsEvent(
        name = "paywall_shown",
        params = mapOf("variant" to variant, "source" to source),
    )

    data class PlanSelected(
        val variant: String,
        val plan: String,
    ) : AnalyticsEvent(
        name = "paywall_plan_selected",
        params = mapOf("variant" to variant, "plan" to plan),
    )

    data class PurchaseStarted(
        val variant: String,
        val plan: String,
        val productId: String,
    ) : AnalyticsEvent(
        name = "purchase_started",
        params = mapOf("variant" to variant, "plan" to plan, "product_id" to productId),
    )

    data class PurchaseCompleted(
        val variant: String,
        val plan: String,
        val productId: String,
        val orderId: String?,
    ) : AnalyticsEvent(
        name = "purchase_completed",
        params = mapOf(
            "variant" to variant,
            "plan" to plan,
            "product_id" to productId,
            "order_id" to orderId,
        ),
    )

    data class PurchaseCancelled(
        val variant: String,
        val plan: String,
    ) : AnalyticsEvent(
        name = "purchase_cancelled",
        params = mapOf("variant" to variant, "plan" to plan),
    )

    data class PurchaseFailed(
        val variant: String,
        val plan: String,
        val reason: String,
    ) : AnalyticsEvent(
        name = "purchase_failed",
        params = mapOf("variant" to variant, "plan" to plan, "reason" to reason),
    )

    data class PurchasePending(
        val variant: String,
        val plan: String,
    ) : AnalyticsEvent(
        name = "purchase_pending",
        params = mapOf("variant" to variant, "plan" to plan),
    )

    // ---- Product usage --------------------------------------------------

    data object RecordingStarted : AnalyticsEvent("recording_started")

    data class RecordingCompleted(val durationMs: Long) :
        AnalyticsEvent("recording_completed", mapOf("duration_ms" to durationMs))

    data class RecordingDiscarded(val reason: String) :
        AnalyticsEvent("recording_discarded", mapOf("reason" to reason))

    /** The user hit a free-tier ceiling. [limit] is the limit's identifier. */
    data class LimitReached(val limit: String, val value: Long) :
        AnalyticsEvent("limit_reached", mapOf("limit" to limit, "value" to value))

    data object TranscriptionRequested : AnalyticsEvent("transcription_requested")

    data class TranscriptionCompleted(val characters: Int) :
        AnalyticsEvent("transcription_completed", mapOf("characters" to characters))

    data class TranscriptionFailed(val error: String) :
        AnalyticsEvent("transcription_failed", mapOf("error" to error))

    data class EntitlementChanged(val isPro: Boolean, val source: String) :
        AnalyticsEvent("entitlement_changed", mapOf("is_pro" to isPro, "source" to source))
}
