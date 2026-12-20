package com.vocable.recorder.data.billing

import android.app.Activity
import android.util.Log
import com.vocable.recorder.di.ApplicationScope
import com.vocable.recorder.domain.model.BillingCall
import com.vocable.recorder.domain.model.BillingConnectionState
import com.vocable.recorder.domain.model.BillingErrorCode
import com.vocable.recorder.domain.model.BillingFailure
import com.vocable.recorder.domain.model.PurchaseRecord
import com.vocable.recorder.domain.model.PurchaseStatus
import com.vocable.recorder.domain.model.SubscriptionProduct
import com.vocable.recorder.domain.repository.BillingPurchaseEvent
import com.vocable.recorder.domain.repository.BillingRepository
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Billing policy: connection lifecycle, product cache, acknowledgement and
 * entitlement restoration.
 *
 * The four things that actually matter in a subscription app, and how they are
 * handled here:
 *
 * 1. **Reconnect.** The Play service is killed routinely (updates, low memory).
 *    [connectWithRetry] retries transient failures with exponential backoff and
 *    gives up on permanent ones - a device with no Play Store should settle into
 *    `Unavailable`, not spin forever.
 *
 * 2. **Acknowledge within three days.** Play auto-refunds any purchase that is
 *    not acknowledged within 72 hours. Acknowledgement is attempted as soon as a
 *    purchase is seen, retried on transient failure, and - the important part -
 *    re-attempted on every single app start, because the process can die between
 *    the purchase and the acknowledgement, and the next launch is then the only
 *    remaining chance to get it right.
 *
 * 3. **Pending purchases.** A `PENDING` purchase (cash, carrier billing, parental
 *    approval) is *not* an entitlement. It is surfaced as its own event so the
 *    UI can say "waiting for payment" instead of silently doing nothing, and it
 *    is never acknowledged - acknowledging a pending purchase is a no-op that
 *    hides the real state.
 *
 * 4. **Restore on every start.** [start] always calls `queryPurchasesAsync`.
 *    That is what makes a reinstall, a new device, or a purchase completed in
 *    the Play Store app show up without the user pressing "restore".
 */
