package com.vocable.recorder.domain.usecase

import com.vocable.recorder.domain.config.Flags
import com.vocable.recorder.fakes.FakeFeatureFlagProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FreeTierPolicyTest {

    private val flags = FakeFeatureFlagProvider()
    private val policy = FreeTierPolicy(flags)

    @Test
    fun `free tier limits come from the shipped defaults`() {
        val limits = policy.limitsFor(isPro = false)

        assertEquals(180_000L, limits.maxRecordingDurationMs)
        assertEquals(5, limits.maxSavedRecordings)
        assertEquals(60_000L, limits.maxTranscriptionDurationMs)
        assertFalse(limits.canExportTranscript)
    }

    @Test
    fun `pro has no limits at all`() {
        val limits = policy.limitsFor(isPro = true)

        assertNull(limits.maxRecordingDurationMs)
        assertNull(limits.maxSavedRecordings)
        assertNull(limits.maxTranscriptionDurationMs)
        assertTrue(limits.canExportTranscript)
    }

    @Test
    fun `free user under the library limit may record, capped in length`() {
        val decision = policy.evaluateStart(isPro = false, savedRecordingCount = 4)

        assertEquals(StartDecision.Allowed(180_000L), decision)
    }

    @Test
    fun `free user at the library limit is blocked`() {
        val decision = policy.evaluateStart(isPro = false, savedRecordingCount = 5)

        assertEquals(StartDecision.BlockedByLibrarySize(5), decision)
    }

    @Test
    fun `free user over the library limit is blocked`() {
        // Can happen if the remote limit is lowered after recordings were saved.
        val decision = policy.evaluateStart(isPro = false, savedRecordingCount = 9)

        assertEquals(StartDecision.BlockedByLibrarySize(5), decision)
    }

    @Test
    fun `pro user is never blocked and has no duration cap`() {
        val decision = policy.evaluateStart(isPro = true, savedRecordingCount = 500)

        assertEquals(StartDecision.Allowed(null), decision)
    }

    @Test
    fun `remote limit changes take effect without a release`() {
        flags.put(Flags.FreeMaxSavedRecordings.key, 2)
        flags.put(Flags.FreeMaxRecordingSeconds.key, 30)

        assertEquals(
            StartDecision.BlockedByLibrarySize(2),
            policy.evaluateStart(isPro = false, savedRecordingCount = 2),
        )
        assertEquals(
            StartDecision.Allowed(30_000L),
            policy.evaluateStart(isPro = false, savedRecordingCount = 1),
        )
    }

    @Test
    fun `short clips are transcribable on the free tier`() {
        assertEquals(
            TranscriptionDecision.Allowed,
            policy.evaluateTranscription(isPro = false, durationMs = 45_000L),
        )
    }

    @Test
    fun `long clips are blocked on the free tier`() {
        assertEquals(
            TranscriptionDecision.BlockedByDuration(60_000L),
            policy.evaluateTranscription(isPro = false, durationMs = 120_000L),
        )
    }

    @Test
    fun `a clip that only just exceeds the cap is allowed through the grace window`() {
        // MediaRecorder duration reporting is not exact; a 60.4s clip of a 60s
        // cap is rounding, not abuse.
        assertEquals(
            TranscriptionDecision.Allowed,
            policy.evaluateTranscription(isPro = false, durationMs = 60_400L),
        )
        assertEquals(
            TranscriptionDecision.BlockedByDuration(60_000L),
            policy.evaluateTranscription(isPro = false, durationMs = 61_500L),
        )
    }

    @Test
    fun `pro can transcribe any length`() {
        assertEquals(
            TranscriptionDecision.Allowed,
            policy.evaluateTranscription(isPro = true, durationMs = 3_600_000L),
        )
    }

    @Test
    fun `transcript export is pro only by default`() {
        assertFalse(policy.canExportTranscript(isPro = false))
        assertTrue(policy.canExportTranscript(isPro = true))
    }

    @Test
    fun `transcript export can be opened up remotely`() {
        flags.put(Flags.FreeTranscriptExportEnabled.key, true)

        assertTrue(policy.canExportTranscript(isPro = false))
    }

    @Test
    fun `remaining slots counts down and never goes negative`() {
        assertEquals(5, policy.remainingRecordingSlots(isPro = false, savedRecordingCount = 0))
        assertEquals(1, policy.remainingRecordingSlots(isPro = false, savedRecordingCount = 4))
        assertEquals(0, policy.remainingRecordingSlots(isPro = false, savedRecordingCount = 5))
        assertEquals(0, policy.remainingRecordingSlots(isPro = false, savedRecordingCount = 12))
        assertNull(policy.remainingRecordingSlots(isPro = true, savedRecordingCount = 12))
    }
}
