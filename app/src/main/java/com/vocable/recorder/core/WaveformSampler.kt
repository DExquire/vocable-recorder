package com.vocable.recorder.core

import kotlin.math.max

/**
 * Downsamples a capture's amplitude history into a fixed-size envelope.
 *
 * Peak-per-bucket rather than mean: an envelope is meant to show where the
 * loud parts were, and averaging flattens short peaks into nothing, which is
 * exactly the information a waveform exists to convey.
 */
object WaveformSampler {

    const val STORED_BUCKETS = 64

    fun downsample(values: List<Float>, buckets: Int = STORED_BUCKETS): List<Float> {
        if (buckets <= 0) return emptyList()
        if (values.isEmpty()) return emptyList()
        if (values.size <= buckets) return values.map { it.coerceIn(0f, 1f) }

        val result = ArrayList<Float>(buckets)
        val step = values.size.toDouble() / buckets
        for (index in 0 until buckets) {
            val start = (index * step).toInt()
            val end = ((index + 1) * step).toInt().coerceAtLeast(start + 1).coerceAtMost(values.size)
            var peak = 0f
            for (i in start until end) {
                peak = max(peak, values[i])
            }
            result.add(peak.coerceIn(0f, 1f))
        }
        return result
    }
}
