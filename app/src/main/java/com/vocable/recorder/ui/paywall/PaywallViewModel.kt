package com.vocable.recorder.ui.paywall

import android.app.Activity
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vocable.recorder.core.MicrosFormat
import com.vocable.recorder.core.PriceMath
import com.vocable.recorder.domain.analytics.Analytics
import com.vocable.recorder.domain.analytics.AnalyticsEvent
import com.vocable.recorder.domain.experiment.PaywallVariant
import com.vocable.recorder.domain.model.BillingConnectionState
import com.vocable.recorder.domain.model.SubscriptionPlan
import com.vocable.recorder.domain.model.SubscriptionProduct
import com.vocable.recorder.domain.repository.BillingPurchaseEvent
import com.vocable.recorder.domain.repository.BillingRepository
import com.vocable.recorder.domain.repository.EntitlementRepository
import com.vocable.recorder.domain.repository.InstallIdProvider
import com.vocable.recorder.domain.usecase.PaywallVariantResolver
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Paywall logic, including the A/B assignment and the conversion funnel.
 *
 * Assignment is read, not rolled: [PaywallVariantResolver] hashes the install id,
 * so this screen cannot accidentally reassign a user by being recreated. The
 * `paywall_shown` event is guarded by [shownTracked] for the same reason - a
 * configuration change is not a second impression.
 *
 * The funnel is emitted from here rather than from the billing layer because
 * only this screen knows the variant and the entry point, and a funnel without
 * the variant attached cannot answer the question the experiment was run to
 * answer.
 */
