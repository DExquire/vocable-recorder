package com.vocable.recorder.domain.usecase

import com.vocable.recorder.domain.model.Entitlement
import com.vocable.recorder.domain.model.EntitlementSource
import com.vocable.recorder.domain.model.PurchaseRecord
import com.vocable.recorder.domain.model.PurchaseStatus

/**
 * Turns a list of Play purchases into an entitlement. Pure, so the rules can be
 * read and tested without a Play account.
 *
 * The rules:
 *  - Only `PURCHASED` grants Pro. `PENDING` does not: the payment has not
 *    cleared, and treating it as paid is how apps end up giving away the product
 *    to anyone who starts a cash transaction and abandons it.
 *  - An unacknowledged purchase still grants Pro, and is reported with its own
 *    source. Acknowledgement is *our* obligation to Play, not a condition the
 *    user has to satisfy; locking the feature until it completes would punish
 *    the user for our network error.
 *  - `isAutoRenewing == false` still grants Pro. Play only returns
 *    subscriptions that are currently active, so a cancelled-but-unexpired
 *    subscription is paid for and should keep working until it stops appearing.
 *  - Purchases for unknown product ids are ignored rather than trusted.
 */
object EntitlementCalculator {

    fun calculate(purchases: List<PurchaseRecord>, proProductIds: Set<String>): Entitlement {
        val granting = purchases.filter { purchase ->
            purchase.status == PurchaseStatus.Purchased &&
                purchase.productIds.any { it in proProductIds }
        }

        if (granting.isEmpty()) return Entitlement.Free

        // Prefer an acknowledged purchase when the user has several (an upgrade
        // in flight produces two rows for a moment).
        val source = if (granting.any { it.isAcknowledged }) {
            EntitlementSource.PlaySubscription
        } else {
            EntitlementSource.PlaySubscriptionUnacknowledged
        }

        return Entitlement(isPro = true, source = source)
    }
}
