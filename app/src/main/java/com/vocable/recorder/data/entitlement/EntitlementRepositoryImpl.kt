package com.vocable.recorder.data.entitlement

import com.vocable.recorder.data.billing.BillingProducts
import com.vocable.recorder.di.ApplicationScope
import com.vocable.recorder.domain.analytics.Analytics
import com.vocable.recorder.domain.analytics.AnalyticsEvent
import com.vocable.recorder.domain.model.Entitlement
import com.vocable.recorder.domain.repository.BillingRepository
import com.vocable.recorder.domain.repository.EntitlementRepository
import com.vocable.recorder.domain.usecase.EntitlementCalculator
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn

/**
 * Derives entitlement from live purchase state.
 *
 * There is no setter, no cache and nothing persisted. The flow is
 * `purchases -> EntitlementCalculator -> isPro`, recomputed on every change, so
 * a refund, a cancellation that has run out, or a purchase made on another
 * device all take effect on the next `queryPurchasesAsync` with no extra code.
 *
 * `SharingStarted.Eagerly`: entitlement must be correct before any screen asks,
 * and the upstream is a cheap in-memory [StateFlow], so there is nothing to gain
 * from lazily subscribing and a real risk in reading a default `false`.
 */
@Singleton
class EntitlementRepositoryImpl @Inject constructor(
    private val billingRepository: BillingRepository,
    private val analytics: Analytics,
    @ApplicationScope private val scope: CoroutineScope,
) : EntitlementRepository {

    override val entitlement: StateFlow<Entitlement> = billingRepository.purchases
        .map { purchases ->
            EntitlementCalculator.calculate(purchases, BillingProducts.proProductIds)
        }
        .distinctUntilChanged()
        .onEach { current ->
            analytics.track(
                AnalyticsEvent.EntitlementChanged(
                    isPro = current.isPro,
                    source = current.source.name,
                ),
            )
        }
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = Entitlement.Free,
        )

    override val isPro: StateFlow<Boolean> = entitlement
        .map { it.isPro }
        .distinctUntilChanged()
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = false,
        )

    override suspend fun refresh() {
        billingRepository.refreshPurchases()
    }
}
