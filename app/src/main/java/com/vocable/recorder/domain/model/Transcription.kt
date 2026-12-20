package com.vocable.recorder.domain.model

sealed interface TranscriptionOutcome {
    data class Success(val text: String) : TranscriptionOutcome
    data class Failure(val error: TranscriptionError) : TranscriptionOutcome
}

enum class TranscriptionError {
    /** No on-device recogniser, or the platform is too old to feed it a file. */
    Unavailable,

    /** Clip exceeds the free-tier transcription ceiling. */
    ExceedsFreeTierLimit,

    /** Could not decode the m4a into PCM. */
    DecodeFailed,

    NoSpeechDetected,
    Timeout,
    RecognizerError,
}
