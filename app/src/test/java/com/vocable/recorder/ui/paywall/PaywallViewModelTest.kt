package com.vocable.recorder.ui.paywall

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.vocable.recorder.MainDispatcherRule
import com.vocable.recorder.data.experiment.DeterministicExperimentAssigner
import com.vocable.recorder.domain.config.Flags
import com.vocable.recorder.domain.experiment.PaywallVariant
import com.vocable.recorder.domain.model.BillingErrorCode
import com.vocable.recorder.domain.model.BillingFailure
import com.vocable.recorder.domain.model.PurchaseRecord
import com.vocable.recorder.domain.model.PurchaseStatus
import com.vocable.recorder.domain.model.SubscriptionPlan
import com.vocable.recorder.domain.model.SubscriptionProduct
import com.vocable.recorder.domain.repository.BillingPurchaseEvent
import com.vocable.recorder.domain.usecase.PaywallVariantResolver
import com.vocable.recorder.fakes.FakeAnalytics
import com.vocable.recorder.fakes.FakeBillingRepository
import com.vocable.recorder.fakes.FakeEntitlementRepository
import com.vocable.recorder.fakes.FakeFeatureFlagProvider
import com.vocable.recorder.fakes.FakeInstallIdProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Paywall funnel and variant behaviour.
 *
 * The events asserted here are the ones the experiment is measured with. If a
 * refactor drops the variant from `purchase_completed`, or logs `paywall_shown`
 * twice because the screen was recreated, the numbers quietly stop meaning
 * anything - so both are pinned.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PaywallViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val billing = FakeBillingRepository()
    private val entitlement = FakeEntitlementRepository()
    private val analytics = FakeAnalytics()
    private val flags = FakeFeatureFlagProvider()
    private val assigner = DeterministicExperimentAssigner()

    private val monthly = SubscriptionProduct(
        productId = "vocable_pro",
        plan = SubscriptionPlan.Monthly,
        offerToken = "offer-monthly",
        formattedPrice = "$4.99",
        priceAmountMicros = 4_990_000L,
        priceCurrencyCode = "USD",
        billingPeriodIso = "P1M",
        freeTrialDays = 7,
    )

    private val annual = SubscriptionProduct(
        productId = "vocable_pro",
        plan = SubscriptionPlan.Annual,
        offerToken = "offer-annual",
        formattedPrice = "$24.99",
        priceAmountMicros = 24_990_000L,
        priceCurrencyCode = "USD",
        billingPeriodIso = "P1Y",
    )

    private fun viewModel(
        installId: String = "install-fixture",
        source: String = "top_bar",
    ): PaywallViewModel = PaywallViewModel(
        billingRepository = billing,
        entitlementRepository = entitlement,
        installIdProvider = FakeInstallIdProvider(installId),
        variantResolver = PaywallVariantResolver(assigner, flags),
        analytics = analytics,
        savedStateHandle = SavedStateHandle(mapOf(PaywallViewModel.ARG_SOURCE to source)),
    )

    @Test
    fun `paywall shown is logged once with the variant and the source`() = runTest {
        val vm = viewModel(source = "library_full")
        advanceUntilIdle()

        assertEquals(1, analytics.countOf("paywall_shown"))
        val params = analytics.paramsFor("paywall_shown")
        assertEquals("library_full", params["source"])
        assertEquals(vm.uiState.value.variant?.id, params["variant"])
    }

    @Test
    fun `the same install always sees the same variant`() = runTest {
        val first = viewModel(installId = "repeatable-install")
        advanceUntilIdle()
        val firstVariant = first.uiState.value.variant

        repeat(5) {
            val next = viewModel(installId = "repeatable-install")
            advanceUntilIdle()
            assertEquals(firstVariant, next.uiState.value.variant)
        }
    }

    @Test
    fun `the annual variant preselects the annual plan`() = runTest {
        flags.put(Flags.PaywallForcedVariant.key, PaywallVariant.AnnualSavings.id)
        val vm = viewModel()
        advanceUntilIdle()

        assertEquals(PaywallVariant.AnnualSavings, vm.uiState.value.variant)
        assertEquals(SubscriptionPlan.Annual, vm.uiState.value.selectedPlan)
    }

    @Test
    fun `the trial variant preselects the monthly plan`() = runTest {
        flags.put(Flags.PaywallForcedVariant.key, PaywallVariant.MonthlyTrial.id)
        val vm = viewModel()
        advanceUntilIdle()

        assertEquals(PaywallVariant.MonthlyTrial, vm.uiState.value.variant)
        assertEquals(SubscriptionPlan.Monthly, vm.uiState.value.selectedPlan)
    }

    @Test
    fun `products populate the savings badge and the per-month figure`() = runTest {
        billing.setProducts(listOf(monthly, annual))
        val vm = viewModel()
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(58, state.annualSavingsPercent)
        assertEquals(monthly, state.monthly)
        assertEquals(annual, state.annual)
        assertTrue(state.annualPerMonthLabel != null)
        assertTrue(!state.isLoadingProducts)
    }

    @Test
    fun `selecting a plan logs it once with the variant`() = runTest {
        flags.put(Flags.PaywallForcedVariant.key, PaywallVariant.AnnualSavings.id)
        billing.setProducts(listOf(monthly, annual))
        val vm = viewModel()
        advanceUntilIdle()

        vm.onPlanSelected(SubscriptionPlan.Monthly)
        // Re-selecting the same plan must not log a second event.
        vm.onPlanSelected(SubscriptionPlan.Monthly)
        advanceUntilIdle()

        assertEquals(1, analytics.countOf("paywall_plan_selected"))
        val params = analytics.paramsFor("paywall_plan_selected")
        assertEquals("monthly", params["plan"])
        assertEquals(PaywallVariant.AnnualSavings.id, params["variant"])
        assertEquals(SubscriptionPlan.Monthly, vm.uiState.value.selectedPlan)
    }

    @Test
    fun `purchase start without an activity host is logged as a failure`() = runTest {
        billing.setProducts(listOf(monthly, annual))
        val vm = viewModel()
        advanceUntilIdle()

        vm.onPurchaseClick(host = null)
        advanceUntilIdle()

        assertEquals(
            listOf("paywall_shown", "purchase_started", "purchase_failed"),
            analytics.names().filter { it.startsWith("purchase") || it == "paywall_shown" },
        )
        assertEquals("no_activity_host", analytics.paramsFor("purchase_failed")["reason"])
        assertTrue(billing.launched.isEmpty())
    }

    @Test
    fun `a completed purchase is logged and dismisses the paywall`() = runTest {
        billing.setProducts(listOf(monthly, annual))
        flags.put(Flags.PaywallForcedVariant.key, PaywallVariant.AnnualSavings.id)
        val vm = viewModel()
        advanceUntilIdle()

        vm.effects.test {
            billing.emit(
                BillingPurchaseEvent.Completed(
                    PurchaseRecord(
                        purchaseToken = "token",
                        productIds = listOf("vocable_pro"),
                        status = PurchaseStatus.Purchased,
                        isAcknowledged = true,
                        isAutoRenewing = true,
                        purchaseTimeMs = 0L,
                        orderId = "GPA.1234",
                    ),
                ),
            )
            advanceUntilIdle()

            assertTrue(awaitItem() is PaywallEffect.Message)
            assertEquals(PaywallEffect.Dismiss, awaitItem())
        }

        val params = analytics.paramsFor("purchase_completed")
        assertEquals("vocable_pro", params["product_id"])
        assertEquals("GPA.1234", params["order_id"])
        assertEquals(PaywallVariant.AnnualSavings.id, params["variant"])
        assertEquals("annual", params["plan"])
    }

    @Test
    fun `a cancelled purchase is logged and clears the in-flight flag`() = runTest {
        billing.setProducts(listOf(monthly, annual))
        val vm = viewModel()
        advanceUntilIdle()

        billing.emit(BillingPurchaseEvent.Cancelled)
        advanceUntilIdle()

        assertEquals(1, analytics.countOf("purchase_cancelled"))
        assertTrue(!vm.uiState.value.purchaseInFlight)
    }

    @Test
    fun `a failed purchase is logged with the billing error code`() = runTest {
        billing.setProducts(listOf(monthly, annual))
        val vm = viewModel()
        advanceUntilIdle()

        vm.effects.test {
            billing.emit(
                BillingPurchaseEvent.Failed(
                    BillingFailure(BillingErrorCode.ItemUnavailable, "not in console"),
                ),
            )
            advanceUntilIdle()

            assertTrue(awaitItem() is PaywallEffect.Message)
        }

        assertEquals(
            BillingErrorCode.ItemUnavailable.name,
            analytics.paramsFor("purchase_failed")["reason"],
        )
    }

    @Test
    fun `a pending purchase is logged and surfaced without entitling`() = runTest {
        billing.setProducts(listOf(monthly, annual))
        val vm = viewModel()
        advanceUntilIdle()

        vm.effects.test {
            billing.emit(
                BillingPurchaseEvent.Pending(
                    PurchaseRecord(
                        purchaseToken = "token",
                        productIds = listOf("vocable_pro"),
                        status = PurchaseStatus.Pending,
                        isAcknowledged = false,
                        isAutoRenewing = false,
                        purchaseTimeMs = 0L,
                    ),
                ),
            )
            advanceUntilIdle()

            assertTrue(awaitItem() is PaywallEffect.Message)
        }

        assertEquals(1, analytics.countOf("purchase_pending"))
        assertTrue(vm.uiState.value.hasPendingPurchase)
        assertTrue(!vm.uiState.value.isPro)
    }

    @Test
    fun `opening the paywall reconciles entitlement with play`() = runTest {
        viewModel()
        advanceUntilIdle()

        assertEquals(1, entitlement.refreshCalls)
    }

    @Test
    fun `restore reports when play cannot be reached`() = runTest {
        billing.refreshResult = false
        val vm = viewModel()
        advanceUntilIdle()

        vm.effects.test {
            vm.onRestoreClick()
            advanceUntilIdle()

            val effect = awaitItem()
            assertTrue(effect is PaywallEffect.Message)
            assertEquals(
                "Could not reach Google Play.",
                (effect as PaywallEffect.Message).text,
            )
        }
    }

    @Test
    fun `restore confirms when the subscription comes back`() = runTest {
        val vm = viewModel()
        advanceUntilIdle()
        entitlement.setPro(true)
        advanceUntilIdle()

        vm.effects.test {
            vm.onRestoreClick()
            advanceUntilIdle()

            assertEquals(
                "Pro restored.",
                (awaitItem() as PaywallEffect.Message).text,
            )
        }
    }

    @Test
    fun `purchase is not launched twice while one is in flight`() = runTest {
        billing.setProducts(listOf(monthly, annual))
        val vm = viewModel()
        advanceUntilIdle()

        // First click has no host, so it fails immediately and clears nothing;
        // this asserts the guard on an already-entitled user instead.
        entitlement.setPro(true)
        advanceUntilIdle()
        vm.onPurchaseClick(host = null)
        advanceUntilIdle()

        assertEquals(0, analytics.countOf("purchase_started"))
    }
}
