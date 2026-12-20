package com.vocable.recorder.domain.experiment

/** One arm of an experiment, with an integer weight for uneven splits. */
data class ExperimentVariant<V : Any>(
    val value: V,
    val weight: Int = 1,
) {
    init {
        require(weight > 0) { "Variant weight must be positive, was $weight" }
    }
}

/**
 * An experiment definition: a stable key plus its arms.
 *
 * The key is part of the hash input, so adding a second experiment does not
 * correlate its assignment with the first one.
 */
data class Experiment<V : Any>(
    val key: String,
    val variants: List<ExperimentVariant<V>>,
) {
    init {
        require(variants.isNotEmpty()) { "Experiment $key has no variants" }
    }

    val totalWeight: Int = variants.sumOf { it.weight }
}

/**
 * Assigns a unit (an install, in this app) to a variant.
 *
 * The contract that matters: assignment is a pure function of
 * (experiment key, unit id). No `Random`, no time, no device state, no server
 * round-trip. The same install sees the same paywall forever, which is the only
 * way the conversion numbers mean anything, and the only way the app does not
 * look broken when a user reopens it.
 */
interface ExperimentAssigner {
    fun <V : Any> assign(experiment: Experiment<V>, unitId: String): V

    /** Exposed for diagnostics and tests: which of [bucketCount] buckets. */
    fun bucketOf(experimentKey: String, unitId: String, bucketCount: Int): Int
}
