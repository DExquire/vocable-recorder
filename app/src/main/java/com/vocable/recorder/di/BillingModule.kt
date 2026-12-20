package com.vocable.recorder.di

import com.vocable.recorder.data.billing.BillingGateway
import com.vocable.recorder.data.billing.BillingRepositoryImpl
import com.vocable.recorder.data.billing.PlayBillingGateway
import com.vocable.recorder.data.entitlement.EntitlementRepositoryImpl
import com.vocable.recorder.domain.repository.BillingRepository
import com.vocable.recorder.domain.repository.EntitlementRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * Billing wiring, kept separate so the SDK boundary is visible in the module
 * graph: [PlayBillingGateway] is the only binding that knows Play exists.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class BillingModule {

    @Binds
    abstract fun bindBillingGateway(impl: PlayBillingGateway): BillingGateway

    @Binds
    abstract fun bindBillingRepository(impl: BillingRepositoryImpl): BillingRepository

    @Binds
    abstract fun bindEntitlementRepository(impl: EntitlementRepositoryImpl): EntitlementRepository
}
