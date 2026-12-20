package com.vocable.recorder.data.recorder

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.util.Log
import com.vocable.recorder.core.Clock
import com.vocable.recorder.core.WaveformSampler
import com.vocable.recorder.data.recordings.RecordingFiles
import com.vocable.recorder.di.ApplicationScope
import com.vocable.recorder.di.IoDispatcher
import com.vocable.recorder.domain.analytics.Analytics
import com.vocable.recorder.domain.analytics.AnalyticsEvent
import com.vocable.recorder.domain.model.RecorderEffectEvent
import com.vocable.recorder.domain.model.RecorderPhase
import com.vocable.recorder.domain.model.RecorderSnapshot
import com.vocable.recorder.domain.recorder.RecorderAction
import com.vocable.recorder.domain.recorder.RecorderInput
import com.vocable.recorder.domain.recorder.RecorderMachineState
import com.vocable.recorder.domain.recorder.RecorderStateMachine
import com.vocable.recorder.domain.repository.AudioCaptureEngine
import com.vocable.recorder.domain.repository.RecordingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.sqrt
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The only class in the app that touches [MediaRecorder].
 *
 * Structure: every input is funnelled through [RecorderStateMachine], which is
 * pure, and this class does nothing but execute the actions the machine asks
 * for. All of the "can I pause from here, and what happens if focus comes back
 * while the user had paused manually" logic therefore lives in a class with no
 * Android dependencies and a full unit-test suite, and the part that needs a
 * device is reduced to straight-line encoder calls.
 *
 * Serialisation: [submit] holds a mutex for the whole reduce-and-perform cycle,
 * so the UI thread, the audio-focus callback, the notification actions and the
 * duration watchdog cannot interleave encoder calls.
 *
 * Why `MediaRecorder` and not `AudioRecord`: hardware AAC encoding, container
 * muxing, and `pause()`/`resume()` that produce a single gapless file, all for
 * free. `AudioRecord` would only be worth it for live PCM access, and the
 * amplitude readings needed for the waveform are available from
 * [MediaRecorder.getMaxAmplitude] without it.
 */
