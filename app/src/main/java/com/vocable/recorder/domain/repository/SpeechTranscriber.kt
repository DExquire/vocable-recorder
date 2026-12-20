package com.vocable.recorder.domain.repository

import com.vocable.recorder.domain.model.Recording
import com.vocable.recorder.domain.model.TranscriptionOutcome

interface SpeechTranscriber {
    /** False when the device has no usable on-device recogniser. */
    fun isAvailable(): Boolean

    suspend fun transcribe(recording: Recording): TranscriptionOutcome
}
