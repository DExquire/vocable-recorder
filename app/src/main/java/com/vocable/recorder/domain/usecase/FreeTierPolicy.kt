package com.vocable.recorder.domain.usecase

import com.vocable.recorder.domain.config.FeatureFlagProvider
import com.vocable.recorder.domain.config.Flags
import com.vocable.recorder.domain.model.TierLimits
import javax.inject.Inject
import javax.inject.Singleton

/** Why a capture cannot start, or how long it may run. */
sealed interface StartDecision {
    /** [maxDurationMs] null means unlimited. */
    data class Allowed(val maxDurationMs: Long?) : StartDecision

    /** Library is full on the free tier. */
    data class BlockedByLibrarySize(val limit: Int) : StartDecision
}

sealed interface TranscriptionDecision {
    data object Allowed : TranscriptionDecision
    data class BlockedByDuration(val maxDurationMs: Long) : TranscriptionDecision
}

/**
 * The free-tier rules, in one place.
 *
 * Every ceiling is read from a flag, so the business can move a limit without a
 * release, and every decision is a pure function of
 * (entitlement, current state, flags) - which is exactly what makes it testable
 * and what keeps "is this allowed?" out of the ViewModels.
 */
@Singleton
class FreeTierPolicy @Inject constructor(
    private val flags: FeatureFlagProvider,
) {

    fun limitsFor(isPro: Boolean): TierLimits {
        if (isPro) return TierLimits.Unlimited
        return TierLimits(
            maxRecordingDurationMs = flags.get(Flags.FreeMaxRecordingSeconds).toLong() * 1_000L,
            maxSavedRecordings = flags.get(Flags.FreeMaxSavedRecordings),
            maxTranscriptionDurationMs = flags.get(Flags.FreeMaxTranscriptionSeconds).toLong() * 1_000L,
            canExportTranscript = flags.get(Flags.FreeTranscriptExportEnabled),
        )
    }

    fun evaluateStart(isPro: Boolean, savedRecordingCount: Int): StartDecision {
        val limits = limitsFor(isPro)
        val maxSaved = limits.maxSavedRecordings
        if (maxSaved != null && savedRecordingCount >= maxSaved) {
            return StartDecision.BlockedByLibrarySize(maxSaved)
        }
        return StartDecision.Allowed(limits.maxRecordingDurationMs)
    }

    fun evaluateTranscription(isPro: Boolean, durationMs: Long): TranscriptionDecision {
        val max = limitsFor(isPro).maxTranscriptionDurationMs ?: return TranscriptionDecision.Allowed
        // A one-second grace: a 180.4s capture of a 180s cap is not a free-tier
        // violation, it is rounding in MediaRecorder's duration reporting.
        return if (durationMs > max + 1_000L) {
            TranscriptionDecision.BlockedByDuration(max)
        } else {
            TranscriptionDecision.Allowed
        }
    }

    fun canExportTranscript(isPro: Boolean): Boolean = limitsFor(isPro).canExportTranscript

    /** Remaining free slots, or null when unlimited. */
    fun remainingRecordingSlots(isPro: Boolean, savedRecordingCount: Int): Int? {
        val max = limitsFor(isPro).maxSavedRecordings ?: return null
        return (max - savedRecordingCount).coerceAtLeast(0)
    }
}