@Singleton
class MediaRecorderCaptureEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val files: RecordingFiles,
    private val recordings: RecordingsRepository,
    private val focusController: AudioFocusController,
    private val clock: Clock,
    private val analytics: Analytics,
    @ApplicationScope private val scope: CoroutineScope,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : AudioCaptureEngine {

    private val _snapshot = MutableStateFlow(RecorderSnapshot())
    override val snapshot: StateFlow<RecorderSnapshot> = _snapshot.asStateFlow()

    private val _events = MutableSharedFlow<RecorderEffectEvent>(
        replay = 0,
        extraBufferCapacity = 8,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    override val events: SharedFlow<RecorderEffectEvent> = _events.asSharedFlow()

    private val mutex = Mutex()

    private var machineState = RecorderMachineState()
    private var recorder: MediaRecorder? = null
    private var captureFile: File? = null

    /** Milliseconds completed in previous (pre-pause) segments. */
    private var accumulatedMs: Long = 0L

    /** Monotonic timestamp the current segment started at, or null when paused. */
    private var segmentStartMs: Long? = null

    private var tickerJob: Job? = null
    /** Rolling window shown live; bounded so a long capture cannot grow it. */
    private val amplitudes = ArrayDeque<Float>(WAVEFORM_CAPACITY)

    /**
     * Every sample of the current capture, downsampled to a fixed-size envelope
     * when the recording is saved. At one sample per 60ms a two-hour capture is
     * 120k floats, which is acceptable; the alternative - bucketing live - would
     * need the final duration up front.
     */
    private val envelopeSamples = ArrayList<Float>(ENVELOPE_INITIAL_CAPACITY)

    private var smoothedAmplitude: Float = 0f

    override suspend fun submit(input: RecorderInput) {
        mutex.withLock {
            val transition = RecorderStateMachine.reduce(machineState, input)
            machineState = transition.state
            for (action in transition.actions) {
                perform(action)
            }
            publishSnapshot()
        }
    }

    private suspend fun perform(action: RecorderAction) {
        when (action) {
            is RecorderAction.AcquireAudioFocus -> acquireFocus()
            is RecorderAction.ReleaseAudioFocus -> focusController.abandon()
            is RecorderAction.BeginCapture -> beginCapture(action.maxDurationMs)
            RecorderAction.PauseCapture -> pauseCapture()
            RecorderAction.ResumeCapture -> resumeCapture()
            is RecorderAction.EndCapture -> endCapture(save = action.save)
            is RecorderAction.NotifyDurationLimitReached -> {
                analytics.track(
                    AnalyticsEvent.LimitReached(
                        limit = "recording_duration_ms",
                        value = action.limitMs,
                    ),
                )
                _events.tryEmit(RecorderEffectEvent.DurationLimitReached(action.limitMs))
            }
            is RecorderAction.NotifyFailure -> {
                analytics.track(AnalyticsEvent.RecordingDiscarded(action.reason))
                _events.tryEmit(RecorderEffectEvent.Failed(action.reason))
            }
        }
    }

    private fun acquireFocus() {
        val granted = focusController.acquire { change ->
            val mapped = when (change) {
                AudioFocusChange.LostTransient -> RecorderInput.FocusLostTransient
                AudioFocusChange.LostPermanent -> RecorderInput.FocusLostPermanent
                AudioFocusChange.Gained -> RecorderInput.FocusRegained
            }
            // Re-enters submit() from the focus callback thread. Safe: the
            // launch does not await the mutex inline.
            scope.launch { submit(mapped) }
        }
        if (!granted) {
            Log.w(TAG, "Audio focus not granted; capturing anyway")
        }
    }

    private suspend fun beginCapture(maxDurationMs: Long?) {
        val id = UUID.randomUUID().toString()
        val target = files.createCaptureFile(id)
        val created = withContext(ioDispatcher) {
            runCatching {
                @Suppress("DEPRECATION")
                val instance = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    MediaRecorder(context)
                } else {
                    MediaRecorder()
                }
                instance.apply {
                    setAudioSource(MediaRecorder.AudioSource.MIC)
                    setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                    setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                    setAudioChannels(CHANNELS)
                    setAudioSamplingRate(SAMPLE_RATE_HZ)
                    setAudioEncodingBitRate(BIT_RATE)
                    setOutputFile(target.absolutePath)
                    setOnErrorListener { _, what, extra ->
                        scope.launch {
                            submit(RecorderInput.Failure("MediaRecorder error $what/$extra"))
                        }
                    }
                    prepare()
                    start()
                }
            }
        }

        created.onFailure { error ->
            Log.e(TAG, "Could not start capture", error)
            target.delete()
            machineState = RecorderMachineState()
            focusController.abandon()
            _events.tryEmit(RecorderEffectEvent.Failed(error.message ?: "Could not start recording"))
            return
        }

        recorder = created.getOrNull()
        captureFile = target
        accumulatedMs = 0L
        segmentStartMs = clock.elapsedRealtimeMs()
        amplitudes.clear()
        envelopeSamples.clear()
        smoothedAmplitude = 0f
        analytics.track(AnalyticsEvent.RecordingStarted)
        startTicker(maxDurationMs)
    }

    private fun pauseCapture() {
        accumulatedMs = currentElapsedMs()
        segmentStartMs = null
        stopTicker()
        runCatching { recorder?.pause() }
            .onFailure { Log.w(TAG, "pause() failed", it) }
    }

    private fun resumeCapture() {
        runCatching { recorder?.resume() }
            .onFailure { Log.w(TAG, "resume() failed", it) }
        segmentStartMs = clock.elapsedRealtimeMs()
        startTicker(machineState.maxDurationMs)
    }

    private suspend fun endCapture(save: Boolean) {
        val elapsed = currentElapsedMs()
        stopTicker()
        val instance = recorder
        val file = captureFile
        recorder = null
        captureFile = null
        segmentStartMs = null
        accumulatedMs = 0L

        val stopped = withContext(ioDispatcher) {
            runCatching {
                instance?.apply {
                    setOnErrorListener(null)
                    stop()
                }
            }.also {
                runCatching { instance?.release() }
            }
        }

        // stop() throws when the capture was too short to produce a valid
        // container. The output is unusable in that case, so it is discarded
        // rather than added to the library as a zero-byte row.
        val usableFile = if (stopped.isSuccess) {
            file?.takeIf { it.exists() && it.length() > 0L }
        } else {
            Log.w(TAG, "stop() failed; discarding capture", stopped.exceptionOrNull())
            null
        }

        if (!save || usableFile == null) {
            withContext(ioDispatcher) { file?.delete() }
            if (save) {
                _events.tryEmit(RecorderEffectEvent.Failed("Recording was too short to save"))
            }
            clearSamples()
            return
        }

        val envelope = WaveformSampler.downsample(envelopeSamples)
        val recording = recordings.add(
            filePath = usableFile.absolutePath,
            durationMs = elapsed,
            waveform = envelope,
        )
        analytics.track(AnalyticsEvent.RecordingCompleted(elapsed))
        _events.tryEmit(RecorderEffectEvent.Saved(recording))
        clearSamples()
    }

    private fun clearSamples() {
        amplitudes.clear()
        envelopeSamples.clear()
        smoothedAmplitude = 0f
    }

    // ---- ticker ---------------------------------------------------------

    /**
     * Samples the level and republishes the snapshot every [TICK_INTERVAL_MS].
     *
     * Two things here are load-bearing:
     *  - Each tick takes the same mutex as [submit], because the amplitude deque
     *    and the machine state are read and written from both, and an
     *    unsynchronised `toList()` against a concurrent `clear()` is a
     *    ConcurrentModificationException waiting for a user to find.
     *  - Reaching the cap dispatches [RecorderInput.DurationLimitReached] on a
     *    *new* coroutine rather than calling `submit` inline. Handling that input
     *    ends with `stopTicker()`, which cancels this job - if it were the job
     *    running the handler, the `withContext` inside `endCapture` would be
     *    cancelled mid-way and the recording would never be saved.
     */
    private fun startTicker(maxDurationMs: Long?) {
        stopTicker()
        tickerJob = scope.launch {
            while (isActive) {
                val reachedLimit = mutex.withLock {
                    if (!machineState.phase.isActive) {
                        false
                    } else {
                        sampleAmplitude()
                        publishSnapshot()
                        maxDurationMs != null && currentElapsedMs() >= maxDurationMs
                    }
                }
                if (reachedLimit) {
                    scope.launch { submit(RecorderInput.DurationLimitReached) }
                    return@launch
                }
                delay(TICK_INTERVAL_MS)
            }
        }
    }

    private fun stopTicker() {
        tickerJob?.cancel()
        tickerJob = null
    }

    /**
     * Reads the peak since the previous call and turns it into a bar height.
     *
     * `maxAmplitude` is a linear 0..32767 peak, and linear peaks look terrible:
     * speech sits in the bottom tenth of the range and the waveform is a flat
     * line with occasional spikes. A square root gives the quiet parts visible
     * height without clipping the loud ones, and a one-pole filter stops the
     * bars from strobing between frames.
     */
    private fun sampleAmplitude() {
        val peak = runCatching { recorder?.maxAmplitude ?: 0 }.getOrDefault(0)
        val normalised = (peak.toFloat() / MAX_AMPLITUDE).coerceIn(0f, 1f)
        val shaped = sqrt(normalised)
        smoothedAmplitude = smoothedAmplitude * (1f - SMOOTHING) + shaped * SMOOTHING
        val value = smoothedAmplitude.coerceIn(0f, 1f)
        if (amplitudes.size >= WAVEFORM_CAPACITY) amplitudes.removeFirst()
        amplitudes.addLast(value)
        envelopeSamples.add(value)
    }

    private fun currentElapsedMs(): Long {
        val started = segmentStartMs ?: return accumulatedMs
        return accumulatedMs + (clock.elapsedRealtimeMs() - started).coerceAtLeast(0L)
    }

    /** Must be called with the mutex held. */
    private fun publishSnapshot() {
        val phase = machineState.phase
        val elapsed = when (phase) {
            RecorderPhase.Idle -> 0L
            else -> currentElapsedMs()
        }
        _snapshot.value = RecorderSnapshot(
            phase = phase,
            elapsedMs = elapsed,
            amplitudes = if (phase == RecorderPhase.Idle) emptyList() else amplitudes.toList(),
            maxDurationMs = machineState.maxDurationMs,
        )
    }

    private companion object {
        const val TAG = "CaptureEngine"
        const val SAMPLE_RATE_HZ = 44_100
        const val BIT_RATE = 128_000
        const val CHANNELS = 1
        const val TICK_INTERVAL_MS = 60L
        const val WAVEFORM_CAPACITY = 180
        const val ENVELOPE_INITIAL_CAPACITY = 1_024
        const val MAX_AMPLITUDE = 32_767f
        const val SMOOTHING = 0.45f
    }
}
