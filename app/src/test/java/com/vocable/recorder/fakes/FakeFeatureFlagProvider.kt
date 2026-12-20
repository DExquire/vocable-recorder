package com.vocable.recorder.fakes

import com.vocable.recorder.domain.config.FeatureFlagProvider
import com.vocable.recorder.domain.config.FlagKey

/**
 * In-memory flags. Unset keys fall through to the compiled default, which is
 * exactly the production behaviour, so a test that does not set a flag is
 * testing the real shipped value.
 */
class FakeFeatureFlagProvider(
    initial: Map<String, Any> = emptyMap(),
) : FeatureFlagProvider {

    private val values = initial.toMutableMap()
    var refreshCount: Int = 0
        private set

    @Suppress("UNCHECKED_CAST")
    override fun <T> get(key: FlagKey<T>): T {
        val raw = values[key.key] ?: return key.default
        return when (key) {
            is FlagKey.BooleanKey -> (raw as? Boolean ?: key.default) as T
            is FlagKey.IntKey -> (raw as? Int ?: key.default) as T
            is FlagKey.StringKey -> (raw as? String ?: key.default) as T
        }
    }

    override suspend fun refresh(): Boolean {
        refreshCount++
        return false
    }

    override fun <T> setOverride(key: FlagKey<T>, value: T) {
        val boxed = value as Any?
        if (boxed == null) values.remove(key.key) else values[key.key] = boxed
    }

    override fun clearOverrides() = values.clear()

    fun put(key: String, value: Any) {
        values[key] = value
    }
}
