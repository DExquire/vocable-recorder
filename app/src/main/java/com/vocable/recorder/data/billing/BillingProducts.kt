package com.vocable.recorder.data.billing

import com.vocable.recorder.BuildConfig
import com.vocable.recorder.domain.model.SubscriptionPlan

/**
 * The Play Console identifiers, in one place.
 *
 * Values come from `buildConfigField` entries in `app/build.gradle.kts` so that
 * a flavour or a staging build can point at different products without a code
 * change, and so there is exactly one list to check against the Console.
 */
object BillingProducts {

    /** The single subscription product; the plans below are its base plans. */
    val proProductId: String = BuildConfig.SUBSCRIPTION_PRODUCT_ID

    /** Product ids that grant Pro. A set so adding a legacy product is trivial. */
    val proProductIds: Set<String> = setOf(proProductId)

    private val basePlanToPlan: Map<String, SubscriptionPlan> = mapOf(
        BuildConfig.BASE_PLAN_MONTHLY to SubscriptionPlan.Monthly,
        BuildConfig.BASE_PLAN_ANNUAL to SubscriptionPlan.Annual,
    )

    /** Null for any base plan the app does not know about - ignore, don't crash. */
    fun planForBasePlan(basePlanId: String?): SubscriptionPlan? =
        basePlanId?.let { basePlanToPlan[it] }
}
