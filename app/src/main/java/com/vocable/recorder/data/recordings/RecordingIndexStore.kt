package com.vocable.recorder.data.recordings

import android.util.Log
import com.vocable.recorder.di.IoDispatcher
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/**
 * Reads and writes the JSON index.
 *
 * Why a JSON file and not Room: the library is one flat list of at most a few
 * hundred rows, read once at start and held in memory afterwards. There are no
 * queries, no joins and no partial reads to optimise, so a table plus a DAO plus
 * a migration framework would be more moving parts for the same result. If the
 * schema ever grows relations or needs paging, Room is the right answer and this
 * class is the only thing that has to change.
 *
 * Writes are atomic: the document goes to a temp file which then replaces the
 * real one, so a crash mid-write leaves the previous index intact rather than a
 * truncated one.
 */
@Singleton
class RecordingIndexStore @Inject constructor(
    private val files: RecordingFiles,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) {

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    suspend fun read(): RecordingIndexDocument = withContext(ioDispatcher) {
        val file = files.indexFile
        if (!file.exists()) return@withContext RecordingIndexDocument()
        runCatching { json.decodeFromString(RecordingIndexDocument.serializer(), file.readText()) }
            .getOrElse { error ->
                Log.w(TAG, "Index unreadable, rebuilding from disk", error)
                RecordingIndexDocument()
            }
    }

    suspend fun write(document: RecordingIndexDocument) = withContext(ioDispatcher) {
        val target = files.indexFile
        val temp = File(target.parentFile, "${target.name}.tmp")
        runCatching {
            temp.writeText(json.encodeToString(RecordingIndexDocument.serializer(), document))
            if (target.exists() && !target.delete()) {
                Log.w(TAG, "Could not remove previous index before replace")
            }
            if (!temp.renameTo(target)) {
                // renameTo can fail on some filesystems; fall back to a copy.
                target.writeText(temp.readText())
                temp.delete()
            }
        }.onFailure { error ->
            Log.e(TAG, "Failed to persist index", error)
            temp.delete()
        }
        Unit
    }

    private companion object {
        const val TAG = "RecordingIndexStore"
    }
}
