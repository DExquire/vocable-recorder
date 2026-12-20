package com.vocable.recorder.core

/**
 * Injected clock. Two separate readings on purpose:
 *  - [nowEpochMs] is wall time, for "when was this recorded".
 *  - [elapsedRealtimeMs] is monotonic, for measuring capture duration. Using
 *    wall time there means a clock change or an NTP correction mid-recording
 *    produces a negative duration.
 */
interface Clock {
    fun nowEpochMs(): Long
    fun elapsedRealtimeMs(): Long
}
