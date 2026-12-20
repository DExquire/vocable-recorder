package com.vocable.recorder.data.recordings

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * On-disk shape of the library index.
 *
 * [version] exists so a future migration has something to branch on; unknown
 * future versions are treated as "rebuild from the directory listing" rather
 * than as a crash.
 */
@Serializable
data class RecordingIndexDocument(
    @SerialName("version") val version: Int = CURRENT_VERSION,
    @SerialName("items") val items: List<RecordingEntry> = emptyList(),
) {
    companion object {
        const val CURRENT_VERSION = 1
    }
}

/**
 * The file name - not an absolute path - is persisted. Absolute paths to
 * internal storage are not stable across backup/restore or across a user
 * profile, and a stale absolute path is indistinguishable from a deleted file.
 */
@Serializable
data class RecordingEntry(
    @SerialName("id") val id: String,
    @SerialName("title") val title: String,
    @SerialName("file_name") val fileName: String,
    @SerialName("created_at") val createdAtEpochMs: Long,
    @SerialName("duration_ms") val durationMs: Long,
    @SerialName("transcript") val transcript: String? = null,
    @SerialName("waveform") val waveform: List<Float> = emptyList(),
)