@Singleton
class BillingRepositoryImpl @Inject constructor(
    private val gateway: BillingGateway,
    @ApplicationScope private val scope: CoroutineScope,
) : BillingRepository {

    private val _connectionState =
        MutableStateFlow<BillingConnectionState>(BillingConnectionState.Disconnected)
    override val connectionState: StateFlow<BillingConnectionState> = _connectionState.asStateFlow()

    private val _products = MutableStateFlow<List<SubscriptionProduct>>(emptyList())
    override val products: StateFlow<List<SubscriptionProduct>> = _products.asStateFlow()

    private val _purchases = MutableStateFlow<List<PurchaseRecord>>(emptyList())
    override val purchases: StateFlow<List<PurchaseRecord>> = _purchases.asStateFlow()

    private val _purchaseEvents = MutableSharedFlow<BillingPurchaseEvent>(
        replay = 0,
        extraBufferCapacity = 8,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    override val purchaseEvents: SharedFlow<BillingPurchaseEvent> = _purchaseEvents.asSharedFlow()

    private val started = AtomicBoolean(false)
    private val connectMutex = Mutex()

    /** Tokens we have already acknowledged in this process; avoids churn. */
    private val acknowledged = mutableSetOf<String>()

    override fun start() {
        if (!started.compareAndSet(false, true)) return
        scope.launch { observeGateway() }
        scope.launch { connectAndSync() }
    }

    override suspend fun refreshPurchases(): Boolean {
        if (!gateway.isReady) {
            // Someone asked for a refresh before - or after - the connection was
            // up. Re-establish it rather than reporting a spurious failure.
            if (connectWithRetry() !is BillingCall.Success) return false
        }
        return when (val result = gateway.queryActivePurchases()) {
            is BillingCall.Success -> {
                // emitEvents = false: restoring an existing subscription is not
                // a conversion and must not fire purchase_completed.
                processPurchases(result.value, emitEvents = false)
                true
            }

            is BillingCall.Failure -> {
                Log.w(TAG, "queryPurchasesAsync failed: ${result.failure}")
                false
            }
        }
    }

    override fun launchPurchaseFlow(activity: Activity, product: SubscriptionProduct) {
        when (val result = gateway.launchPurchaseFlow(activity, product)) {
            is BillingCall.Success -> Unit
            is BillingCall.Failure -> {
                _purchaseEvents.tryEmit(BillingPurchaseEvent.Failed(result.failure))
            }
        }
    }

    // ---- connection -----------------------------------------------------

    private suspend fun connectAndSync() {
        if (connectWithRetry() !is BillingCall.Success) return
        refreshProducts()
        refreshPurchases()
    }

    /**
     * One connection attempt per iteration, backing off between transient
     * failures. Guarded by a mutex so a disconnect event arriving while a
     * reconnect is already in flight does not start a second loop.
     */
    private suspend fun connectWithRetry(): BillingCall<Unit> = connectMutex.withLock {
        if (gateway.isReady) {
            _connectionState.value = BillingConnectionState.Connected
            return@withLock BillingCall.Success(Unit)
        }

        var attempt = 0
        var lastResult: BillingCall<Unit> = BillingCall.Failure(
            BillingFailure(BillingErrorCode.Unknown, "Billing connection never attempted"),
        )

        while (attempt < MAX_CONNECT_ATTEMPTS) {
            _connectionState.value = BillingConnectionState.Connecting
            val result = gateway.connect()
            lastResult = result

            when (result) {
                is BillingCall.Success -> {
                    _connectionState.value = BillingConnectionState.Connected
                    return@withLock result
                }

                is BillingCall.Failure -> {
                    val failure = result.failure
                    if (!failure.code.isTransient) {
                        Log.w(TAG, "Billing permanently unavailable: $failure")
                        _connectionState.value = BillingConnectionState.Unavailable(failure)
                        return@withLock result
                    }
                    _connectionState.value = BillingConnectionState.Disconnected
                    val completedAttempts = attempt
                    attempt++
                    if (attempt < MAX_CONNECT_ATTEMPTS) {
                        delay(backoffDelayMs(completedAttempts))
                    }
                }
            }
        }

        val exhausted = (lastResult as? BillingCall.Failure)?.failure
        if (exhausted != null) {
            Log.w(TAG, "Billing unavailable after $MAX_CONNECT_ATTEMPTS attempts: $exhausted")
            _connectionState.value = BillingConnectionState.Unavailable(exhausted)
        }
        lastResult
    }

    private suspend fun refreshProducts() {
        when (val result = gateway.queryProducts(BillingProducts.proProductId)) {
            is BillingCall.Success -> {
                if (result.value.isEmpty()) {
                    Log.w(
                        TAG,
                        "No offers for ${BillingProducts.proProductId}. Check that the product " +
                            "is active and that the base plan ids match BillingProducts.",
                    )
                }
                _products.value = result.value
            }

            is BillingCall.Failure -> {
                Log.w(TAG, "queryProductDetails failed: ${result.failure}")
            }
        }
    }

    // ---- purchases ------------------------------------------------------

    private suspend fun observeGateway() {
        gateway.events.collect { event ->
            when (event) {
                is BillingGatewayEvent.PurchasesUpdated -> {
                    processPurchases(event.purchases, emitEvents = true)
                }

                BillingGatewayEvent.PurchaseCancelled -> {
                    _purchaseEvents.emit(BillingPurchaseEvent.Cancelled)
                }

                is BillingGatewayEvent.PurchaseFailed -> {
                    if (event.failure.code == BillingErrorCode.ItemAlreadyOwned) {
                        // The user already owns it but this device does not know:
                        // a re-query turns the error into an entitlement.
                        refreshPurchases()
                    }
                    _purchaseEvents.emit(BillingPurchaseEvent.Failed(event.failure))
                }

                BillingGatewayEvent.Disconnected -> {
                    _connectionState.value = BillingConnectionState.Disconnected
                    scope.launch { connectAndSync() }
                }
            }
        }
    }

    private suspend fun processPurchases(incoming: List<PurchaseRecord>, emitEvents: Boolean) {
        _purchases.value = incoming

        for (purchase in incoming) {
            when (purchase.status) {
                PurchaseStatus.Purchased -> {
                    if (!purchase.isAcknowledged) {
                        acknowledgeWithRetry(purchase)
                    }
                    if (emitEvents) {
                        _purchaseEvents.emit(BillingPurchaseEvent.Completed(purchase))
                    }
                }

                PurchaseStatus.Pending -> {
                    // Deliberately not acknowledged and deliberately not
                    // entitling: the money has not moved yet.
                    if (emitEvents) {
                        _purchaseEvents.emit(BillingPurchaseEvent.Pending(purchase))
                    }
                }

                PurchaseStatus.Unspecified -> {
                    Log.w(TAG, "Purchase in UNSPECIFIED_STATE; ignoring")
                }
            }
        }
    }

    /**
     * Acknowledges, retrying transient failures.
     *
     * On success the local record is flipped to acknowledged so the entitlement
     * source stops reporting "unacknowledged" without waiting for a re-query.
     */
    private suspend fun acknowledgeWithRetry(purchase: PurchaseRecord) {
        if (!acknowledged.add(purchase.purchaseToken)) return

        var attempt = 0
        while (attempt < MAX_ACK_ATTEMPTS) {
            when (val result = gateway.acknowledge(purchase.purchaseToken)) {
                is BillingCall.Success -> {
                    _purchases.value = _purchases.value.map { record ->
                        if (record.purchaseToken == purchase.purchaseToken) {
                            record.copy(isAcknowledged = true)
                        } else {
                            record
                        }
                    }
                    return
                }

                is BillingCall.Failure -> {
                    val failure = result.failure
                    if (!failure.code.isTransient) {
                        Log.e(TAG, "Acknowledgement rejected permanently: $failure")
                        acknowledged.remove(purchase.purchaseToken)
                        return
                    }
                    attempt++
                    if (attempt >= MAX_ACK_ATTEMPTS) break
                    delay(backoffDelayMs(attempt))
                }
            }
        }

        // Allow the next app start to try again. Play gives us three days, and
        // start() re-queries purchases every launch, so a few failed attempts
        // now are recoverable - silently giving up is not.
        acknowledged.remove(purchase.purchaseToken)
        Log.e(
            TAG,
            "Could not acknowledge ${purchase.purchaseToken.take(8)}... after $MAX_ACK_ATTEMPTS " +
                "attempts; will retry on next start",
        )
    }

    companion object {
        private const val TAG = "BillingRepository"

        const val MAX_CONNECT_ATTEMPTS = 5
        const val MAX_ACK_ATTEMPTS = 3
        const val BASE_BACKOFF_MS = 1_000L
        const val MAX_BACKOFF_MS = 30_000L

        /**
         * Exponential backoff: 1s, 2s, 4s, 8s, capped at 30s.
         *
         * Pure and public so the sequence is asserted in tests. A production
         * build facing real server load would add jitter here; with a per-device
         * local service there is no thundering herd to spread out.
         */
        fun backoffDelayMs(attempt: Int): Long {
            val safeAttempt = attempt.coerceIn(0, 16)
            val scaled = BASE_BACKOFF_MS shl safeAttempt
            return min(scaled, MAX_BACKOFF_MS)
        }
    }
}
