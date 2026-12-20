package com.vocable.recorder.domain.experiment

import java.security.MessageDigest

/**
 * Deterministic, platform-independent string hash.
 *
 * SHA-256 rather than [String.hashCode] because `hashCode` is only contractually
 * stable within a JVM run for some types, is 32-bit, and clusters badly on the
 * UUID-shaped inputs we feed it. The first eight bytes are read big-endian and
 * the sign bit is cleared, so the result is always non-negative and the same on
 * every device and in every test run.
 */
object StableHash {

    fun of(input: String): Long {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        var value = 0L
        for (i in 0 until 8) {
            value = (value shl 8) or (digest[i].toLong() and 0xFF)
        }
        return value and Long.MAX_VALUE
    }
}
