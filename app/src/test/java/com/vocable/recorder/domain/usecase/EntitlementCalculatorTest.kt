package com.vocable.recorder.domain.usecase

import com.vocable.recorder.domain.model.EntitlementSource
import com.vocable.recorder.domain.model.PurchaseRecord
import com.vocable.recorder.domain.model.PurchaseStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EntitlementCalculatorTest {

    private val proIds = setOf("vocable_pro")

    private fun purchase(
        status: PurchaseStatus = PurchaseStatus.Purchased,
        acknowledged: Boolean = true,
        autoRenewing: Boolean = true,
        productIds: List<String> = listOf("vocable_pro"),
        token: String = "token",
    ) = PurchaseRecord(
        purchaseToken = token,
        productIds = productIds,
        status = status,
        isAcknowledged = acknowledged,
        isAutoRenewing = autoRenewing,
        purchaseTimeMs = 0L,
    )

    @Test
    fun `no purchases means free`() {
        val entitlement = EntitlementCalculator.calculate(emptyList(), proIds)

        assertFalse(entitlement.isPro)
        assertEquals(EntitlementSource.None, entitlement.source)
    }

    @Test
    fun `acknowledged purchase grants pro`() {
        val entitlement = EntitlementCalculator.calculate(listOf(purchase()), proIds)

        assertTrue(entitlement.isPro)
        assertEquals(EntitlementSource.PlaySubscription, entitlement.source)
    }

    @Test
    fun `unacknowledged purchase still grants pro but is reported separately`() {
        val entitlement = EntitlementCalculator.calculate(
            listOf(purchase(acknowledged = false)),
            proIds,
        )

        assertTrue(entitlement.isPro)
        assertEquals(EntitlementSource.PlaySubscriptionUnacknowledged, entitlement.source)
    }

    @Test
    fun `pending purchase does not grant pro`() {
        val entitlement = EntitlementCalculator.calculate(
            listOf(purchase(status = PurchaseStatus.Pending, acknowledged = false)),
            proIds,
        )

        assertFalse(entitlement.isPro)
        assertEquals(EntitlementSource.None, entitlement.source)
    }

    @Test
    fun `unspecified state does not grant pro`() {
        val entitlement = EntitlementCalculator.calculate(
            listOf(purchase(status = PurchaseStatus.Unspecified)),
            proIds,
        )

        assertFalse(entitlement.isPro)
    }

    @Test
    fun `cancelled but still active subscription keeps pro`() {
        // Play only returns subscriptions that have not expired, so
        // auto-renew off is "paid through the end of the period", not "gone".
        val entitlement = EntitlementCalculator.calculate(
            listOf(purchase(autoRenewing = false)),
            proIds,
        )

        assertTrue(entitlement.isPro)
    }

    @Test
    fun `purchase of an unknown product is ignored`() {
        val entitlement = EntitlementCalculator.calculate(
            listOf(purchase(productIds = listOf("some_other_app_product"))),
            proIds,
        )

        assertFalse(entitlement.isPro)
    }

    @Test
    fun `an acknowledged purchase wins over an unacknowledged one`() {
        val entitlement = EntitlementCalculator.calculate(
            listOf(
                purchase(acknowledged = false, token = "pending-ack"),
                purchase(acknowledged = true, token = "done"),
            ),
            proIds,
        )

        assertTrue(entitlement.isPro)
        assertEquals(EntitlementSource.PlaySubscription, entitlement.source)
    }

    @Test
    fun `a pending purchase alongside an active one still grants pro`() {
        val entitlement = EntitlementCalculator.calculate(
            listOf(
                purchase(status = PurchaseStatus.Pending, token = "pending"),
                purchase(token = "active"),
            ),
            proIds,
        )

        assertTrue(entitlement.isPro)
    }
}
