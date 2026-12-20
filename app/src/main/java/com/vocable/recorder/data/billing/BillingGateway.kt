package com.vocable.recorder.data.billing

import android.app.Activity
import com.vocable.recorder.domain.model.BillingCall
import com.vocable.recorder.domain.model.BillingFailure
import com.vocable.recorder.domain.model.PurchaseRecord
import com.vocable.recorder.domain.model.SubscriptionProduct
import kotlinx.coroutines.flow.Flow

/** Asynchronous signals the Play client pushes at us, un-asked. */
sealed interface BillingGatewayEvent {
    /** `onPurchasesUpdated` with OK. */
    data class PurchasesUpdated(val purchases: List<PurchaseRecord>) : BillingGatewayEvent

    data object PurchaseCancelled : BillingGatewayEvent

    data class PurchaseFailed(val failure: BillingFailure) : BillingGatewayEvent

    /** The service went away; the repository should reconnect with backoff. */
    data object Disconnected : BillingGatewayEvent
}

/**
 * Thin, suspendable wrapper over `BillingClient`.
 *
 * This interface is the reason the billing *policy* is testable. `ProductDetails`
 * and `Purchase` are final Play classes with no public constructors, so any
 * class that handles them directly can only be tested on a device with a real
 * Play account. Translating them into app types at this boundary means
 * [BillingRepositoryImpl] - where the retry, acknowledgement and entitlement
 * rules actually live - can be driven by a fake in a plain JUnit test.
 *
 * Only callback-to-coroutine adaptation and type mapping belong in the
 * implementation. No retry logic, no caching of decisions, no business rules.
 */
interface BillingGateway {

    val events: Flow<BillingGatewayEvent>

    val isReady: Boolean

    /** Establishes the connection. One attempt; retries are the caller's job. */
    suspend fun connect(): BillingCall<Unit>

    fun disconnect()

    suspend fun queryProducts(productId: String): BillingCall<List<SubscriptionProduct>>

    /** Active and pending subscriptions Play knows about for this user/device. */
    suspend fun queryActivePurchases(): BillingCall<List<PurchaseRecord>>

    suspend fun acknowledge(purchaseToken: String): BillingCall<Unit>

    /** Synchronous: the result only says whether the sheet was launched. */
    fun launchPurchaseFlow(activity: Activity, product: SubscriptionProduct): BillingCall<Unit>
}
