package com.vocable.recorder.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.vocable.recorder.MainActivity
import com.vocable.recorder.R
import com.vocable.recorder.core.DurationFormat
import com.vocable.recorder.domain.model.RecorderPhase
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Builds the ongoing-capture notification.
 *
 * It is the user's only handle on a recording once the app is in the background,
 * so it carries working Pause/Resume and Stop actions rather than just a label,
 * and tapping the body returns to the app instead of launching a fresh task.
 */
@Singleton
class RecordingNotifications @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    private val notificationManager: NotificationManager? =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager

    fun ensureChannel() {
        val manager = notificationManager ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.notification_channel_recording),
            // Low: the capture is already visible; it should not buzz or peek.
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = context.getString(R.string.notification_channel_recording_description)
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
        }
        manager.createNotificationChannel(channel)
    }

    fun build(phase: RecorderPhase, elapsedMs: Long): Notification {
        val paused = phase is RecorderPhase.Paused
        val title = context.getString(
            if (paused) R.string.notification_paused_title else R.string.notification_recording_title,
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_mic)
            .setContentTitle(title)
            .setContentText(DurationFormat.clock(elapsedMs))
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(contentIntent())

        if (paused) {
            builder.addAction(
                R.drawable.ic_stat_mic,
                context.getString(R.string.notification_action_resume),
                serviceIntent(RecordingService.ACTION_RESUME, REQUEST_RESUME),
            )
        } else {
            builder.addAction(
                R.drawable.ic_stat_mic,
                context.getString(R.string.notification_action_pause),
                serviceIntent(RecordingService.ACTION_PAUSE, REQUEST_PAUSE),
            )
        }
        builder.addAction(
            R.drawable.ic_stat_mic,
            context.getString(R.string.notification_action_stop),
            serviceIntent(RecordingService.ACTION_STOP, REQUEST_STOP),
        )
        return builder.build()
    }

    fun notify(notification: Notification) {
        notificationManager?.notify(NOTIFICATION_ID, notification)
    }

    fun cancel() {
        notificationManager?.cancel(NOTIFICATION_ID)
    }

    private fun contentIntent(): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            // Reuse the existing task rather than stacking a second copy of the
            // activity on top of the one the user left.
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            REQUEST_CONTENT,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun serviceIntent(action: String, requestCode: Int): PendingIntent =
        PendingIntent.getForegroundService(
            context,
            requestCode,
            RecordingService.commandIntent(context, action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    companion object {
        const val CHANNEL_ID = "vocable_recording"
        const val NOTIFICATION_ID = 0x5A11
        private const val REQUEST_CONTENT = 1
        private const val REQUEST_PAUSE = 2
        private const val REQUEST_RESUME = 3
        private const val REQUEST_STOP = 4
    }
}
