package com.vocable.recorder.data.experiment

import com.vocable.recorder.domain.experiment.Experiment
import com.vocable.recorder.domain.experiment.ExperimentAssigner
import com.vocable.recorder.domain.experiment.StableHash
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Hash-bucket assignment.
 *
 * `bucket = SHA256("<experimentKey>:<unitId>") mod 10000`, then the bucket is
 * mapped onto the variants by cumulative weight. Properties this buys:
 *
 *  - **Deterministic.** Same install, same variant, forever, across process
 *    deaths, app updates and offline launches. No `Random`, no stored choice
 *    that could be lost, no server call on the critical path.
 *  - **Independent.** The experiment key is part of the hash input, so two
 *    experiments do not accidentally assign the same users to the same arms.
 *  - **Uniform.** 10000 buckets keeps the rounding error of an uneven split
 *    below 0.01% of traffic.
 */
@Singleton
class DeterministicExperimentAssigner @Inject constructor() : ExperimentAssigner {

    override fun <V : Any> assign(experiment: Experiment<V>, unitId: String): V {
        val bucket = bucketOf(experiment.key, unitId, TOTAL_BUCKETS)
        val total = experiment.totalWeight
        var cumulativeWeight = 0
        for (variant in experiment.variants) {
            cumulativeWeight += variant.weight
            // Upper bucket bound for this variant, scaled to TOTAL_BUCKETS.
            val upperBound = cumulativeWeight.toLong() * TOTAL_BUCKETS / total
            if (bucket < upperBound) return variant.value
        }
        // Only reachable through integer rounding on the final variant.
        return experiment.variants.last().value
    }

    override fun bucketOf(experimentKey: String, unitId: String, bucketCount: Int): Int {
        require(bucketCount > 0) { "bucketCount must be positive" }
        return (StableHash.of("$experimentKey:$unitId") % bucketCount).toInt()
    }

    companion object {
        const val TOTAL_BUCKETS: Int = 10_000
    }
}
