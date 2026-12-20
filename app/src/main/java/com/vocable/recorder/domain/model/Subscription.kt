package com.vocable.recorder.domain.model

/**
 * The two plans Vocable sells. Both are base plans of a single subscription
 * product, which is what Play expects for an upgrade/downgrade pair.
 *
 * The base-plan ids themselves live in `BillingProducts` in the data layer, so
 * the Play Console naming is configurable without touching the domain.
 */
enum class SubscriptionPlan(val analyticsId: String) {
    Monthly("monthly"),
    Annual("annual"),
}

/**
 * A purchasable offer, flattened from Play's product/base-plan/offer tree into
 * the one shape the paywall needs.
 */
data class SubscriptionProduct(
    val productId: String,
    val plan: SubscriptionPlan,
    /** Play's token for the specific offer; required to launch the flow. */
    val offerToken: String,
    val formattedPrice: String,
    val priceAmountMicros: Long,
    val priceCurrencyCode: String,
    /** ISO-8601 period of the recurring phase, e.g. "P1M" or "P1Y". */
    val billingPeriodIso: String,
    /** Days of free trial in the leading phase, or null when there is none. */
    val freeTrialDays: Int? = null,
) {
    val hasFreeTrial: Boolean get() = (freeTrialDays ?: 0) > 0
}

/** Mirrors `Purchase.PurchaseState` without leaking the Play types upwards. */
enum class PurchaseStatus { Purchased, Pending, Unspecified }

data class PurchaseRecord(
    val purchaseToken: String,
    val productIds: List<String>,
    val status: PurchaseStatus,
    val isAcknowledged: Boolean,
    val isAutoRenewing: Boolean,
    val purchaseTimeMs: Long,
    val orderId: String? = null,
)

/** Connection lifecycle of the billing client, for diagnostics and retry UI. */
sealed interface BillingConnectionState {
    data object Disconnected : BillingConnectionState
    data object Connecting : BillingConnectionState
    data object Connected : BillingConnectionState
    data class Unavailable(val reason: BillingFailure) : BillingConnectionState
}

/** Normalised billing failure. Keeps Play's int codes out of the UI. */
data class BillingFailure(
    val code: BillingErrorCode,
    val debugMessage: String = "",
)

enum class BillingErrorCode {
    UserCancelled,
    ServiceDisconnected,
    ServiceUnavailable,
    BillingUnavailable,
    ItemUnavailable,
    ItemAlreadyOwned,
    ItemNotOwned,
    DeveloperError,
    FeatureNotSupported,
    Network,
    Unknown,
    ;

    /** Worth retrying automatically with backoff. */
    val isTransient: Boolean
        get() = this == ServiceDisconnected || this == ServiceUnavailable || this == Network
}

/** Result of a call into the billing gateway. */
sealed interface BillingCall<out T> {
    data class Success<T>(val value: T) : BillingCall<T>
    data class Failure(val failure: BillingFailure) : BillingCall<Nothing>
}

fun <T> BillingCall<T>.valueOrNull(): T? = when (this) {
    is BillingCall.Success -> value
    is BillingCall.Failure -> null
}

fun BillingCall<*>.failureOrNull(): BillingFailure? = when (this) {
    is BillingCall.Success -> null
    is BillingCall.Failure -> failure
}
