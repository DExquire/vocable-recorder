package com.vocable.recorder.domain.repository

import android.app.Activity
import com.vocable.recorder.domain.model.BillingConnectionState
import com.vocable.recorder.domain.model.BillingFailure
import com.vocable.recorder.domain.model.PurchaseRecord
import com.vocable.recorder.domain.model.SubscriptionProduct
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * One-shot results of a purchase attempt, for the analytics funnel and for
 * user-facing messaging.
 */
sealed interface BillingPurchaseEvent {
    data class Completed(val purchase: PurchaseRecord) : BillingPurchaseEvent

    /** Slow payment method (carrier billing, cash). Not entitled yet. */
    data class Pending(val purchase: PurchaseRecord) : BillingPurchaseEvent

    data object Cancelled : BillingPurchaseEvent
    data class Failed(val failure: BillingFailure) : BillingPurchaseEvent
}

/**
 * Everything the app knows about Google Play Billing.
 *
 * [Activity] appears in [launchPurchaseFlow] because Play's purchase sheet is
 * genuinely activity-scoped; it is the one platform type the domain cannot
 * reasonably hide. Everything else - product details, purchase state, error
 * codes - is translated into app types at the data boundary.
 */
interface BillingRepository {

    val connectionState: StateFlow<BillingConnectionState>

    /** Offers available to buy. Empty until product details come back. */
    val products: StateFlow<List<SubscriptionProduct>>

    /** Purchases Play currently reports for this user on this device. */
    val purchases: StateFlow<List<PurchaseRecord>>

    val purchaseEvents: SharedFlow<BillingPurchaseEvent>

    /**
     * Connects (with backoff), loads product details and restores entitlements.
     * Called once per process start; safe to call again.
     */
    fun start()

    /** Re-reads purchases from Play. Returns false if the call failed. */
    suspend fun refreshPurchases(): Boolean

    fun launchPurchaseFlow(activity: Activity, product: SubscriptionProduct)
}
