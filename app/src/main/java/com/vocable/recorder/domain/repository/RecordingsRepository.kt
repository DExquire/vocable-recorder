package com.vocable.recorder.domain.repository

import com.vocable.recorder.domain.model.Recording
import kotlinx.coroutines.flow.StateFlow

/**
 * The library of saved captures.
 *
 * The list is the single source of truth and is exposed as a [StateFlow] so the
 * UI never asks "how many recordings are there?" - it observes.
 */
interface RecordingsRepository {

    /** Newest first. */
    val recordings: StateFlow<List<Recording>>

    /** Reads the on-disk index. Idempotent; called once at process start. */
    suspend fun load()

    /** Registers a finished capture. Returns the stored row. */
    suspend fun add(
        filePath: String,
        durationMs: Long,
        title: String? = null,
        waveform: List<Float> = emptyList(),
    ): Recording

    suspend fun rename(id: String, title: String)

    /** Removes the row and the audio file. */
    suspend fun delete(id: String)

    suspend fun updateTranscript(id: String, transcript: String)

    fun find(id: String): Recording?
}
