package com.vocable.recorder.ui.paywall

import com.vocable.recorder.domain.experiment.PaywallVariant
import com.vocable.recorder.domain.model.SubscriptionPlan
import com.vocable.recorder.domain.model.SubscriptionProduct

data class PaywallUiState(
    /** Null only for the first frame, before the install id has been read. */
    val variant: PaywallVariant? = null,
    val selectedPlan: SubscriptionPlan = SubscriptionPlan.Annual,
    val monthly: SubscriptionProduct? = null,
    val annual: SubscriptionProduct? = null,
    val isLoadingProducts: Boolean = true,
    val purchaseInFlight: Boolean = false,
    val isPro: Boolean = false,
    val annualSavingsPercent: Int? = null,
    /** Annual price expressed per month, e.g. "$2.49". */
    val annualPerMonthLabel: String? = null,
    val billingUnavailableReason: String? = null,
    val hasPendingPurchase: Boolean = false,
    val source: String = "",
) {
    val selectedProduct: SubscriptionProduct?
        get() = when (selectedPlan) {
            SubscriptionPlan.Monthly -> monthly
            SubscriptionPlan.Annual -> annual
        }

    val canPurchase: Boolean
        get() = !purchaseInFlight && !isPro && selectedProduct != null
}

sealed interface PaywallEffect {
    data object Dismiss : PaywallEffect
    data class Message(val text: String) : PaywallEffect
}
