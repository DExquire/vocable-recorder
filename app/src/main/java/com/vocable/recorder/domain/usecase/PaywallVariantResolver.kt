package com.vocable.recorder.domain.usecase

import com.vocable.recorder.domain.config.FeatureFlagProvider
import com.vocable.recorder.domain.config.Flags
import com.vocable.recorder.domain.experiment.ExperimentAssigner
import com.vocable.recorder.domain.experiment.PaywallExperiment
import com.vocable.recorder.domain.experiment.PaywallVariant
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Decides which paywall a given install sees.
 *
 * Precedence, highest first:
 *  1. `paywall_forced_variant` - QA and support can pin a variant without a build.
 *  2. `paywall_experiment_enabled` off - everyone sees the control arm.
 *  3. Deterministic hash assignment.
 */
@Singleton
class PaywallVariantResolver @Inject constructor(
    private val assigner: ExperimentAssigner,
    private val flags: FeatureFlagProvider,
) {

    fun resolve(installId: String): PaywallVariant {
        val forced = flags.get(Flags.PaywallForcedVariant)
        if (forced.isNotBlank()) {
            PaywallVariant.fromId(forced)?.let { return it }
        }
        if (!flags.get(Flags.PaywallExperimentEnabled)) {
            return PaywallExperiment.control
        }
        return assigner.assign(PaywallExperiment.definition, installId)
    }
}