@HiltViewModel
class PaywallViewModel @Inject constructor(
    private val billingRepository: BillingRepository,
    private val entitlementRepository: EntitlementRepository,
    private val installIdProvider: InstallIdProvider,
    private val variantResolver: PaywallVariantResolver,
    private val analytics: Analytics,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        PaywallUiState(source = savedStateHandle.get<String>(ARG_SOURCE).orEmpty()),
    )
    val uiState: StateFlow<PaywallUiState> = _uiState.asStateFlow()

    private val _effects = Channel<PaywallEffect>(Channel.BUFFERED)
    val effects: Flow<PaywallEffect> = _effects.receiveAsFlow()

    private val shownTracked = AtomicBoolean(false)

    init {
        resolveVariant()
        observeProducts()
        observeConnection()
        observeEntitlement()
        observePurchaseEvents()
        // Entering the paywall is a good moment to reconcile with Play: the user
        // may have subscribed elsewhere since the app started.
        viewModelScope.launch { entitlementRepository.refresh() }
    }

    private fun resolveVariant() {
        // peek() avoids a frame of "no variant" on every launch after the first.
        installIdProvider.peek()?.let { cached ->
            applyVariant(variantResolver.resolve(cached))
            return
        }
        viewModelScope.launch {
            applyVariant(variantResolver.resolve(installIdProvider.get()))
        }
    }

    private fun applyVariant(variant: PaywallVariant) {
        _uiState.update { state ->
            state.copy(
                variant = variant,
                selectedPlan = variant.defaultPlan(),
            )
        }
        if (shownTracked.compareAndSet(false, true)) {
            analytics.track(
                AnalyticsEvent.PaywallShown(
                    variant = variant.id,
                    source = _uiState.value.source,
                ),
            )
        }
    }

    private fun observeProducts() {
        viewModelScope.launch {
            billingRepository.products.collect { products ->
                val monthly = products.firstOrNull { it.plan == SubscriptionPlan.Monthly }
                val annual = products.firstOrNull { it.plan == SubscriptionPlan.Annual }
                _uiState.update { state ->
                    state.copy(
                        monthly = monthly,
                        annual = annual,
                        isLoadingProducts = products.isEmpty(),
                        annualSavingsPercent = savingsPercent(monthly, annual),
                        annualPerMonthLabel = perMonthLabel(annual),
                    )
                }
            }
        }
    }

    private fun observeConnection() {
        viewModelScope.launch {
            billingRepository.connectionState.collect { connection ->
                _uiState.update { state ->
                    state.copy(
                        billingUnavailableReason = when (connection) {
                            is BillingConnectionState.Unavailable ->
                                "In-app purchases are not available on this device."
                            else -> null
                        },
                    )
                }
            }
        }
    }

    private fun observeEntitlement() {
        viewModelScope.launch {
            entitlementRepository.isPro.collect { isPro ->
                _uiState.update { it.copy(isPro = isPro) }
            }
        }
    }

    private fun observePurchaseEvents() {
        viewModelScope.launch {
            billingRepository.purchaseEvents.collect { event ->
                val state = _uiState.value
                val variantId = state.variant?.id.orEmpty()
                val planId = state.selectedPlan.analyticsId

                when (event) {
                    is BillingPurchaseEvent.Completed -> {
                        _uiState.update { it.copy(purchaseInFlight = false) }
                        analytics.track(
                            AnalyticsEvent.PurchaseCompleted(
                                variant = variantId,
                                plan = planId,
                                productId = event.purchase.productIds.firstOrNull().orEmpty(),
                                orderId = event.purchase.orderId,
                            ),
                        )
                        _effects.send(PaywallEffect.Message("You're on Pro. Thanks."))
                        _effects.send(PaywallEffect.Dismiss)
                    }

                    is BillingPurchaseEvent.Pending -> {
                        _uiState.update {
                            it.copy(purchaseInFlight = false, hasPendingPurchase = true)
                        }
                        analytics.track(
                            AnalyticsEvent.PurchasePending(variant = variantId, plan = planId),
                        )
                        _effects.send(
                            PaywallEffect.Message(
                                "Payment is pending. Pro unlocks once it clears.",
                            ),
                        )
                    }

                    BillingPurchaseEvent.Cancelled -> {
                        _uiState.update { it.copy(purchaseInFlight = false) }
                        analytics.track(
                            AnalyticsEvent.PurchaseCancelled(variant = variantId, plan = planId),
                        )
                    }

                    is BillingPurchaseEvent.Failed -> {
                        _uiState.update { it.copy(purchaseInFlight = false) }
                        analytics.track(
                            AnalyticsEvent.PurchaseFailed(
                                variant = variantId,
                                plan = planId,
                                reason = event.failure.code.name,
                            ),
                        )
                        _effects.send(
                            PaywallEffect.Message("Purchase failed. Nothing was charged."),
                        )
                    }
                }
            }
        }
    }

    // ---- actions --------------------------------------------------------

    fun onPlanSelected(plan: SubscriptionPlan) {
        if (_uiState.value.selectedPlan == plan) return
        _uiState.update { it.copy(selectedPlan = plan) }
        analytics.track(
            AnalyticsEvent.PlanSelected(
                variant = _uiState.value.variant?.id.orEmpty(),
                plan = plan.analyticsId,
            ),
        )
    }

    /**
     * [host] is nullable because `Context.findActivity()` is: a composable can be
     * hosted outside an activity. A missing host is reported as a purchase
     * failure rather than swallowed, which keeps the funnel honest.
     */
    fun onPurchaseClick(host: Activity?) {
        val state = _uiState.value
        val product = state.selectedProduct ?: return
        if (state.purchaseInFlight || state.isPro) return

        val variantId = state.variant?.id.orEmpty()
        analytics.track(
            AnalyticsEvent.PurchaseStarted(
                variant = variantId,
                plan = state.selectedPlan.analyticsId,
                productId = product.productId,
            ),
        )

        if (host == null) {
            analytics.track(
                AnalyticsEvent.PurchaseFailed(
                    variant = variantId,
                    plan = state.selectedPlan.analyticsId,
                    reason = "no_activity_host",
                ),
            )
            viewModelScope.launch {
                _effects.send(PaywallEffect.Message("Could not open the purchase sheet."))
            }
            return
        }

        _uiState.update { it.copy(purchaseInFlight = true) }
        billingRepository.launchPurchaseFlow(host, product)
    }

    fun onRestoreClick() {
        viewModelScope.launch {
            val refreshed = billingRepository.refreshPurchases()
            val message = when {
                !refreshed -> "Could not reach Google Play."
                _uiState.value.isPro -> "Pro restored."
                else -> "No active subscription found for this account."
            }
            _effects.send(PaywallEffect.Message(message))
        }
    }

    fun onDismiss() {
        viewModelScope.launch { _effects.send(PaywallEffect.Dismiss) }
    }

    private fun savingsPercent(
        monthly: SubscriptionProduct?,
        annual: SubscriptionProduct?,
    ): Int? {
        if (monthly == null || annual == null) return null
        if (monthly.priceCurrencyCode != annual.priceCurrencyCode) return null
        return PriceMath.annualSavingsPercent(
            monthlyMicros = monthly.priceAmountMicros,
            annualMicros = annual.priceAmountMicros,
        )
    }

    private fun perMonthLabel(annual: SubscriptionProduct?): String? {
        if (annual == null) return null
        return MicrosFormat.format(
            micros = PriceMath.annualAsMonthlyMicros(annual.priceAmountMicros),
            currencyCode = annual.priceCurrencyCode,
        )
    }

    companion object {
        const val ARG_SOURCE = "source"
    }
}

/**
 * Which plan each variant preselects. This is the whole experiment: identical
 * products and prices, different default and different emphasis.
 */
fun PaywallVariant.defaultPlan(): SubscriptionPlan = when (this) {
    PaywallVariant.AnnualSavings -> SubscriptionPlan.Annual
    PaywallVariant.MonthlyTrial -> SubscriptionPlan.Monthly
}
