package com.vocable.recorder.domain.repository

import com.vocable.recorder.domain.model.PlaybackSnapshot
import com.vocable.recorder.domain.model.Recording
import kotlinx.coroutines.flow.StateFlow

/** One shared player; starting a second recording stops the first. */
interface AudioPlayer {
    val snapshot: StateFlow<PlaybackSnapshot>

    fun play(recording: Recording)
    fun pause()
    fun resume()
    fun seekTo(positionMs: Long)
    fun stop()
}
