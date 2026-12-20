package com.vocable.recorder.domain.repository

import com.vocable.recorder.domain.model.Entitlement
import kotlinx.coroutines.flow.StateFlow

/**
 * The single place the app asks "may this user do Pro things?".
 *
 * [isPro] is derived from live purchase state, never from a persisted boolean.
 * If Play says the subscription is gone, the next emission is `false` - there
 * is no flag to go stale, and no code path that can set entitlement directly.
 */
interface EntitlementRepository {
    val entitlement: StateFlow<Entitlement>
    val isPro: StateFlow<Boolean>

    /** Forces a purchase re-query; use after returning from the purchase flow. */
    suspend fun refresh()
}
