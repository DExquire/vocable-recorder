package com.vocable.recorder.ui.home

import app.cash.turbine.test
import com.vocable.recorder.MainDispatcherRule
import com.vocable.recorder.domain.config.Flags
import com.vocable.recorder.domain.model.PurchaseRecord
import com.vocable.recorder.domain.model.PurchaseStatus
import com.vocable.recorder.domain.model.RecorderEffectEvent
import com.vocable.recorder.domain.model.RecorderPhase
import com.vocable.recorder.domain.model.RecorderSnapshot
import com.vocable.recorder.domain.model.Recording
import com.vocable.recorder.domain.model.TranscriptionOutcome
import com.vocable.recorder.domain.usecase.FreeTierPolicy
import com.vocable.recorder.fakes.FakeAnalytics
import com.vocable.recorder.fakes.FakeAudioPlayer
import com.vocable.recorder.fakes.FakeBillingRepository
import com.vocable.recorder.fakes.FakeEntitlementRepository
import com.vocable.recorder.fakes.FakeFeatureFlagProvider
import com.vocable.recorder.fakes.FakeRecordingController
import com.vocable.recorder.fakes.FakeRecordingsRepository
import com.vocable.recorder.fakes.FakeSpeechTranscriber
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Free-tier enforcement at the screen level.
 *
 * The policy itself is tested in isolation; this checks that the ViewModel
 * actually asks it, respects the answer, routes the user to the paywall with the
 * right attribution, and reports the limit to analytics.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val controller = FakeRecordingController()
    private val recordings = FakeRecordingsRepository()
    private val entitlement = FakeEntitlementRepository(isPro = false)
    private val billing = FakeBillingRepository()
    private val player = FakeAudioPlayer()
    private val transcriber = FakeSpeechTranscriber()
    private val flags = FakeFeatureFlagProvider()
    private val analytics = FakeAnalytics()

    private fun viewModel(): HomeViewModel = HomeViewModel(
        recordingController = controller,
        recordingsRepository = recordings,
        entitlementRepository = entitlement,
        billingRepository = billing,
        audioPlayer = player,
        transcriber = transcriber,
        freeTierPolicy = FreeTierPolicy(flags),
        flags = flags,
        analytics = analytics,
    )

    private fun recording(
        id: String,
        durationMs: Long = 30_000L,
        transcript: String? = null,
    ) = Recording(
        id = id,
        title = "Recording $id",
        filePath = "/tmp/$id.m4a",
        createdAtEpochMs = 0L,
        durationMs = durationMs,
        sizeBytes = 1_000L,
        transcript = transcript,
    )

    @Test
    fun `free user under the limit starts a capped recording`() = runTest {
        recordings.setRecordings(listOf(recording("a"), recording("b")))
        val vm = viewModel()
        advanceUntilIdle()

        vm.onRecordButtonClick()
        advanceUntilIdle()

        assertEquals(listOf(180_000L), controller.startCalls)
    }

    @Test
    fun `pro user records without a cap`() = runTest {
        entitlement.setPro(true)
        val vm = viewModel()
        advanceUntilIdle()

        vm.onRecordButtonClick()
        advanceUntilIdle()

        assertEquals(listOf<Long?>(null), controller.startCalls)
    }

    @Test
    fun `a full free library sends the user to the paywall instead of recording`() = runTest {
        recordings.setRecordings(List(5) { recording("id-$it") })
        val vm = viewModel()
        advanceUntilIdle()

        vm.effects.test {
            vm.onRecordButtonClick()
            advanceUntilIdle()

            val effect = awaitItem()
            assertTrue(effect is HomeEffect.ShowPaywall)
            assertEquals(
                HomeViewModel.SOURCE_LIBRARY_FULL,
                (effect as HomeEffect.ShowPaywall).source,
            )
        }

        assertTrue(controller.startCalls.isEmpty())
        assertEquals(1, analytics.countOf("limit_reached"))
        assertEquals("saved_recordings", analytics.paramsFor("limit_reached")["limit"])
    }

    @Test
    fun `a pro user with a large library records normally`() = runTest {
        recordings.setRecordings(List(40) { recording("id-$it") })
        entitlement.setPro(true)
        val vm = viewModel()
        advanceUntilIdle()

        vm.onRecordButtonClick()
        advanceUntilIdle()

        assertEquals(1, controller.startCalls.size)
    }

    @Test
    fun `remaining free slots are exposed to the UI`() = runTest {
        recordings.setRecordings(List(3) { recording("id-$it") })
        val vm = viewModel()
        advanceUntilIdle()

        assertEquals(2, vm.uiState.value.remainingFreeSlots)

        entitlement.setPro(true)
        advanceUntilIdle()

        assertNull(vm.uiState.value.remainingFreeSlots)
    }

    @Test
    fun `tapping record while capturing stops instead of starting`() = runTest {
        val vm = viewModel()
        advanceUntilIdle()
        controller.setSnapshot(RecorderSnapshot(phase = RecorderPhase.Recording))
        advanceUntilIdle()

        vm.onRecordButtonClick()
        advanceUntilIdle()

        assertEquals(1, controller.stopCalls)
        assertTrue(controller.startCalls.isEmpty())
    }

    @Test
    fun `hitting the duration limit offers the paywall when the flag is on`() = runTest {
        val vm = viewModel()
        advanceUntilIdle()

        vm.effects.test {
            controller.emit(RecorderEffectEvent.DurationLimitReached(180_000L))
            advanceUntilIdle()

            assertTrue(awaitItem() is HomeEffect.Message)
            val paywall = awaitItem()
            assertTrue(paywall is HomeEffect.ShowPaywall)
            assertEquals(
                HomeViewModel.SOURCE_DURATION_LIMIT,
                (paywall as HomeEffect.ShowPaywall).source,
            )
        }
    }

    @Test
    fun `hitting the duration limit stays quiet when the upsell flag is off`() = runTest {
        flags.put(Flags.UpsellAfterLimitEnabled.key, false)
        val vm = viewModel()
        advanceUntilIdle()

        vm.effects.test {
            controller.emit(RecorderEffectEvent.DurationLimitReached(180_000L))
            advanceUntilIdle()

            assertTrue(awaitItem() is HomeEffect.Message)
            expectNoEvents()
        }
    }

    @Test
    fun `transcribing a long recording on the free tier hits the paywall`() = runTest {
        val long = recording("long", durationMs = 300_000L)
        recordings.setRecordings(listOf(long))
        val vm = viewModel()
        advanceUntilIdle()

        vm.effects.test {
            vm.onTranscribeClick(long)
            advanceUntilIdle()

            val effect = awaitItem()
            assertEquals(
                HomeViewModel.SOURCE_TRANSCRIPTION_LIMIT,
                (effect as HomeEffect.ShowPaywall).source,
            )
        }

        assertTrue(transcriber.requested.isEmpty())
    }

    @Test
    fun `transcribing a short recording stores the transcript`() = runTest {
        val short = recording("short", durationMs = 20_000L)
        recordings.setRecordings(listOf(short))
        transcriber.outcome = TranscriptionOutcome.Success("the quick brown fox")
        val vm = viewModel()
        advanceUntilIdle()

        vm.onTranscribeClick(short)
        advanceUntilIdle()

        assertEquals("the quick brown fox", recordings.transcripts["short"])
        assertTrue(analytics.names().contains("transcription_completed"))
        assertNull(vm.uiState.value.transcribingRecordingId)
    }

    @Test
    fun `a pro user can transcribe a long recording`() = runTest {
        val long = recording("long", durationMs = 900_000L)
        recordings.setRecordings(listOf(long))
        entitlement.setPro(true)
        val vm = viewModel()
        advanceUntilIdle()

        vm.onTranscribeClick(long)
        advanceUntilIdle()

        assertEquals(listOf("long"), transcriber.requested)
    }

    @Test
    fun `transcript export is blocked on the free tier`() = runTest {
        val withText = recording("t", transcript = "some words")
        recordings.setRecordings(listOf(withText))
        val vm = viewModel()
        advanceUntilIdle()

        vm.effects.test {
            vm.onCopyTranscriptClick(withText)
            advanceUntilIdle()

            val effect = awaitItem()
            assertEquals(
                HomeViewModel.SOURCE_TRANSCRIPT_EXPORT,
                (effect as HomeEffect.ShowPaywall).source,
            )
        }
        assertEquals("transcript_export", analytics.paramsFor("limit_reached")["limit"])
    }

    @Test
    fun `transcript export works for pro users`() = runTest {
        val withText = recording("t", transcript = "some words")
        recordings.setRecordings(listOf(withText))
        entitlement.setPro(true)
        val vm = viewModel()
        advanceUntilIdle()

        vm.effects.test {
            vm.onCopyTranscriptClick(withText)
            advanceUntilIdle()

            val copy = awaitItem()
            assertTrue(copy is HomeEffect.CopyToClipboard)
            assertEquals("some words", (copy as HomeEffect.CopyToClipboard).text)
            assertTrue(awaitItem() is HomeEffect.Message)
        }
    }

    @Test
    fun `starting a recording stops playback first`() = runTest {
        val vm = viewModel()
        advanceUntilIdle()

        vm.onRecordButtonClick()
        advanceUntilIdle()

        assertEquals(1, player.stopCalls)
    }

    @Test
    fun `deleting the playing recording stops the player`() = runTest {
        val target = recording("playing")
        recordings.setRecordings(listOf(target))
        val vm = viewModel()
        advanceUntilIdle()

        vm.onPlayPauseClick(target)
        advanceUntilIdle()
        vm.onDeleteConfirmed(target)
        advanceUntilIdle()

        assertEquals(listOf("playing"), player.played)
        assertEquals(1, player.stopCalls)
        assertEquals(listOf("playing"), recordings.deleted)
    }

    @Test
    fun `a pending purchase is surfaced in state`() = runTest {
        val vm = viewModel()
        advanceUntilIdle()

        billing.setPurchases(
            listOf(
                PurchaseRecord(
                    purchaseToken = "t",
                    productIds = listOf("vocable_pro"),
                    status = PurchaseStatus.Pending,
                    isAcknowledged = false,
                    isAutoRenewing = false,
                    purchaseTimeMs = 0L,
                ),
            ),
        )
        advanceUntilIdle()

        assertTrue(vm.uiState.value.hasPendingPurchase)
    }

    @Test
    fun `transcription is refused when the device has no recogniser`() = runTest {
        transcriber.setAvailable(false)
        val target = recording("x", durationMs = 10_000L)
        recordings.setRecordings(listOf(target))
        val vm = viewModel()
        advanceUntilIdle()

        vm.effects.test {
            vm.onTranscribeClick(target)
            advanceUntilIdle()

            assertTrue(awaitItem() is HomeEffect.Message)
        }
        assertTrue(transcriber.requested.isEmpty())
    }
}
