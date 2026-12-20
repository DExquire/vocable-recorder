package com.vocable.recorder.domain.model

/**
 * A single saved capture.
 *
 * [filePath] is an absolute path inside the app's private storage. Nothing in
 * the domain layer touches the file system; [filePath] is an opaque handle that
 * the data layer resolves.
 */
data class Recording(
    val id: String,
    val title: String,
    val filePath: String,
    val createdAtEpochMs: Long,
    val durationMs: Long,
    val sizeBytes: Long,
    val transcript: String? = null,
    /**
     * Peak-amplitude envelope captured while recording, normalised 0f..1f.
     * Empty for recordings recovered from disk, where no envelope exists.
     */
    val waveform: List<Float> = emptyList(),
) {
    val hasTranscript: Boolean get() = !transcript.isNullOrBlank()
}
