package com.vocable.recorder.core

import java.util.Locale
import java.util.concurrent.TimeUnit

/** Formatting helpers shared by the UI and the recording notification. */
object DurationFormat {

    /** `m:ss` under an hour, `h:mm:ss` above it. */
    fun clock(durationMs: Long): String {
        val safe = durationMs.coerceAtLeast(0L)
        val totalSeconds = TimeUnit.MILLISECONDS.toSeconds(safe)
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, seconds)
        }
    }

    /** `0:00.0` - tenths, for the live recording timer. */
    fun clockWithTenths(durationMs: Long): String {
        val safe = durationMs.coerceAtLeast(0L)
        val totalSeconds = safe / 1000
        val tenths = (safe % 1000) / 100
        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60
        return if (minutes >= 60) {
            clock(safe)
        } else {
            String.format(Locale.US, "%d:%02d.%d", minutes, seconds, tenths)
        }
    }

    /** `1.4 MB`, `812 KB`. Decimal units, matching what the OS shows. */
    fun fileSize(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe < 1_000L -> "$safe B"
            safe < 1_000_000L -> String.format(Locale.US, "%d KB", safe / 1_000L)
            safe < 1_000_000_000L -> String.format(Locale.US, "%.1f MB", safe / 1_000_000.0)
            else -> String.format(Locale.US, "%.2f GB", safe / 1_000_000_000.0)
        }
    }
}
