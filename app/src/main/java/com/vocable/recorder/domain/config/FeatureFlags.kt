package com.vocable.recorder.domain.config

/**
 * A typed remote-config key with a compiled-in default.
 *
 * The default is the contract: every read is answered synchronously from the
 * default (or a cached override) so no screen ever waits on a network call to
 * draw its first frame. A config fetch can only *change* values later, never
 * gate the UI.
 */
sealed class FlagKey<T>(val key: String, val default: T) {
    class BooleanKey(key: String, default: Boolean) : FlagKey<Boolean>(key, default)
    class IntKey(key: String, default: Int) : FlagKey<Int>(key, default)
    class StringKey(key: String, default: String) : FlagKey<String>(key, default)
}

/** Every flag the app reads. Adding one here is the whole registration step. */
object Flags {

    /** Master switch for the paywall A/B test. Off = everyone sees control. */
    val PaywallExperimentEnabled = FlagKey.BooleanKey("paywall_experiment_enabled", true)

    /** QA escape hatch: force a variant id. Empty string means "assign normally". */
    val PaywallForcedVariant = FlagKey.StringKey("paywall_forced_variant", "")

    /** Free tier: longest single capture, in seconds. */
    val FreeMaxRecordingSeconds = FlagKey.IntKey("free_max_recording_seconds", 180)

    /** Free tier: how many recordings may be kept at once. */
    val FreeMaxSavedRecordings = FlagKey.IntKey("free_max_saved_recordings", 5)

    /** Free tier: longest clip that may be transcribed, in seconds. */
    val FreeMaxTranscriptionSeconds = FlagKey.IntKey("free_max_transcription_seconds", 60)

    /** Free tier: whether transcript export/share is allowed. */
    val FreeTranscriptExportEnabled = FlagKey.BooleanKey("free_transcript_export_enabled", false)

    /** Show the upsell sheet right after a capture is cut short by the cap. */
    val UpsellAfterLimitEnabled = FlagKey.BooleanKey("upsell_after_limit_enabled", true)

    val all: List<FlagKey<*>> = listOf(
        PaywallExperimentEnabled,
        PaywallForcedVariant,
        FreeMaxRecordingSeconds,
        FreeMaxSavedRecordings,
        FreeMaxTranscriptionSeconds,
        FreeTranscriptExportEnabled,
        UpsellAfterLimitEnabled,
    )
}

/**
 * Reads flags. Implementations must answer [get] synchronously and must never
 * block; [refresh] is the only thing allowed to do I/O.
 */
interface FeatureFlagProvider {
    fun <T> get(key: FlagKey<T>): T

    /**
     * Pulls a fresh config snapshot if the implementation has one. Safe to call
     * at any time, including with no network. Returns true if values changed.
     */
    suspend fun refresh(): Boolean

    /** Local-only override, used by the debug tooling and tests. */
    fun <T> setOverride(key: FlagKey<T>, value: T)

    fun clearOverrides()
}

fun FeatureFlagProvider.boolean(key: FlagKey.BooleanKey): Boolean = get(key)
fun FeatureFlagProvider.int(key: FlagKey.IntKey): Int = get(key)
fun FeatureFlagProvider.string(key: FlagKey.StringKey): String = get(key)
