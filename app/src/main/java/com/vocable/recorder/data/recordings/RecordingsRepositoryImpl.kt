package com.vocable.recorder.data.recordings

import android.media.MediaMetadataRetriever
import android.util.Log
import com.vocable.recorder.core.Clock
import com.vocable.recorder.di.IoDispatcher
import com.vocable.recorder.domain.model.Recording
import com.vocable.recorder.domain.repository.RecordingsRepository
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Library of saved captures, backed by [RecordingIndexStore].
 *
 * Two behaviours worth calling out:
 *  - **Reconciliation on load.** Index entries whose audio file has vanished are
 *    dropped, and audio files with no index entry are adopted (duration probed
 *    from the container). A capture that is interrupted by a process death after
 *    the file is written but before the index is flushed therefore still shows up.
 *  - **Delete removes the file too.** An orphaned m4a would otherwise be
 *    re-adopted on the next launch and the deletion would appear to undo itself.
 */
@Singleton
class RecordingsRepositoryImpl @Inject constructor(
    private val files: RecordingFiles,
    private val indexStore: RecordingIndexStore,
    private val clock: Clock,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : RecordingsRepository {

    private val _recordings = MutableStateFlow<List<Recording>>(emptyList())
    override val recordings: StateFlow<List<Recording>> = _recordings.asStateFlow()

    private val mutex = Mutex()
    private var loaded = false

    override suspend fun load() {
        mutex.withLock {
            if (loaded) return@withLock
            val document = indexStore.read()
            val reconciled = withContext(ioDispatcher) { reconcile(document.items) }
            if (reconciled != document.items) {
                indexStore.write(RecordingIndexDocument(items = reconciled))
            }
            _recordings.value = reconciled.toDomain()
            loaded = true
        }
    }

    override suspend fun add(
        filePath: String,
        durationMs: Long,
        title: String?,
        waveform: List<Float>,
    ): Recording {
        val file = File(filePath)
        return mutex.withLock {
            val current = currentEntries()
            val entry = RecordingEntry(
                id = UUID.randomUUID().toString(),
                title = title ?: nextDefaultTitle(current),
                fileName = file.name,
                createdAtEpochMs = clock.nowEpochMs(),
                durationMs = durationMs.coerceAtLeast(0L),
                waveform = waveform,
            )
            val updated = listOf(entry) + current
            persist(updated)
            entry.toDomain()
        }
    }

    override suspend fun rename(id: String, title: String) {
        val cleaned = title.trim().take(MAX_TITLE_LENGTH)
        if (cleaned.isEmpty()) return
        mutex.withLock {
            val updated = currentEntries().map { entry ->
                if (entry.id == id) entry.copy(title = cleaned) else entry
            }
            persist(updated)
        }
    }

    override suspend fun delete(id: String) {
        mutex.withLock {
            val current = currentEntries()
            val target = current.firstOrNull { it.id == id } ?: return@withLock
            withContext(ioDispatcher) {
                val file = files.fileFor(target.fileName)
                if (file.exists() && !file.delete()) {
                    Log.w(TAG, "Could not delete ${file.name}; index entry removed anyway")
                }
            }
            persist(current.filterNot { it.id == id })
        }
    }

    override suspend fun updateTranscript(id: String, transcript: String) {
        mutex.withLock {
            val updated = currentEntries().map { entry ->
                if (entry.id == id) entry.copy(transcript = transcript) else entry
            }
            persist(updated)
        }
    }

    override fun find(id: String): Recording? = _recordings.value.firstOrNull { it.id == id }

    // ---- internals ------------------------------------------------------

    private suspend fun persist(entries: List<RecordingEntry>) {
        val sorted = entries.sortedByDescending { it.createdAtEpochMs }
        indexStore.write(RecordingIndexDocument(items = sorted))
        _recordings.value = sorted.toDomain()
    }

    /**
     * Rebuilds the entry list from what is actually on disk. Runs on IO.
     */
    private fun reconcile(entries: List<RecordingEntry>): List<RecordingEntry> {
        val onDisk = files.recordingsDir.listFiles()
            ?.filter { files.isAudioFile(it) }
            ?.associateBy { it.name }
            .orEmpty()

        val kept = entries.filter { onDisk.containsKey(it.fileName) }
        val known = kept.mapTo(mutableSetOf()) { it.fileName }

        val adopted = onDisk.values
            .filterNot { known.contains(it.name) }
            .map { file ->
                RecordingEntry(
                    id = UUID.randomUUID().toString(),
                    title = "Recovered recording",
                    fileName = file.name,
                    createdAtEpochMs = file.lastModified(),
                    durationMs = probeDurationMs(file),
                )
            }

        if (adopted.isNotEmpty()) {
            Log.i(TAG, "Adopted ${adopted.size} recording(s) missing from the index")
        }
        return (kept + adopted).sortedByDescending { it.createdAtEpochMs }
    }

    /** Reads the duration out of the container. 0 when the file is unreadable. */
    private fun probeDurationMs(file: File): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?: 0L
        } catch (error: Exception) {
            Log.w(TAG, "Could not probe duration of ${file.name}", error)
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun currentEntries(): List<RecordingEntry> = _recordings.value.map { recording ->
        RecordingEntry(
            id = recording.id,
            title = recording.title,
            fileName = File(recording.filePath).name,
            createdAtEpochMs = recording.createdAtEpochMs,
            durationMs = recording.durationMs,
            transcript = recording.transcript,
            waveform = recording.waveform,
        )
    }

    private fun nextDefaultTitle(entries: List<RecordingEntry>): String {
        val highest = entries
            .mapNotNull { entry -> DEFAULT_TITLE_PATTERN.matchEntire(entry.title)?.groupValues?.get(1) }
            .mapNotNull { it.toIntOrNull() }
            .maxOrNull()
            ?: 0
        return "Recording ${highest + 1}"
    }

    private fun List<RecordingEntry>.toDomain(): List<Recording> = map { it.toDomain() }

    private fun RecordingEntry.toDomain(): Recording {
        val file = files.fileFor(fileName)
        return Recording(
            id = id,
            title = title,
            filePath = file.absolutePath,
            createdAtEpochMs = createdAtEpochMs,
            durationMs = durationMs,
            sizeBytes = if (file.exists()) file.length() else 0L,
            transcript = transcript,
            waveform = waveform,
        )
    }

    private companion object {
        const val TAG = "RecordingsRepository"
        const val MAX_TITLE_LENGTH = 80
        val DEFAULT_TITLE_PATTERN = Regex("""Recording (\d+)""")
    }
}
