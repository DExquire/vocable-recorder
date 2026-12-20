package com.vocable.recorder.ui.home

import com.vocable.recorder.domain.model.PlaybackSnapshot
import com.vocable.recorder.domain.model.RecorderSnapshot
import com.vocable.recorder.domain.model.Recording
import com.vocable.recorder.domain.model.TierLimits

/** Everything the home screen draws, in one immutable snapshot. */
data class HomeUiState(
    val isPro: Boolean = false,
    val recorder: RecorderSnapshot = RecorderSnapshot(),
    val recordings: List<Recording> = emptyList(),
    val playback: PlaybackSnapshot = PlaybackSnapshot(),
    val expandedRecordingId: String? = null,
    val limits: TierLimits = TierLimits.Unlimited,
    /** Null when unlimited. */
    val remainingFreeSlots: Int? = null,
    val transcriptionSupported: Boolean = false,
    val transcribingRecordingId: String? = null,
    /** A Play purchase is waiting on a slow payment method. */
    val hasPendingPurchase: Boolean = false,
    val dialog: HomeDialog? = null,
) {
    val isCapturing: Boolean get() = recorder.phase.isActive
    val isLibraryFull: Boolean get() = remainingFreeSlots == 0
}

sealed interface HomeDialog {
    data class Rename(val recording: Recording) : HomeDialog
    data class ConfirmDelete(val recording: Recording) : HomeDialog
    data class Transcript(val recording: Recording) : HomeDialog
}

/** One-shot things the screen must do, never re-run on recomposition. */
sealed interface HomeEffect {
    data class ShowPaywall(val source: String) : HomeEffect
    data class Message(val text: String) : HomeEffect
    data class CopyToClipboard(val label: String, val text: String) : HomeEffect
}
