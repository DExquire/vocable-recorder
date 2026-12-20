package com.vocable.recorder.domain.usecase

import com.vocable.recorder.data.experiment.DeterministicExperimentAssigner
import com.vocable.recorder.domain.config.Flags
import com.vocable.recorder.domain.experiment.PaywallExperiment
import com.vocable.recorder.domain.experiment.PaywallVariant
import com.vocable.recorder.fakes.FakeFeatureFlagProvider
import org.junit.Assert.assertEquals
import org.junit.Test

class PaywallVariantResolverTest {

    private val assigner = DeterministicExperimentAssigner()

    @Test
    fun `assigns by hash when the experiment is enabled`() {
        val flags = FakeFeatureFlagProvider()
        val resolver = PaywallVariantResolver(assigner, flags)

        val expected = assigner.assign(PaywallExperiment.definition, INSTALL_ID)
        assertEquals(expected, resolver.resolve(INSTALL_ID))
    }

    @Test
    fun `returns the control arm when the experiment is disabled`() {
        val flags = FakeFeatureFlagProvider(
            mapOf(Flags.PaywallExperimentEnabled.key to false),
        )
        val resolver = PaywallVariantResolver(assigner, flags)

        assertEquals(PaywallExperiment.control, resolver.resolve(INSTALL_ID))
        assertEquals(PaywallExperiment.control, resolver.resolve("another-install"))
    }

    @Test
    fun `forced variant overrides assignment`() {
        val flags = FakeFeatureFlagProvider(
            mapOf(Flags.PaywallForcedVariant.key to PaywallVariant.MonthlyTrial.id),
        )
        val resolver = PaywallVariantResolver(assigner, flags)

        repeat(50) { index ->
            assertEquals(PaywallVariant.MonthlyTrial, resolver.resolve("install-$index"))
        }
    }

    @Test
    fun `unknown forced variant falls back to normal assignment`() {
        val flags = FakeFeatureFlagProvider(
            mapOf(Flags.PaywallForcedVariant.key to "not_a_variant"),
        )
        val resolver = PaywallVariantResolver(assigner, flags)

        val expected = assigner.assign(PaywallExperiment.definition, INSTALL_ID)
        assertEquals(expected, resolver.resolve(INSTALL_ID))
    }

    private companion object {
        const val INSTALL_ID = "resolver-install-id"
    }
}
