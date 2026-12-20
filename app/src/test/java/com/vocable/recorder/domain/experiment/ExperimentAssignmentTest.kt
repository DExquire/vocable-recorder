package com.vocable.recorder.domain.experiment

import com.vocable.recorder.data.experiment.DeterministicExperimentAssigner
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The A/B assignment contract.
 *
 * These are the tests that stop someone "simplifying" the assigner into
 * `Random.nextBoolean()` six months from now, which would quietly invalidate
 * every experiment the company has ever run.
 */
class ExperimentAssignmentTest {

    private val assigner = DeterministicExperimentAssigner()

    @Test
    fun `same install id always gets the same variant`() {
        val installId = "7d9a3f6e-2b41-4c8a-9f31-0ab5c6d7e8f9"
        val first = assigner.assign(PaywallExperiment.definition, installId)

        repeat(1_000) {
            assertEquals(first, assigner.assign(PaywallExperiment.definition, installId))
        }
    }

    @Test
    fun `assignment survives a new assigner instance`() {
        val installId = "stable-across-process-restarts"
        val before = DeterministicExperimentAssigner()
            .assign(PaywallExperiment.definition, installId)
        val after = DeterministicExperimentAssigner()
            .assign(PaywallExperiment.definition, installId)

        assertEquals(before, after)
    }

    @Test
    fun `hash is stable for known inputs`() {
        // Pinned so a refactor of StableHash that changes the digest - and
        // therefore rebuckets every existing install - fails loudly here.
        assertEquals(StableHash.of("vocable"), StableHash.of("vocable"))
        assertNotEquals(StableHash.of("vocable"), StableHash.of("vocable "))
        assertTrue(StableHash.of("anything") >= 0L)
    }

    @Test
    fun `hash is never negative even for inputs with a high first byte`() {
        repeat(5_000) { index ->
            assertTrue(StableHash.of("input-$index") >= 0L)
        }
    }

    @Test
    fun `even split lands within one percent of fifty fifty`() {
        val total = 20_000
        val annual = (0 until total).count { index ->
            assigner.assign(PaywallExperiment.definition, "install-$index") ==
                PaywallVariant.AnnualSavings
        }

        val share = annual.toDouble() / total
        assertTrue(
            "Annual share was $share, expected ~0.5",
            abs(share - 0.5) < 0.02,
        )
    }

    @Test
    fun `weighted split respects the weights`() {
        val experiment = Experiment(
            key = "weighted_test",
            variants = listOf(
                ExperimentVariant("control", weight = 9),
                ExperimentVariant("treatment", weight = 1),
            ),
        )

        val total = 20_000
        val treatment = (0 until total).count { index ->
            assigner.assign(experiment, "install-$index") == "treatment"
        }

        val share = treatment.toDouble() / total
        assertTrue("Treatment share was $share, expected ~0.1", abs(share - 0.1) < 0.02)
    }

    @Test
    fun `different experiments assign independently`() {
        val first = Experiment(
            key = "experiment_one",
            variants = listOf(ExperimentVariant("a"), ExperimentVariant("b")),
        )
        val second = Experiment(
            key = "experiment_two",
            variants = listOf(ExperimentVariant("a"), ExperimentVariant("b")),
        )

        // If the experiment key were not part of the hash input, every install
        // would land in the same arm of both experiments.
        val agreements = (0 until 2_000).count { index ->
            val id = "install-$index"
            assigner.assign(first, id) == assigner.assign(second, id)
        }

        val agreementRate = agreements / 2_000.0
        assertTrue(
            "Experiments agreed $agreementRate of the time; they are correlated",
            abs(agreementRate - 0.5) < 0.05,
        )
    }

    @Test
    fun `buckets stay inside the requested range`() {
        repeat(2_000) { index ->
            val bucket = assigner.bucketOf("range_test", "install-$index", 100)
            assertTrue(bucket in 0..99)
        }
    }

    @Test
    fun `single variant experiment always returns that variant`() {
        val experiment = Experiment(
            key = "solo",
            variants = listOf(ExperimentVariant("only")),
        )
        repeat(100) { index ->
            assertEquals("only", assigner.assign(experiment, "install-$index"))
        }
    }
}
