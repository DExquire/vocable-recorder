package com.vocable.recorder.domain.repository

/**
 * A stable, app-scoped random id created on first launch.
 *
 * Used only as the unit of randomisation for experiments. It is not an advertising
 * id, is not tied to the hardware, is excluded from cloud backup (so a restore
 * does not silently rebucket the user), and dies with an uninstall.
 */
interface InstallIdProvider {
    /** Reads (and on first call creates) the id. */
    suspend fun get(): String

    /** Non-blocking read of the in-memory cache, or null before it is warm. */
    fun peek(): String?
}
