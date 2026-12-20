package com.vocable.recorder.data.player

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.util.Log
import com.vocable.recorder.data.recorder.AudioFocusChange
import com.vocable.recorder.data.recorder.AudioFocusController
import com.vocable.recorder.data.recorder.AudioFocusProfile
import com.vocable.recorder.di.ApplicationScope
import com.vocable.recorder.domain.model.PlaybackSnapshot
import com.vocable.recorder.domain.model.Recording
import com.vocable.recorder.domain.repository.AudioPlayer
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Single shared playback engine.
 *
 * One player for the whole app: starting a second recording tears the first one
 * down, which is both what users expect and the only way the list can show a
 * single "now playing" row without reconciling several players.
 *
 * `prepareAsync` rather than `prepare` even though the file is local - a
 * synchronous prepare on a large or corrupt file blocks the caller, and the
 * callback path is needed anyway to report duration.
 */
@Singleton
class MediaPlayerAudioPlayer @Inject constructor(
    @ApplicationScope private val scope: CoroutineScope,
    private val focusController: AudioFocusController,
) : AudioPlayer {

    private val _snapshot = MutableStateFlow(PlaybackSnapshot())
    override val snapshot: StateFlow<PlaybackSnapshot> = _snapshot.asStateFlow()

    private var player: MediaPlayer? = null
    private var tickerJob: Job? = null

    /** True when playback was interrupted by focus loss and should auto-resume. */
    private var resumeOnFocusGain = false

    override fun play(recording: Recording) {
        releasePlayer()
        _snapshot.value = PlaybackSnapshot(
            recordingId = recording.id,
            isPlaying = false,
            positionMs = 0L,
            durationMs = recording.durationMs,
        )

        val instance = MediaPlayer()
        player = instance
        runCatching {
            instance.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            instance.setDataSource(recording.filePath)
            instance.setOnPreparedListener { prepared ->
                _snapshot.value = _snapshot.value.copy(
                    durationMs = prepared.duration.toLong().coerceAtLeast(0L),
                )
                if (acquireFocus()) {
                    prepared.start()
                    _snapshot.value = _snapshot.value.copy(isPlaying = true)
                    startTicker()
                }
            }
            instance.setOnCompletionListener {
                stopTicker()
                focusController.abandon()
                resumeOnFocusGain = false
                _snapshot.value = _snapshot.value.copy(
                    isPlaying = false,
                    positionMs = _snapshot.value.durationMs,
                )
            }
            instance.setOnErrorListener { _, what, extra ->
                Log.w(TAG, "MediaPlayer error $what/$extra")
                releasePlayer()
                _snapshot.value = PlaybackSnapshot()
                true
            }
            instance.prepareAsync()
        }.onFailure { error ->
            Log.e(TAG, "Could not open ${recording.filePath}", error)
            releasePlayer()
            _snapshot.value = PlaybackSnapshot()
        }
    }

    override fun pause() {
        val instance = player ?: return
        runCatching { if (instance.isPlaying) instance.pause() }
        stopTicker()
        resumeOnFocusGain = false
        focusController.abandon()
        _snapshot.value = _snapshot.value.copy(isPlaying = false)
    }

    override fun resume() {
        val instance = player ?: return
        if (!acquireFocus()) return
        runCatching { instance.start() }
            .onSuccess {
                _snapshot.value = _snapshot.value.copy(isPlaying = true)
                startTicker()
            }
    }

    override fun seekTo(positionMs: Long) {
        val instance = player ?: return
        val duration = _snapshot.value.durationMs
        val clamped = positionMs.coerceIn(0L, if (duration > 0L) duration else positionMs)
        runCatching { instance.seekTo(clamped.toInt()) }
        _snapshot.value = _snapshot.value.copy(positionMs = clamped)
    }

    override fun stop() {
        releasePlayer()
        _snapshot.value = PlaybackSnapshot()
    }

    private fun acquireFocus(): Boolean =
        focusController.acquire(AudioFocusProfile.Playback) { change ->
            when (change) {
                AudioFocusChange.LostTransient -> {
                    if (_snapshot.value.isPlaying) {
                        resumeOnFocusGain = true
                        runCatching { player?.pause() }
                        stopTicker()
                        _snapshot.value = _snapshot.value.copy(isPlaying = false)
                    }
                }
                AudioFocusChange.LostPermanent -> {
                    resumeOnFocusGain = false
                    pause()
                }
                AudioFocusChange.Gained -> {
                    if (resumeOnFocusGain) {
                        resumeOnFocusGain = false
                        runCatching { player?.start() }
                            .onSuccess {
                                _snapshot.value = _snapshot.value.copy(isPlaying = true)
                                startTicker()
                            }
                    }
                }
            }
        }

    private fun startTicker() {
        stopTicker()
        tickerJob = scope.launch {
            while (isActive) {
                val instance = player ?: return@launch
                val position = runCatching { instance.currentPosition.toLong() }.getOrDefault(0L)
                _snapshot.value = _snapshot.value.copy(positionMs = position.coerceAtLeast(0L))
                delay(TICK_INTERVAL_MS)
            }
        }
    }

    private fun stopTicker() {
        tickerJob?.cancel()
        tickerJob = null
    }

    private fun releasePlayer() {
        stopTicker()
        resumeOnFocusGain = false
        val instance = player
        player = null
        runCatching {
            instance?.setOnPreparedListener(null)
            instance?.setOnCompletionListener(null)
            instance?.setOnErrorListener(null)
            instance?.reset()
            instance?.release()
        }
        focusController.abandon()
    }

    private companion object {
        const val TAG = "AudioPlayer"
        const val TICK_INTERVAL_MS = 80L
    }
}
