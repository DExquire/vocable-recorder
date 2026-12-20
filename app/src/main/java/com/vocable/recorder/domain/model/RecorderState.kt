package com.vocable.recorder.domain.model

/** Why a capture is currently paused. Drives auto-resume. */
enum class PauseCause {
    /** The user tapped pause. Only the user resumes it. */
    User,

    /** Audio focus was taken away (call, alarm, assistant). We resume it. */
    Interruption,
}

/** The externally visible phase of the capture pipeline. */
sealed interface RecorderPhase {
    data object Idle : RecorderPhase
    data object Recording : RecorderPhase
    data class Paused(val cause: PauseCause) : RecorderPhase

    val isActive: Boolean get() = this is Recording || this is Paused
}

/**
 * Everything the recorder UI needs, in one immutable snapshot.
 *
 * [amplitudes] is normalised to 0f..1f, oldest first, capped by the recorder so
 * it never grows without bound.
 */
data class RecorderSnapshot(
    val phase: RecorderPhase = RecorderPhase.Idle,
    val elapsedMs: Long = 0L,
    val amplitudes: List<Float> = emptyList(),
    val maxDurationMs: Long? = null,
) {
    val remainingMs: Long? get() = maxDurationMs?.let { (it - elapsedMs).coerceAtLeast(0L) }
}

/** One-shot things that happen to a capture, surfaced to the UI as events. */
sealed interface RecorderEffectEvent {
    data class Saved(val recording: Recording) : RecorderEffectEvent
    data class Failed(val reason: String) : RecorderEffectEvent

    /** Free-tier duration cap hit; the capture was stopped and saved. */
    data class DurationLimitReached(val limitMs: Long) : RecorderEffectEvent
}
