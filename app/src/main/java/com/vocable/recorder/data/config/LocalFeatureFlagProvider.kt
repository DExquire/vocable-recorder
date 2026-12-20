package com.vocable.recorder.data.config

import android.content.Context
import android.util.Log
import com.vocable.recorder.di.IoDispatcher
import com.vocable.recorder.domain.config.FeatureFlagProvider
import com.vocable.recorder.domain.config.FlagKey
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

/**
 * Remote-config shaped flag store with compiled-in defaults.
 *
 * Reads are synchronous and allocation-free in the common case, resolved in this
 * order: local override -> last fetched snapshot -> compiled default. There is
 * no suspend read and no "loading" state, so the first frame of any screen can
 * be drawn before - or entirely without - a config fetch.
 *
 * [refresh] stands in for the network call. Here it parses a JSON document from
 * assets, which proves the plumbing end to end (parse, type coercion, change
 * detection) without taking a Firebase dependency. Replacing it with
 * `FirebaseRemoteConfig.fetchAndActivate()` is a change to this one method: the
 * key registry, the type coercion and every call site stay as they are.
 */
@Singleton
class LocalFeatureFlagProvider @Inject constructor(
    @ApplicationContext private val context: Context,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : FeatureFlagProvider {

    private val snapshot = AtomicReference<Map<String, JsonPrimitive>>(emptyMap())
    private val overrides = ConcurrentHashMap<String, Any>()

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    override fun <T> get(key: FlagKey<T>): T {
        overrides[key.key]?.let { override ->
            coerce(key, override)?.let { return it }
        }
        snapshot.get()[key.key]?.let { primitive ->
            fromJson(key, primitive)?.let { return it }
        }
        return key.default
    }

    override suspend fun refresh(): Boolean = withContext(ioDispatcher) {
        val parsed = runCatching {
            val text = context.assets.open(ASSET_NAME).bufferedReader().use { it.readText() }
            val root: JsonObject = json.parseToJsonElement(text).jsonObject
            root.entries
                .mapNotNull { (k, v) -> (v as? JsonPrimitive)?.let { k to it } }
                .toMap()
        }.getOrElse { error ->
            // A failed fetch is not an error state: defaults already answered
            // every read, and will keep doing so.
            Log.w(TAG, "Config refresh failed, keeping previous values", error)
            return@withContext false
        }

        val previous = snapshot.getAndSet(parsed)
        previous != parsed
    }

    override fun <T> setOverride(key: FlagKey<T>, value: T) {
        val boxed = value as Any?
        if (boxed == null) overrides.remove(key.key) else overrides[key.key] = boxed
    }

    override fun clearOverrides() {
        overrides.clear()
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> coerce(key: FlagKey<T>, raw: Any): T? = when (key) {
        is FlagKey.BooleanKey -> (raw as? Boolean) as T?
        is FlagKey.IntKey -> (raw as? Int) as T?
        is FlagKey.StringKey -> (raw as? String) as T?
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> fromJson(key: FlagKey<T>, primitive: JsonPrimitive): T? = when (key) {
        is FlagKey.BooleanKey -> primitive.booleanOrNull as T?
        is FlagKey.IntKey -> primitive.intOrNull as T?
        is FlagKey.StringKey -> (if (primitive.isString) primitive.content else null) as T?
    }

    private companion object {
        const val TAG = "FeatureFlags"
        const val ASSET_NAME = "remote_config.json"
    }
}
