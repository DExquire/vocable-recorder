package com.vocable.recorder.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat
import com.vocable.recorder.domain.model.RecorderPhase
import com.vocable.recorder.domain.recorder.RecorderInput
import com.vocable.recorder.domain.repository.AudioCaptureEngine
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Foreground host for the capture engine.
 *
 * The service does not record. It exists to (a) hold the `microphone` foreground
 * service type so the capture is allowed to continue when the app is not
 * visible, and (b) keep the ongoing notification in step with the engine. The
 * engine itself is an application-scoped singleton, so the UI reads capture
 * state directly from it and never has to bind.
 *
 * Lifecycle: every command arrives as an intent, `startForeground` is called
 * before anything else on every command (so the five-second contract holds
 * whether the service was already up or not), and the service stops itself when
 * the engine goes back to idle.
 */
@AndroidEntryPoint
class RecordingService : Service() {

    @Inject
    lateinit var engine: AudioCaptureEngine

    @Inject
    lateinit var notifications: RecordingNotifications

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Guards against stopping the service before the first capture begins. */
    private var seenActiveCapture = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        notifications.ensureChannel()
        observeEngine()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        promoteToForeground()

        when (val action = intent?.action) {
            ACTION_START -> {
                val max = intent.getLongExtra(EXTRA_MAX_DURATION_MS, NO_LIMIT)
                    .takeIf { it > 0L }
                submit(RecorderInput.Start(max))
            }
            ACTION_PAUSE -> submit(RecorderInput.PauseByUser)
            ACTION_RESUME -> submit(RecorderInput.ResumeByUser)
            ACTION_STOP -> submit(RecorderInput.Stop)
            ACTION_CANCEL -> submit(RecorderInput.Cancel)
            else -> {
                Log.w(TAG, "Unknown service action: $action")
                if (!engine.snapshot.value.phase.isActive) stopEverything()
            }
        }
        // Do not resurrect the service without a command: a recording that was
        // killed cannot be meaningfully resumed, and restarting into an empty
        // capture would just show a phantom notification.
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        notifications.cancel()
        super.onDestroy()
    }

    private fun submit(input: RecorderInput) {
        scope.launch { engine.submit(input) }
    }

    private fun promoteToForeground() {
        val snapshot = engine.snapshot.value
        val notification = notifications.build(snapshot.phase, snapshot.elapsedMs)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        } else {
            0
        }
        runCatching {
            ServiceCompat.startForeground(this, RecordingNotifications.NOTIFICATION_ID, notification, type)
        }.onFailure { error ->
            // Thrown on API 34+ when RECORD_AUDIO is not granted. The UI gates
            // on the permission, so this is a defensive path: abandon the
            // capture rather than leave a service in an illegal state.
            Log.e(TAG, "startForeground failed", error)
            submit(RecorderInput.Failure("Microphone permission is not granted"))
            stopEverything()
        }
    }

    private fun observeEngine() {
        scope.launch {
            engine.snapshot
                // The notification only shows whole seconds, so collapse the
                // 60ms waveform ticks: posting 16 notifications a second is a
                // measurable battery cost and gets the app rate-limited.
                .map { NotificationState(it.phase.isActive, it.phase, it.elapsedMs / 1_000L) }
                .distinctUntilChanged()
                .collect { state ->
                    if (state.isActive) {
                        seenActiveCapture = true
                        notifications.notify(
                            notifications.build(state.phase, state.elapsedSeconds * 1_000L),
                        )
                    } else if (seenActiveCapture) {
                        stopEverything()
                    }
                }
        }
    }

    private fun stopEverything() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        notifications.cancel()
        stopSelf()
    }

    private data class NotificationState(
        val isActive: Boolean,
        val phase: RecorderPhase,
        val elapsedSeconds: Long,
    )

    companion object {
        private const val TAG = "RecordingService"
        private const val NO_LIMIT = -1L

        const val ACTION_START = "com.vocable.recorder.action.START"
        const val ACTION_PAUSE = "com.vocable.recorder.action.PAUSE"
        const val ACTION_RESUME = "com.vocable.recorder.action.RESUME"
        const val ACTION_STOP = "com.vocable.recorder.action.STOP"
        const val ACTION_CANCEL = "com.vocable.recorder.action.CANCEL"

        const val EXTRA_MAX_DURATION_MS = "com.vocable.recorder.extra.MAX_DURATION_MS"

        fun startIntent(context: Context, maxDurationMs: Long?): Intent =
            Intent(context, RecordingService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_MAX_DURATION_MS, maxDurationMs ?: NO_LIMIT)
            }

        fun commandIntent(context: Context, action: String): Intent =
            Intent(context, RecordingService::class.java).apply {
                this.action = action
            }
    }
}
