package com.vocable.recorder.domain.repository

import com.vocable.recorder.domain.model.RecorderEffectEvent
import com.vocable.recorder.domain.model.RecorderSnapshot
import com.vocable.recorder.domain.recorder.RecorderInput
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * What the UI uses to drive a capture.
 *
 * The implementation does not record anything itself: it starts/commands the
 * foreground service, which owns the microphone. That indirection is what makes
 * a capture survive the activity going away.
 */
interface RecordingController {
    val snapshot: StateFlow<RecorderSnapshot>
    val events: SharedFlow<RecorderEffectEvent>

    fun start(maxDurationMs: Long?)
    fun pause()
    fun resume()
    fun stop()
    fun cancel()
}

/**
 * The microphone owner. Lives for the whole process, is driven by the
 * foreground service, and is the only class that touches `MediaRecorder`.
 */
interface AudioCaptureEngine {
    val snapshot: StateFlow<RecorderSnapshot>
    val events: SharedFlow<RecorderEffectEvent>

    /** Feeds one input through the state machine and performs its actions. */
    suspend fun submit(input: RecorderInput)
}
