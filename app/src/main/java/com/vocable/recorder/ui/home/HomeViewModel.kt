package com.vocable.recorder.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vocable.recorder.domain.analytics.Analytics
import com.vocable.recorder.domain.analytics.AnalyticsEvent
import com.vocable.recorder.domain.config.FeatureFlagProvider
import com.vocable.recorder.domain.config.Flags
import com.vocable.recorder.domain.model.PurchaseStatus
import com.vocable.recorder.domain.model.RecorderEffectEvent
import com.vocable.recorder.domain.model.RecorderPhase
import com.vocable.recorder.domain.model.Recording
import com.vocable.recorder.domain.model.TranscriptionError
import com.vocable.recorder.domain.model.TranscriptionOutcome
import com.vocable.recorder.domain.repository.AudioPlayer
import com.vocable.recorder.domain.repository.BillingRepository
import com.vocable.recorder.domain.repository.EntitlementRepository
import com.vocable.recorder.domain.repository.RecordingController
import com.vocable.recorder.domain.repository.RecordingsRepository
import com.vocable.recorder.domain.repository.SpeechTranscriber
import com.vocable.recorder.domain.usecase.FreeTierPolicy
import com.vocable.recorder.domain.usecase.StartDecision
import com.vocable.recorder.domain.usecase.TranscriptionDecision
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Home screen logic.
 *
 * Shape of this class, and why:
 *  - It owns no audio, no files and no Play client. It reads state from
 *    repositories and sends commands to them. That is what keeps a recording
 *    alive across a configuration change: nothing important lives here.
 *  - Every "is this allowed?" question goes to [FreeTierPolicy], and every
 *    answer about entitlement comes from [EntitlementRepository]. The ViewModel
 *    never decides what Pro means.
 *  - One-shot work (navigate to the paywall, show a snackbar, copy text) leaves
 *    through [effects] rather than sitting in state, so it cannot replay when
 *    the screen is recreated.
 */
