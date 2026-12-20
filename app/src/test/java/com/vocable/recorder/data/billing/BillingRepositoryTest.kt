package com.vocable.recorder.data.billing

import app.cash.turbine.test
import com.vocable.recorder.domain.model.BillingCall
import com.vocable.recorder.domain.model.BillingConnectionState
import com.vocable.recorder.domain.model.BillingErrorCode
import com.vocable.recorder.domain.model.BillingFailure
import com.vocable.recorder.domain.model.PurchaseRecord
import com.vocable.recorder.domain.model.PurchaseStatus
import com.vocable.recorder.domain.model.SubscriptionPlan
import com.vocable.recorder.domain.model.SubscriptionProduct
import com.vocable.recorder.domain.repository.BillingPurchaseEvent
import com.vocable.recorder.fakes.FakeBillingGateway
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Billing state transitions.
 *
 * Everything here is driven through [FakeBillingGateway]; no Play client, no
 * device, no test account. The behaviours being pinned down are the ones that
 * cost real money when they go wrong: reconnecting, acknowledging inside the
 * three-day window, and refusing to entitle a pending purchase.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BillingRepositoryTest {

    private val gateway = FakeBillingGateway()

    private fun purchase(
        token: String = "token-1",
        status: PurchaseStatus = PurchaseStatus.Purchased,
        acknowledged: Boolean = false,
    ) = PurchaseRecord(
        purchaseToken = token,
        productIds = listOf(BillingProducts.proProductId),
        status = status,
        isAcknowledged = acknowledged,
        isAutoRenewing = true,
        purchaseTimeMs = 1_000L,
        orderId = "order-$token",
    )

    private val monthly = SubscriptionProduct(
        productId = BillingProducts.proProductId,
        plan = SubscriptionPlan.Monthly,
        offerToken = "offer-monthly",
        formattedPrice = "$4.99",
        priceAmountMicros = 4_990_000L,
        priceCurrencyCode = "USD",
        billingPeriodIso = "P1M",
    )

    @Test
    fun `start connects, loads products and restores purchases`() = runTest {
        gateway.productsResult = BillingCall.Success(listOf(monthly))
        gateway.purchasesResult = BillingCall.Success(listOf(purchase(acknowledged = true)))
        val repository = BillingRepositoryImpl(gateway, backgroundScope)

        repository.start()
        advanceUntilIdle()

        assertEquals(1, gateway.connectAttempts)
        assertEquals(1, gateway.productQueries)
        assertEquals(1, gateway.purchaseQueries)
        assertEquals(BillingConnectionState.Connected, repository.connectionState.value)
        assertEquals(listOf(monthly), repository.products.value)
        assertEquals(1, repository.purchases.value.size)
    }

    @Test
    fun `start is idempotent`() = runTest {
        val repository = BillingRepositoryImpl(gateway, backgroundScope)

        repository.start()
        repository.start()
        repository.start()
        advanceUntilIdle()

        assertEquals(1, gateway.connectAttempts)
    }

    @Test
    fun `transient connection failures are retried until they succeed`() = runTest {
        gateway.connectResults.addAll(
            listOf(
                BillingCall.Failure(BillingFailure(BillingErrorCode.ServiceDisconnected)),
                BillingCall.Failure(BillingFailure(BillingErrorCode.Network)),
                BillingCall.Success(Unit),
            ),
        )
        val repository = BillingRepositoryImpl(gateway, backgroundScope)

        repository.start()
        advanceUntilIdle()

        assertEquals(3, gateway.connectAttempts)
        assertEquals(BillingConnectionState.Connected, repository.connectionState.value)
    }

    @Test
    fun `permanent failures are not retried`() = runTest {
        val failure = BillingFailure(BillingErrorCode.BillingUnavailable, "no play store")
        gateway.connectResults.add(BillingCall.Failure(failure))
        val repository = BillingRepositoryImpl(gateway, backgroundScope)

        repository.start()
        advanceUntilIdle()

        assertEquals(1, gateway.connectAttempts)
        assertEquals(
            BillingConnectionState.Unavailable(failure),
            repository.connectionState.value,
        )
        // Nothing else should have been attempted against a dead connection.
        assertEquals(0, gateway.productQueries)
    }

    @Test
    fun `retries give up after the configured maximum`() = runTest {
        repeat(BillingRepositoryImpl.MAX_CONNECT_ATTEMPTS + 3) {
            gateway.connectResults.add(
                BillingCall.Failure(BillingFailure(BillingErrorCode.ServiceDisconnected)),
            )
        }
        val repository = BillingRepositoryImpl(gateway, backgroundScope)

        repository.start()
        advanceUntilIdle()

        assertEquals(BillingRepositoryImpl.MAX_CONNECT_ATTEMPTS, gateway.connectAttempts)
        assertTrue(repository.connectionState.value is BillingConnectionState.Unavailable)
    }

    @Test
    fun `backoff grows exponentially and is capped`() {
        assertEquals(1_000L, BillingRepositoryImpl.backoffDelayMs(0))
        assertEquals(2_000L, BillingRepositoryImpl.backoffDelayMs(1))
        assertEquals(4_000L, BillingRepositoryImpl.backoffDelayMs(2))
        assertEquals(8_000L, BillingRepositoryImpl.backoffDelayMs(3))
        assertEquals(16_000L, BillingRepositoryImpl.backoffDelayMs(4))
        assertEquals(BillingRepositoryImpl.MAX_BACKOFF_MS, BillingRepositoryImpl.backoffDelayMs(5))
        assertEquals(BillingRepositoryImpl.MAX_BACKOFF_MS, BillingRepositoryImpl.backoffDelayMs(40))
    }

    @Test
    fun `restoring acknowledges an unacknowledged purchase`() = runTest {
        gateway.purchasesResult = BillingCall.Success(listOf(purchase(acknowledged = false)))
        val repository = BillingRepositoryImpl(gateway, backgroundScope)

        repository.start()
        advanceUntilIdle()

        assertEquals(listOf("token-1"), gateway.acknowledgedTokens)
        assertTrue(repository.purchases.value.single().isAcknowledged)
    }

    @Test
    fun `restoring does not report a purchase as a new conversion`() = runTest {
        gateway.purchasesResult = BillingCall.Success(listOf(purchase(acknowledged = true)))
        val repository = BillingRepositoryImpl(gateway, backgroundScope)

        repository.purchaseEvents.test {
            repository.start()
            advanceUntilIdle()
            expectNoEvents()
        }
    }

    @Test
    fun `a purchase arriving from the listener is acknowledged and reported`() = runTest {
        val repository = BillingRepositoryImpl(gateway, backgroundScope)
        repository.start()
        advanceUntilIdle()

        repository.purchaseEvents.test {
            gateway.emit(
                BillingGatewayEvent.PurchasesUpdated(listOf(purchase(acknowledged = false))),
            )
            advanceUntilIdle()

            val event = awaitItem()
            assertTrue(event is BillingPurchaseEvent.Completed)
            assertEquals(listOf("token-1"), gateway.acknowledgedTokens)
        }
    }

    @Test
    fun `a pending purchase is reported but never acknowledged`() = runTest {
        val repository = BillingRepositoryImpl(gateway, backgroundScope)
        repository.start()
        advanceUntilIdle()

        repository.purchaseEvents.test {
            gateway.emit(
                BillingGatewayEvent.PurchasesUpdated(
                    listOf(purchase(status = PurchaseStatus.Pending)),
                ),
            )
            advanceUntilIdle()

            assertTrue(awaitItem() is BillingPurchaseEvent.Pending)
        }

        assertTrue(gateway.acknowledgedTokens.isEmpty())
        assertEquals(PurchaseStatus.Pending, repository.purchases.value.single().status)
    }

    @Test
    fun `a cancelled purchase is reported as cancelled`() = runTest {
        val repository = BillingRepositoryImpl(gateway, backgroundScope)
        repository.start()
        advanceUntilIdle()

        repository.purchaseEvents.test {
            gateway.emit(BillingGatewayEvent.PurchaseCancelled)
            advanceUntilIdle()

            assertEquals(BillingPurchaseEvent.Cancelled, awaitItem())
        }
    }

    @Test
    fun `a failed purchase is reported with its error code`() = runTest {
        val repository = BillingRepositoryImpl(gateway, backgroundScope)
        repository.start()
        advanceUntilIdle()

        repository.purchaseEvents.test {
            gateway.emit(
                BillingGatewayEvent.PurchaseFailed(
                    BillingFailure(BillingErrorCode.DeveloperError, "bad offer token"),
                ),
            )
            advanceUntilIdle()

            val event = awaitItem()
            assertTrue(event is BillingPurchaseEvent.Failed)
            assertEquals(
                BillingErrorCode.DeveloperError,
                (event as BillingPurchaseEvent.Failed).failure.code,
            )
        }
    }

    @Test
    fun `item already owned triggers a purchase re-query`() = runTest {
        val repository = BillingRepositoryImpl(gateway, backgroundScope)
        repository.start()
        advanceUntilIdle()
        val queriesAfterStart = gateway.purchaseQueries

        gateway.purchasesResult = BillingCall.Success(listOf(purchase(acknowledged = true)))
        gateway.emit(
            BillingGatewayEvent.PurchaseFailed(
                BillingFailure(BillingErrorCode.ItemAlreadyOwned),
            ),
        )
        advanceUntilIdle()

        assertEquals(queriesAfterStart + 1, gateway.purchaseQueries)
        assertEquals(1, repository.purchases.value.size)
    }

    @Test
    fun `acknowledgement is retried after a transient failure`() = runTest {
        gateway.acknowledgeResults.addAll(
            listOf(
                BillingCall.Failure(BillingFailure(BillingErrorCode.Network)),
                BillingCall.Success(Unit),
            ),
        )
        gateway.purchasesResult = BillingCall.Success(listOf(purchase(acknowledged = false)))
        val repository = BillingRepositoryImpl(gateway, backgroundScope)

        repository.start()
        advanceUntilIdle()

        assertEquals(2, gateway.acknowledgedTokens.size)
        assertTrue(repository.purchases.value.single().isAcknowledged)
    }

    @Test
    fun `acknowledgement is not retried after a permanent failure`() = runTest {
        gateway.acknowledgeResults.add(
            BillingCall.Failure(BillingFailure(BillingErrorCode.DeveloperError)),
        )
        gateway.purchasesResult = BillingCall.Success(listOf(purchase(acknowledged = false)))
        val repository = BillingRepositoryImpl(gateway, backgroundScope)

        repository.start()
        advanceUntilIdle()

        assertEquals(1, gateway.acknowledgedTokens.size)
        assertFalse(repository.purchases.value.single().isAcknowledged)
    }

    @Test
    fun `a failed acknowledgement is tried again on the next restore`() = runTest {
        gateway.acknowledgeResults.addAll(
            List(BillingRepositoryImpl.MAX_ACK_ATTEMPTS) {
                BillingCall.Failure(BillingFailure(BillingErrorCode.Network))
            },
        )
        gateway.purchasesResult = BillingCall.Success(listOf(purchase(acknowledged = false)))
        val repository = BillingRepositoryImpl(gateway, backgroundScope)

        repository.start()
        advanceUntilIdle()
        val attemptsAfterStart = gateway.acknowledgedTokens.size

        // Simulates the next app start: the purchase is still unacknowledged and
        // Play's three-day window has not closed.
        repository.refreshPurchases()
        advanceUntilIdle()

        assertEquals(BillingRepositoryImpl.MAX_ACK_ATTEMPTS, attemptsAfterStart)
        assertTrue(gateway.acknowledgedTokens.size > attemptsAfterStart)
    }

    @Test
    fun `an already acknowledged purchase is not acknowledged again`() = runTest {
        gateway.purchasesResult = BillingCall.Success(listOf(purchase(acknowledged = true)))
        val repository = BillingRepositoryImpl(gateway, backgroundScope)

        repository.start()
        advanceUntilIdle()
        repository.refreshPurchases()
        advanceUntilIdle()

        assertTrue(gateway.acknowledgedTokens.isEmpty())
    }

    @Test
    fun `refresh reports failure when play cannot be reached`() = runTest {
        gateway.purchasesResult =
            BillingCall.Failure(BillingFailure(BillingErrorCode.ServiceUnavailable))
        val repository = BillingRepositoryImpl(gateway, backgroundScope)
        repository.start()
        advanceUntilIdle()

        assertFalse(repository.refreshPurchases())
    }

    @Test
    fun `a disconnect reconnects and re-syncs`() = runTest {
        val repository = BillingRepositoryImpl(gateway, backgroundScope)
        repository.start()
        advanceUntilIdle()
        val connectsAfterStart = gateway.connectAttempts

        gateway.forceDisconnected()
        gateway.emit(BillingGatewayEvent.Disconnected)
        advanceUntilIdle()

        assertEquals(connectsAfterStart + 1, gateway.connectAttempts)
        assertEquals(BillingConnectionState.Connected, repository.connectionState.value)
    }
}
