package com.vocable.recorder.data.transcription

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.util.Log
import com.vocable.recorder.data.recordings.RecordingFiles
import com.vocable.recorder.di.IoDispatcher
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * Decodes a recorded m4a into raw little-endian 16-bit PCM.
 *
 * Needed because [android.speech.SpeechRecognizer] can be pointed at a file
 * descriptor, but only at one carrying raw PCM - it will not demux a container.
 * So the AAC stream is run through [MediaCodec] and the decoded samples are
 * written to a scratch file in the cache directory.
 *
 * The decode is done to a file rather than a pipe deliberately: a pipe has a
 * 64 KB kernel buffer, so a writer that gets ahead of the recogniser blocks, and
 * a recogniser that stops reading early deadlocks the writer. A scratch file has
 * neither failure mode and the recordings in question are at most a few MB.
 */
@Singleton
class PcmDecoder @Inject constructor(
    private val files: RecordingFiles,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) {

    data class DecodedPcm(
        val file: File,
        val sampleRateHz: Int,
        val channelCount: Int,
    )

    suspend fun decode(source: File): DecodedPcm? = withContext(ioDispatcher) {
        if (!source.exists() || source.length() == 0L) return@withContext null

        val target = File(files.transcodeDir, source.nameWithoutExtension + ".pcm")
        target.delete()

        var extractor: MediaExtractor? = null
        var codec: MediaCodec? = null

        try {
            // Non-null locals rather than the nullable fields above: the fields
            // exist only so `finally` can release whatever was created.
            val mediaExtractor = MediaExtractor().apply { setDataSource(source.absolutePath) }
            extractor = mediaExtractor

            val trackIndex = (0 until mediaExtractor.trackCount).firstOrNull { index ->
                mediaExtractor.getTrackFormat(index)
                    .getString(MediaFormat.KEY_MIME)
                    ?.startsWith("audio/") == true
            } ?: run {
                Log.w(TAG, "No audio track in ${source.name}")
                return@withContext null
            }

            val inputFormat = mediaExtractor.getTrackFormat(trackIndex)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME) ?: return@withContext null
            mediaExtractor.selectTrack(trackIndex)

            var sampleRate = inputFormat.optInt(MediaFormat.KEY_SAMPLE_RATE, DEFAULT_SAMPLE_RATE)
            var channelCount = inputFormat.optInt(MediaFormat.KEY_CHANNEL_COUNT, 1)

            // Ask for 16-bit output explicitly. Every AAC decoder supports it,
            // but some report ENCODING_PCM_FLOAT when left to choose.
            inputFormat.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)

            val decoder = MediaCodec.createDecoderByType(mime).apply {
                configure(inputFormat, null, null, 0)
                start()
            }
            codec = decoder

            val bufferInfo = MediaCodec.BufferInfo()
            var sawInputEos = false
            var sawOutputEos = false

            target.outputStream().buffered(BUFFER_BYTES).use { output ->
                while (!sawOutputEos) {
                    if (!sawInputEos) {
                        val inputIndex = decoder.dequeueInputBuffer(TIMEOUT_US)
                        if (inputIndex >= 0) {
                            val inputBuffer = decoder.getInputBuffer(inputIndex)
                            if (inputBuffer == null) {
                                decoder.queueInputBuffer(inputIndex, 0, 0, 0, 0)
                            } else {
                                val size = mediaExtractor.readSampleData(inputBuffer, 0)
                                if (size < 0) {
                                    decoder.queueInputBuffer(
                                        inputIndex,
                                        0,
                                        0,
                                        0,
                                        MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                                    )
                                    sawInputEos = true
                                } else {
                                    decoder.queueInputBuffer(
                                        inputIndex,
                                        0,
                                        size,
                                        mediaExtractor.sampleTime,
                                        0,
                                    )
                                    mediaExtractor.advance()
                                }
                            }
                        }
                    }

                    val outputIndex = decoder.dequeueOutputBuffer(bufferInfo, TIMEOUT_US)
                    when {
                        outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val outputFormat = decoder.outputFormat
                            sampleRate = outputFormat.optInt(MediaFormat.KEY_SAMPLE_RATE, sampleRate)
                            channelCount =
                                outputFormat.optInt(MediaFormat.KEY_CHANNEL_COUNT, channelCount)
                            val encoding = outputFormat.optInt(
                                MediaFormat.KEY_PCM_ENCODING,
                                AudioFormat.ENCODING_PCM_16BIT,
                            )
                            if (encoding != AudioFormat.ENCODING_PCM_16BIT) {
                                Log.w(TAG, "Decoder produced encoding $encoding, expected 16-bit")
                                return@withContext null
                            }
                        }

                        outputIndex >= 0 -> {
                            val outputBuffer = decoder.getOutputBuffer(outputIndex)
                            if (outputBuffer != null && bufferInfo.size > 0) {
                                val chunk = ByteArray(bufferInfo.size)
                                outputBuffer.position(bufferInfo.offset)
                                outputBuffer.limit(bufferInfo.offset + bufferInfo.size)
                                outputBuffer.get(chunk)
                                output.write(chunk)
                            }
                            decoder.releaseOutputBuffer(outputIndex, false)
                            if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                                sawOutputEos = true
                            }
                        }

                        // INFO_TRY_AGAIN_LATER and the deprecated
                        // INFO_OUTPUT_BUFFERS_CHANGED both mean "nothing yet".
                        else -> Unit
                    }
                }
            }

            if (target.length() == 0L) {
                Log.w(TAG, "Decode produced no samples for ${source.name}")
                target.delete()
                return@withContext null
            }

            DecodedPcm(file = target, sampleRateHz = sampleRate, channelCount = channelCount)
        } catch (error: Exception) {
            Log.e(TAG, "Decode failed for ${source.name}", error)
            target.delete()
            null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor?.release() }
        }
    }

    /** `MediaFormat.getInteger` throws when the key is absent on older levels. */
    private fun MediaFormat.optInt(key: String, fallback: Int): Int =
        runCatching { if (containsKey(key)) getInteger(key) else fallback }.getOrDefault(fallback)

    private companion object {
        const val TAG = "PcmDecoder"
        const val TIMEOUT_US = 10_000L
        const val BUFFER_BYTES = 64 * 1024
        const val DEFAULT_SAMPLE_RATE = 44_100
    }
}
