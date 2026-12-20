package com.vocable.recorder.data.recordings

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Owns every path the app writes audio to.
 *
 * Everything lives in app-private internal storage: no storage permission, no
 * MediaStore entry, and an uninstall takes the recordings with it. Exporting to
 * a user-visible location would be a deliberate share action, not the default.
 */
@Singleton
class RecordingFiles @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    val recordingsDir: File
        get() = File(context.filesDir, DIR_RECORDINGS).apply { if (!exists()) mkdirs() }

    /** Scratch space for PCM produced while transcribing. Safe to wipe. */
    val transcodeDir: File
        get() = File(context.cacheDir, DIR_TRANSCODE).apply { if (!exists()) mkdirs() }

    val indexFile: File
        get() = File(context.filesDir, FILE_INDEX)

    fun fileFor(fileName: String): File = File(recordingsDir, fileName)

    /** A fresh, collision-proof target for a new capture. */
    fun createCaptureFile(id: String): File = File(recordingsDir, "$id$EXTENSION")

    fun isAudioFile(file: File): Boolean =
        file.isFile && file.name.lowercase(Locale.US).endsWith(EXTENSION)

    fun clearTranscodeCache() {
        transcodeDir.listFiles()?.forEach { it.delete() }
    }

    companion object {
        const val EXTENSION = ".m4a"
        private const val DIR_RECORDINGS = "recordings"
        private const val DIR_TRANSCODE = "transcode"
        private const val FILE_INDEX = "recordings_index.json"
    }
}