@HiltViewModel
class HomeViewModel @Inject constructor(
    private val recordingController: RecordingController,
    private val recordingsRepository: RecordingsRepository,
    private val entitlementRepository: EntitlementRepository,
    private val billingRepository: BillingRepository,
    private val audioPlayer: AudioPlayer,
    private val transcriber: SpeechTranscriber,
    private val freeTierPolicy: FreeTierPolicy,
    private val flags: FeatureFlagProvider,
    private val analytics: Analytics,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        HomeUiState(transcriptionSupported = transcriber.isAvailable()),
    )
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private val _effects = Channel<HomeEffect>(Channel.BUFFERED)
    val effects: Flow<HomeEffect> = _effects.receiveAsFlow()

    init {
        observeEntitlement()
        observeRecordings()
        observeRecorder()
        observeRecorderEvents()
        observePlayback()
        observePurchases()
    }

    // ---- observation ----------------------------------------------------

    private fun observeEntitlement() {
        viewModelScope.launch {
            entitlementRepository.isPro.collect { isPro ->
                _uiState.update { state ->
                    state.copy(isPro = isPro).withRecalculatedLimits(isPro)
                }
            }
        }
    }

    private fun observeRecordings() {
        viewModelScope.launch {
            recordingsRepository.recordings.collect { recordings ->
                _uiState.update { state ->
                    state
                        .copy(
                            recordings = recordings,
                            // Drop the expansion if the row went away.
                            expandedRecordingId = state.expandedRecordingId
                                ?.takeIf { id -> recordings.any { it.id == id } },
                        )
                        .withRecalculatedLimits(state.isPro)
                }
            }
        }
    }

    private fun observeRecorder() {
        viewModelScope.launch {
            recordingController.snapshot.collect { snapshot ->
                _uiState.update { it.copy(recorder = snapshot) }
            }
        }
    }

    private fun observeRecorderEvents() {
        viewModelScope.launch {
            recordingController.events.collect { event ->
                when (event) {
                    is RecorderEffectEvent.Saved -> Unit // the list flow covers it

                    is RecorderEffectEvent.Failed -> {
                        _effects.send(HomeEffect.Message(event.reason))
                    }

                    is RecorderEffectEvent.DurationLimitReached -> {
                        val seconds = event.limitMs / 1_000
                        _effects.send(
                            HomeEffect.Message(
                                "Free recordings stop at $seconds seconds. Saved what we had.",
                            ),
                        )
                        if (flags.get(Flags.UpsellAfterLimitEnabled)) {
                            _effects.send(HomeEffect.ShowPaywall(SOURCE_DURATION_LIMIT))
                        }
                    }
                }
            }
        }
    }

    private fun observePlayback() {
        viewModelScope.launch {
            audioPlayer.snapshot.collect { snapshot ->
                _uiState.update { it.copy(playback = snapshot) }
            }
        }
    }

    private fun observePurchases() {
        viewModelScope.launch {
            billingRepository.purchases.collect { purchases ->
                val pending = purchases.any { it.status == PurchaseStatus.Pending }
                _uiState.update { it.copy(hasPendingPurchase = pending) }
            }
        }
    }

    private fun HomeUiState.withRecalculatedLimits(isPro: Boolean): HomeUiState = copy(
        limits = freeTierPolicy.limitsFor(isPro),
        remainingFreeSlots = freeTierPolicy.remainingRecordingSlots(isPro, recordings.size),
    )

    // ---- recording ------------------------------------------------------

    fun onRecordButtonClick() {
        val state = _uiState.value
        if (state.isCapturing) {
            recordingController.stop()
            return
        }

        when (val decision = freeTierPolicy.evaluateStart(state.isPro, state.recordings.size)) {
            is StartDecision.BlockedByLibrarySize -> {
                analytics.track(
                    AnalyticsEvent.LimitReached(
                        limit = "saved_recordings",
                        value = decision.limit.toLong(),
                    ),
                )
                viewModelScope.launch {
                    _effects.send(HomeEffect.ShowPaywall(SOURCE_LIBRARY_FULL))
                }
            }

            is StartDecision.Allowed -> {
                // Stop any playback first: two audio sessions at once is never
                // what the user meant, and on some devices it degrades capture.
                audioPlayer.stop()
                recordingController.start(decision.maxDurationMs)
            }
        }
    }

    fun onPauseResumeClick() {
        when (_uiState.value.recorder.phase) {
            is RecorderPhase.Recording -> recordingController.pause()
            is RecorderPhase.Paused -> recordingController.resume()
            RecorderPhase.Idle -> Unit
        }
    }

    fun onDiscardClick() {
        if (_uiState.value.isCapturing) {
            recordingController.cancel()
        }
    }

    // ---- library --------------------------------------------------------

    fun onRecordingClick(recording: Recording) {
        val expanded = _uiState.value.expandedRecordingId == recording.id
        _uiState.update {
            it.copy(expandedRecordingId = if (expanded) null else recording.id)
        }
        if (expanded) {
            audioPlayer.stop()
        }
    }

    fun onPlayPauseClick(recording: Recording) {
        val playback = _uiState.value.playback
        when {
            !playback.isFor(recording.id) -> audioPlayer.play(recording)
            playback.isPlaying -> audioPlayer.pause()
            else -> audioPlayer.resume()
        }
    }

    fun onSeek(positionMs: Long) {
        audioPlayer.seekTo(positionMs)
    }

    fun onRenameRequested(recording: Recording) {
        _uiState.update { it.copy(dialog = HomeDialog.Rename(recording)) }
    }

    fun onRenameConfirmed(recording: Recording, title: String) {
        viewModelScope.launch {
            recordingsRepository.rename(recording.id, title)
            _uiState.update { it.copy(dialog = null) }
        }
    }

    fun onDeleteRequested(recording: Recording) {
        _uiState.update { it.copy(dialog = HomeDialog.ConfirmDelete(recording)) }
    }

    fun onDeleteConfirmed(recording: Recording) {
        viewModelScope.launch {
            if (_uiState.value.playback.isFor(recording.id)) {
                audioPlayer.stop()
            }
            recordingsRepository.delete(recording.id)
            _uiState.update { it.copy(dialog = null) }
        }
    }

    fun onShowTranscript(recording: Recording) {
        _uiState.update { it.copy(dialog = HomeDialog.Transcript(recording)) }
    }

    fun onDialogDismissed() {
        _uiState.update { it.copy(dialog = null) }
    }

    // ---- transcription --------------------------------------------------

    fun onTranscribeClick(recording: Recording) {
        val state = _uiState.value
        if (!state.transcriptionSupported) {
            viewModelScope.launch {
                _effects.send(
                    HomeEffect.Message("This device has no on-device speech recogniser."),
                )
            }
            return
        }
        if (state.transcribingRecordingId != null) return

        when (val decision = freeTierPolicy.evaluateTranscription(state.isPro, recording.durationMs)) {
            is TranscriptionDecision.BlockedByDuration -> {
                analytics.track(
                    AnalyticsEvent.LimitReached(
                        limit = "transcription_duration_ms",
                        value = decision.maxDurationMs,
                    ),
                )
                viewModelScope.launch {
                    _effects.send(HomeEffect.ShowPaywall(SOURCE_TRANSCRIPTION_LIMIT))
                }
            }

            TranscriptionDecision.Allowed -> transcribe(recording)
        }
    }

    private fun transcribe(recording: Recording) {
        viewModelScope.launch {
            _uiState.update { it.copy(transcribingRecordingId = recording.id) }
            analytics.track(AnalyticsEvent.TranscriptionRequested)
            try {
                when (val outcome = transcriber.transcribe(recording)) {
                    is TranscriptionOutcome.Success -> {
                        recordingsRepository.updateTranscript(recording.id, outcome.text)
                        analytics.track(AnalyticsEvent.TranscriptionCompleted(outcome.text.length))
                    }

                    is TranscriptionOutcome.Failure -> {
                        analytics.track(AnalyticsEvent.TranscriptionFailed(outcome.error.name))
                        _effects.send(HomeEffect.Message(outcome.error.toMessage()))
                    }
                }
            } finally {
                _uiState.update { it.copy(transcribingRecordingId = null) }
            }
        }
    }

    fun onCopyTranscriptClick(recording: Recording) {
        val transcript = recording.transcript
        if (transcript.isNullOrBlank()) return

        if (!freeTierPolicy.canExportTranscript(_uiState.value.isPro)) {
            analytics.track(AnalyticsEvent.LimitReached(limit = "transcript_export", value = 0L))
            viewModelScope.launch {
                _effects.send(HomeEffect.ShowPaywall(SOURCE_TRANSCRIPT_EXPORT))
            }
            return
        }

        viewModelScope.launch {
            _effects.send(HomeEffect.CopyToClipboard("Vocable transcript", transcript))
            _effects.send(HomeEffect.Message("Transcript copied."))
        }
    }

    // ---- paywall --------------------------------------------------------

    fun onUpgradeClick() {
        viewModelScope.launch {
            _effects.send(HomeEffect.ShowPaywall(SOURCE_TOP_BAR))
        }
    }

    /** Called when the user comes back from Play, to pick up a new purchase. */
    fun refreshEntitlement() {
        viewModelScope.launch { entitlementRepository.refresh() }
    }

    private fun TranscriptionError.toMessage(): String = when (this) {
        TranscriptionError.Unavailable ->
            "On-device transcription is not available on this device."
        TranscriptionError.ExceedsFreeTierLimit ->
            "This recording is longer than the free transcription limit."
        TranscriptionError.DecodeFailed ->
            "Could not read the audio for this recording."
        TranscriptionError.NoSpeechDetected ->
            "No speech was recognised in this recording."
        TranscriptionError.Timeout ->
            "Transcription took too long and was stopped."
        TranscriptionError.RecognizerError ->
            "The speech recogniser failed. Try again."
    }

    companion object {
        const val SOURCE_TOP_BAR = "top_bar"
        const val SOURCE_LIBRARY_FULL = "library_full"
        const val SOURCE_DURATION_LIMIT = "duration_limit"
        const val SOURCE_TRANSCRIPTION_LIMIT = "transcription_limit"
        const val SOURCE_TRANSCRIPT_EXPORT = "transcript_export"
    }
}
