package com.vocable.recorder.data.billing

import android.app.Activity
import android.content.Context
import android.util.Log
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.vocable.recorder.core.IsoPeriod
import com.vocable.recorder.domain.model.BillingCall
import com.vocable.recorder.domain.model.BillingErrorCode
import com.vocable.recorder.domain.model.BillingFailure
import com.vocable.recorder.domain.model.PurchaseRecord
import com.vocable.recorder.domain.model.PurchaseStatus
import com.vocable.recorder.domain.model.SubscriptionProduct
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Google Play Billing 7.x, adapted to coroutines.
 *
 * Responsibilities, and nothing else: build the client, turn each async callback
 * into a suspend function, and translate Play's types and int response codes
 * into the app's own. Caching the raw [ProductDetails] is the one piece of state
 * it keeps, because `launchBillingFlow` needs the original object and the
 * offer token alone is not enough.
 */
@Singleton
class PlayBillingGateway @Inject constructor(
    @ApplicationContext context: Context,
) : BillingGateway {

    private val _events = MutableSharedFlow<BillingGatewayEvent>(
        replay = 0,
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    override val events: Flow<BillingGatewayEvent> = _events.asSharedFlow()

    /** Raw Play objects, needed verbatim by `launchBillingFlow`. */
    private val productDetailsCache = ConcurrentHashMap<String, ProductDetails>()

    private val purchasesUpdatedListener = PurchasesUpdatedListener { result, purchases ->
        when (result.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                _events.tryEmit(
                    BillingGatewayEvent.PurchasesUpdated(
                        purchases.orEmpty().map { it.toRecord() },
                    ),
                )
            }

            BillingClient.BillingResponseCode.USER_CANCELED -> {
                _events.tryEmit(BillingGatewayEvent.PurchaseCancelled)
            }

            else -> {
                _events.tryEmit(BillingGatewayEvent.PurchaseFailed(result.toFailure()))
            }
        }
    }

    private val client: BillingClient = BillingClient.newBuilder(context)
        .setListener(purchasesUpdatedListener)
        // Required since Billing 6.2: pending transactions must be opted into
        // explicitly. One-time products are enabled because that is the only
        // category this app could ever add; prepaid subscription plans would
        // need `enablePrepaidPlans()` here as well.
        .enablePendingPurchases(
            PendingPurchasesParams.newBuilder()
                .enableOneTimeProducts()
                .build(),
        )
        .build()

    override val isReady: Boolean get() = client.isReady

    override suspend fun connect(): BillingCall<Unit> = suspendCancellableCoroutine { continuation ->
        if (client.isReady) {
            continuation.resume(BillingCall.Success(Unit))
            return@suspendCancellableCoroutine
        }

        val settled = AtomicBoolean(false)
        client.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(billingResult: BillingResult) {
                if (!settled.compareAndSet(false, true)) return
                if (continuation.isActive) {
                    continuation.resume(billingResult.toCall(Unit))
                }
            }

            override fun onBillingServiceDisconnected() {
                // Fires both as a failed setup and, later, whenever the service
                // dies. Report it either way so the repository can reconnect.
                _events.tryEmit(BillingGatewayEvent.Disconnected)
                if (!settled.compareAndSet(false, true)) return
                if (continuation.isActive) {
                    continuation.resume(
                        BillingCall.Failure(
                            BillingFailure(
                                BillingErrorCode.ServiceDisconnected,
                                "Billing service disconnected during setup",
                            ),
                        ),
                    )
                }
            }
        })
    }

    override fun disconnect() {
        runCatching { client.endConnection() }
    }

    override suspend fun queryProducts(
        productId: String,
    ): BillingCall<List<SubscriptionProduct>> = suspendCancellableCoroutine { continuation ->
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(
                listOf(
                    QueryProductDetailsParams.Product.newBuilder()
                        .setProductId(productId)
                        .setProductType(BillingClient.ProductType.SUBS)
                        .build(),
                ),
            )
            .build()

        client.queryProductDetailsAsync(params) { billingResult, productDetailsList ->
            if (!continuation.isActive) return@queryProductDetailsAsync
            if (billingResult.responseCode != BillingClient.BillingResponseCode.OK) {
                continuation.resume(BillingCall.Failure(billingResult.toFailure()))
                return@queryProductDetailsAsync
            }
            productDetailsList.forEach { details ->
                productDetailsCache[details.productId] = details
            }
            continuation.resume(
                BillingCall.Success(productDetailsList.flatMap { it.toOffers() }),
            )
        }
    }

    override suspend fun queryActivePurchases(): BillingCall<List<PurchaseRecord>> =
        suspendCancellableCoroutine { continuation ->
            val params = QueryPurchasesParams.newBuilder()
                .setProductType(BillingClient.ProductType.SUBS)
                .build()

            client.queryPurchasesAsync(params) { billingResult, purchases ->
                if (!continuation.isActive) return@queryPurchasesAsync
                if (billingResult.responseCode != BillingClient.BillingResponseCode.OK) {
                    continuation.resume(BillingCall.Failure(billingResult.toFailure()))
                } else {
                    continuation.resume(BillingCall.Success(purchases.map { it.toRecord() }))
                }
            }
        }

    override suspend fun acknowledge(purchaseToken: String): BillingCall<Unit> =
        suspendCancellableCoroutine { continuation ->
            val params = AcknowledgePurchaseParams.newBuilder()
                .setPurchaseToken(purchaseToken)
                .build()

            client.acknowledgePurchase(params) { billingResult ->
                if (!continuation.isActive) return@acknowledgePurchase
                continuation.resume(billingResult.toCall(Unit))
            }
        }

    override fun launchPurchaseFlow(
        activity: Activity,
        product: SubscriptionProduct,
    ): BillingCall<Unit> {
        val details = productDetailsCache[product.productId]
            ?: return BillingCall.Failure(
                BillingFailure(
                    BillingErrorCode.ItemUnavailable,
                    "No cached ProductDetails for ${product.productId}",
                ),
            )

        val params = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(
                listOf(
                    BillingFlowParams.ProductDetailsParams.newBuilder()
                        .setProductDetails(details)
                        .setOfferToken(product.offerToken)
                        .build(),
                ),
            )
            .build()

        val result = client.launchBillingFlow(activity, params)
        return result.toCall(Unit)
    }

    // ---- mapping --------------------------------------------------------

    /**
     * Flattens Play's product -> base plan -> offer -> pricing phase tree.
     *
     * A base plan can carry several offers (the plain base offer plus any
     * promotions the Console is running). Where there is more than one, the one
     * with a free trial wins, because that is the offer the paywall advertises.
     */
    private fun ProductDetails.toOffers(): List<SubscriptionProduct> {
        val offers = subscriptionOfferDetails ?: return emptyList()
        return offers
            .mapNotNull { offer ->
                val plan = BillingProducts.planForBasePlan(offer.basePlanId) ?: return@mapNotNull null
                val phases = offer.pricingPhases.pricingPhaseList
                // The recurring phase is the last priced phase; anything before
                // it is an intro price or a trial.
                val recurring = phases.lastOrNull { it.priceAmountMicros > 0L }
                    ?: return@mapNotNull null
                val trial = phases.firstOrNull { it.priceAmountMicros == 0L }

                SubscriptionProduct(
                    productId = productId,
                    plan = plan,
                    offerToken = offer.offerToken,
                    formattedPrice = recurring.formattedPrice,
                    priceAmountMicros = recurring.priceAmountMicros,
                    priceCurrencyCode = recurring.priceCurrencyCode,
                    billingPeriodIso = recurring.billingPeriod,
                    freeTrialDays = trial?.let { IsoPeriod.toApproximateDays(it.billingPeriod) },
                )
            }
            .groupBy { it.plan }
            .values
            .mapNotNull { candidates ->
                candidates.firstOrNull { it.hasFreeTrial } ?: candidates.firstOrNull()
            }
            .sortedBy { it.plan.ordinal }
    }

    private fun Purchase.toRecord(): PurchaseRecord = PurchaseRecord(
        purchaseToken = purchaseToken,
        productIds = products,
        status = when (purchaseState) {
            Purchase.PurchaseState.PURCHASED -> PurchaseStatus.Purchased
            Purchase.PurchaseState.PENDING -> PurchaseStatus.Pending
            else -> PurchaseStatus.Unspecified
        },
        isAcknowledged = isAcknowledged,
        isAutoRenewing = isAutoRenewing,
        purchaseTimeMs = purchaseTime,
        orderId = orderId,
    )

    private fun <T> BillingResult.toCall(value: T): BillingCall<T> =
        if (responseCode == BillingClient.BillingResponseCode.OK) {
            BillingCall.Success(value)
        } else {
            BillingCall.Failure(toFailure())
        }

    @Suppress("DEPRECATION")
    private fun BillingResult.toFailure(): BillingFailure {
        val code = when (responseCode) {
            BillingClient.BillingResponseCode.USER_CANCELED -> BillingErrorCode.UserCancelled
            BillingClient.BillingResponseCode.SERVICE_DISCONNECTED -> BillingErrorCode.ServiceDisconnected
            BillingClient.BillingResponseCode.SERVICE_UNAVAILABLE -> BillingErrorCode.ServiceUnavailable
            BillingClient.BillingResponseCode.BILLING_UNAVAILABLE -> BillingErrorCode.BillingUnavailable
            BillingClient.BillingResponseCode.ITEM_UNAVAILABLE -> BillingErrorCode.ItemUnavailable
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> BillingErrorCode.ItemAlreadyOwned
            BillingClient.BillingResponseCode.ITEM_NOT_OWNED -> BillingErrorCode.ItemNotOwned
            BillingClient.BillingResponseCode.DEVELOPER_ERROR -> BillingErrorCode.DeveloperError
            BillingClient.BillingResponseCode.FEATURE_NOT_SUPPORTED -> BillingErrorCode.FeatureNotSupported
            BillingClient.BillingResponseCode.NETWORK_ERROR -> BillingErrorCode.Network
            else -> BillingErrorCode.Unknown
        }
        if (code == BillingErrorCode.DeveloperError) {
            // Almost always a Console/configuration mistake rather than a
            // runtime problem, so make it loud in the log.
            Log.e(TAG, "DEVELOPER_ERROR from Play: $debugMessage")
        }
        return BillingFailure(code = code, debugMessage = debugMessage.orEmpty())
    }

    private companion object {
        const val TAG = "PlayBilling"
    }
}
