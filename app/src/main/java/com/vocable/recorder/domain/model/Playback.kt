package com.vocable.recorder.domain.model

/** Snapshot of the single shared audio player. */
data class PlaybackSnapshot(
    val recordingId: String? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
) {
    fun isFor(id: String): Boolean = recordingId == id

    val progress: Float
        get() = if (durationMs <= 0L) 0f else (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
}
