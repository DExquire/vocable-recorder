package com.vocable.recorder.data.recorder

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.vocable.recorder.domain.model.RecorderEffectEvent
import com.vocable.recorder.domain.model.RecorderSnapshot
import com.vocable.recorder.domain.repository.AudioCaptureEngine
import com.vocable.recorder.domain.repository.RecordingController
import com.vocable.recorder.service.RecordingService
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * UI-facing recorder API.
 *
 * Commands are sent to [RecordingService] as intents rather than called on the
 * engine directly. The service is what makes the capture legal while the app is
 * backgrounded (a `microphone` foreground service must already be running before
 * the mic is read on Android 14), and routing every command through it means
 * the notification buttons and the in-app controls take exactly the same path.
 *
 * State flows straight from the engine, which outlives every screen, so a
 * capture started before a configuration change is still there afterwards.
 */
@Singleton
class ServiceRecordingController @Inject constructor(
    @ApplicationContext private val context: Context,
    engine: AudioCaptureEngine,
) : RecordingController {

    override val snapshot: StateFlow<RecorderSnapshot> = engine.snapshot
    override val events: SharedFlow<RecorderEffectEvent> = engine.events

    override fun start(maxDurationMs: Long?) {
        send(RecordingService.startIntent(context, maxDurationMs))
    }

    override fun pause() = send(RecordingService.commandIntent(context, RecordingService.ACTION_PAUSE))

    override fun resume() = send(RecordingService.commandIntent(context, RecordingService.ACTION_RESUME))

    override fun stop() = send(RecordingService.commandIntent(context, RecordingService.ACTION_STOP))

    override fun cancel() = send(RecordingService.commandIntent(context, RecordingService.ACTION_CANCEL))

    private fun send(intent: Intent) {
        // startForegroundService for every command: the service always calls
        // startForeground() in onStartCommand, so the 5-second contract holds
        // whether it was already running or not.
        ContextCompat.startForegroundService(context, intent)
    }
}
