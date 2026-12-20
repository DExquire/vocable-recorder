package com.vocable.recorder.data.transcription

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.annotation.RequiresApi
import com.vocable.recorder.data.recordings.RecordingFiles
import com.vocable.recorder.di.MainDispatcher
import com.vocable.recorder.domain.model.Recording
import com.vocable.recorder.domain.model.TranscriptionError
import com.vocable.recorder.domain.model.TranscriptionOutcome
import com.vocable.recorder.domain.repository.SpeechTranscriber
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Transcribes a saved recording with the platform's on-device recogniser.
 *
 * How it works: the m4a is decoded to raw PCM ([PcmDecoder]), the PCM file's
 * descriptor is handed to [SpeechRecognizer] through
 * [RecognizerIntent.EXTRA_AUDIO_SOURCE], and the recogniser runs locally with
 * [RecognizerIntent.EXTRA_PREFER_OFFLINE].
 *
 * Known limits, stated plainly because they shape the product:
 *  - `EXTRA_AUDIO_SOURCE` is API 31+. Below that there is no supported way to
 *    feed a file to `SpeechRecognizer` at all, so [isAvailable] returns false
 *    and the UI hides the action rather than failing at tap time.
 *  - The recogniser endpoints on silence. A single non-segmented session
 *    returns the first utterance, not a full transcript of a long recording.
 *    That is why transcription is capped to short clips, and why a production
 *    build of this feature would either drive a segmented session on API 33+ or
 *    send the audio to a server-side model.
 *  - Support for file-descriptor input varies by OEM recogniser. A device whose
 *    recogniser ignores the extra reports no match rather than crashing.
 */
@Singleton
class OnDeviceSpeechTranscriber @Inject constructor(
    @ApplicationContext private val context: Context,
    private val decoder: PcmDecoder,
    private val files: RecordingFiles,
    @MainDispatcher private val mainDispatcher: CoroutineDispatcher,
) : SpeechTranscriber {

    override fun isAvailable(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        return runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }
            .getOrDefault(false)
    }

    override suspend fun transcribe(recording: Recording): TranscriptionOutcome {
        // The explicit level check (rather than relying on isAvailable) is what
        // lets lint see that the API 31 calls below are guarded.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !isAvailable()) {
            return TranscriptionOutcome.Failure(TranscriptionError.Unavailable)
        }

        val decoded = decoder.decode(File(recording.filePath))
            ?: return TranscriptionOutcome.Failure(TranscriptionError.DecodeFailed)

        return try {
            val timeoutMs = (recording.durationMs * TIMEOUT_MULTIPLIER) + TIMEOUT_FLOOR_MS
            withTimeoutOrNull(timeoutMs) {
                recognise(decoded)
            } ?: TranscriptionOutcome.Failure(TranscriptionError.Timeout)
        } finally {
            decoded.file.delete()
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private suspend fun recognise(decoded: PcmDecoder.DecodedPcm): TranscriptionOutcome =
        // SpeechRecognizer is bound to the thread that creates it and must be
        // created, started and destroyed on a looper thread.
        withContext(mainDispatcher) {
            val descriptor = runCatching {
                ParcelFileDescriptor.open(decoded.file, ParcelFileDescriptor.MODE_READ_ONLY)
            }.getOrNull() ?: return@withContext TranscriptionOutcome.Failure(
                TranscriptionError.DecodeFailed,
            )

            val recognizer = runCatching {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            }.getOrNull() ?: run {
                descriptor.close()
                return@withContext TranscriptionOutcome.Failure(TranscriptionError.Unavailable)
            }

            try {
                suspendCancellableCoroutine { continuation ->
                    val settled = AtomicBoolean(false)
                    var lastPartial: String? = null

                    fun finish(outcome: TranscriptionOutcome) {
                        if (settled.compareAndSet(false, true) && continuation.isActive) {
                            continuation.resume(outcome)
                        }
                    }

                    recognizer.setRecognitionListener(object : RecognitionListener {
                        override fun onReadyForSpeech(params: Bundle?) = Unit
                        override fun onBeginningOfSpeech() = Unit
                        override fun onRmsChanged(rmsdB: Float) = Unit
                        override fun onBufferReceived(buffer: ByteArray?) = Unit
                        override fun onEndOfSpeech() = Unit

                        override fun onError(error: Int) {
                            // A partial result plus "no match" is still a usable
                            // transcript; only report failure when there is
                            // nothing at all to show.
                            val salvaged = lastPartial?.takeIf { it.isNotBlank() }
                            if (salvaged != null) {
                                finish(TranscriptionOutcome.Success(salvaged))
                            } else {
                                finish(TranscriptionOutcome.Failure(mapError(error)))
                            }
                        }

                        override fun onResults(results: Bundle?) {
                            val text = results.bestResult() ?: lastPartial
                            if (text.isNullOrBlank()) {
                                finish(
                                    TranscriptionOutcome.Failure(
                                        TranscriptionError.NoSpeechDetected,
                                    ),
                                )
                            } else {
                                finish(TranscriptionOutcome.Success(text.trim()))
                            }
                        }

                        override fun onPartialResults(partialResults: Bundle?) {
                            partialResults.bestResult()
                                ?.takeIf { it.isNotBlank() }
                                ?.let { lastPartial = it }
                        }

                        override fun onEvent(eventType: Int, params: Bundle?) = Unit
                    })

                    continuation.invokeOnCancellation {
                        runCatching { recognizer.cancel() }
                    }

                    val intent = buildIntent(descriptor, decoded)
                    runCatching { recognizer.startListening(intent) }
                        .onFailure { error ->
                            Log.e(TAG, "startListening failed", error)
                            finish(
                                TranscriptionOutcome.Failure(TranscriptionError.RecognizerError),
                            )
                        }
                }
            } finally {
                runCatching { recognizer.destroy() }
                runCatching { descriptor.close() }
            }
        }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun buildIntent(
        descriptor: ParcelFileDescriptor,
        decoded: PcmDecoder.DecodedPcm,
    ): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(
            RecognizerIntent.EXTRA_LANGUAGE_MODEL,
            RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
        )
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)

        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, descriptor)
        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, decoded.sampleRateHz)
        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, decoded.channelCount)
    }

    private fun Bundle?.bestResult(): String? = this
        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
        ?.firstOrNull { it.isNotBlank() }

    private fun mapError(error: Int): TranscriptionError = when (error) {
        SpeechRecognizer.ERROR_NO_MATCH,
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
        -> TranscriptionError.NoSpeechDetected

        SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
        SpeechRecognizer.ERROR_CLIENT,
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS,
        -> TranscriptionError.RecognizerError

        SpeechRecognizer.ERROR_NETWORK,
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
        -> TranscriptionError.Unavailable

        else -> TranscriptionError.RecognizerError
    }

    /** Drops any leftover PCM from a cancelled or crashed transcription. */
    fun clearScratch() = files.clearTranscodeCache()

    private companion object {
        const val TAG = "SpeechTranscriber"
        const val TIMEOUT_MULTIPLIER = 3
        const val TIMEOUT_FLOOR_MS = 20_000L
    }
}
