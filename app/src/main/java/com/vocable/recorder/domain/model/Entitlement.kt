package com.vocable.recorder.domain.model

/**
 * What the user is allowed to do right now.
 *
 * Derived from live purchase state on every read. There is deliberately no
 * "isPro" boolean persisted anywhere: a cached flag survives refunds,
 * cancellations and clock changes, and that is how people end up with
 * permanently free Pro.
 */
data class Entitlement(
    val isPro: Boolean,
    val source: EntitlementSource,
) {
    companion object {
        val Free = Entitlement(isPro = false, source = EntitlementSource.None)
    }
}

enum class EntitlementSource {
    None,

    /** An acknowledged, active Play subscription. */
    PlaySubscription,

    /** Purchased but acknowledgement has not completed yet. Still entitled. */
    PlaySubscriptionUnacknowledged,
}

/** Free-tier ceilings. `null` means unlimited. */
data class TierLimits(
    val maxRecordingDurationMs: Long?,
    val maxSavedRecordings: Int?,
    val maxTranscriptionDurationMs: Long?,
    val canExportTranscript: Boolean,
) {
    companion object {
        val Unlimited = TierLimits(
            maxRecordingDurationMs = null,
            maxSavedRecordings = null,
            maxTranscriptionDurationMs = null,
            canExportTranscript = true,
        )
    }
}
