package com.vocable.recorder.fakes

import android.app.Activity
import com.vocable.recorder.data.billing.BillingGateway
import com.vocable.recorder.data.billing.BillingGatewayEvent
import com.vocable.recorder.domain.model.BillingCall
import com.vocable.recorder.domain.model.PurchaseRecord
import com.vocable.recorder.domain.model.SubscriptionProduct
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Scriptable stand-in for Play.
 *
 * This is the payoff of putting an interface between the repository and
 * `BillingClient`: connection failures, acknowledgement failures, pending
 * purchases and `ITEM_ALREADY_OWNED` are all one line to set up, none of which
 * can be reproduced against the real client in a unit test.
 */
class FakeBillingGateway : BillingGateway {

    private val _events = MutableSharedFlow<BillingGatewayEvent>(
        replay = 0,
        extraBufferCapacity = 32,
        onBufferOverflow = BufferOverflow.SUSPEND,
    )
    override val events: Flow<BillingGatewayEvent> = _events.asSharedFlow()

    private var ready: Boolean = false
    override val isReady: Boolean get() = ready

    /** Queued connect outcomes; the last one repeats once the queue drains. */
    val connectResults: ArrayDeque<BillingCall<Unit>> = ArrayDeque()
    var connectAttempts: Int = 0
        private set

    var productsResult: BillingCall<List<SubscriptionProduct>> =
        BillingCall.Success(emptyList())
    var productQueries: Int = 0
        private set

    var purchasesResult: BillingCall<List<PurchaseRecord>> = BillingCall.Success(emptyList())
    var purchaseQueries: Int = 0
        private set

    val acknowledgeResults: ArrayDeque<BillingCall<Unit>> = ArrayDeque()
    val acknowledgedTokens: MutableList<String> = mutableListOf()

    var launchResult: BillingCall<Unit> = BillingCall.Success(Unit)
    val launchedProducts: MutableList<SubscriptionProduct> = mutableListOf()

    var disconnectCalls: Int = 0
        private set

    override suspend fun connect(): BillingCall<Unit> {
        connectAttempts++
        val result = if (connectResults.isEmpty()) {
            BillingCall.Success(Unit)
        } else {
            connectResults.removeFirst()
        }
        if (result is BillingCall.Success) ready = true
        return result
    }

    override fun disconnect() {
        disconnectCalls++
        ready = false
    }

    override suspend fun queryProducts(productId: String): BillingCall<List<SubscriptionProduct>> {
        productQueries++
        return productsResult
    }

    override suspend fun queryActivePurchases(): BillingCall<List<PurchaseRecord>> {
        purchaseQueries++
        return purchasesResult
    }

    override suspend fun acknowledge(purchaseToken: String): BillingCall<Unit> {
        acknowledgedTokens.add(purchaseToken)
        return if (acknowledgeResults.isEmpty()) {
            BillingCall.Success(Unit)
        } else {
            acknowledgeResults.removeFirst()
        }
    }

    override fun launchPurchaseFlow(
        activity: Activity,
        product: SubscriptionProduct,
    ): BillingCall<Unit> {
        launchedProducts.add(product)
        return launchResult
    }

    suspend fun emit(event: BillingGatewayEvent) {
        _events.emit(event)
    }

    fun forceDisconnected() {
        ready = false
    }
}
