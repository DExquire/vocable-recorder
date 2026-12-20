package com.vocable.recorder

import com.vocable.recorder.data.recordings.RecordingFiles
import com.vocable.recorder.di.ApplicationScope
import com.vocable.recorder.domain.config.FeatureFlagProvider
import com.vocable.recorder.domain.repository.BillingRepository
import com.vocable.recorder.domain.repository.EntitlementRepository
import com.vocable.recorder.domain.repository.InstallIdProvider
import com.vocable.recorder.domain.repository.RecordingsRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Process start-up work, in one place with constructor injection.
 *
 * Deliberately a class rather than code in [VocableApp]: field injection into an
 * Application cannot carry qualifiers cleanly, and start-up order is worth being
 * able to read and reason about.
 *
 * Ordering notes:
 *  - [BillingRepository.start] is synchronous and non-blocking; it kicks off the
 *    connection, product query and purchase restore on a background scope. No
 *    screen waits on it, because [EntitlementRepository] already answers `false`
 *    until Play says otherwise.
 *  - The install id is warmed so the paywall never has to wait a frame for it.
 *  - The flag refresh is last and its result is ignored: defaults already
 *    answered every read before this ran.
 */
@Singleton
class AppStartup @Inject constructor(
    private val billingRepository: BillingRepository,
    private val recordingsRepository: RecordingsRepository,
    private val entitlementRepository: EntitlementRepository,
    private val installIdProvider: InstallIdProvider,
    private val featureFlagProvider: FeatureFlagProvider,
    private val recordingFiles: RecordingFiles,
    @ApplicationScope private val scope: CoroutineScope,
) {

    fun run() {
        // Touching the entitlement flow starts its eager collection of purchases.
        entitlementRepository.entitlement.value

        // Connects with backoff, loads products, and restores entitlements via
        // queryPurchasesAsync - every launch, not just after a purchase.
        billingRepository.start()

        scope.launch {
            installIdProvider.get()
            recordingsRepository.load()
            // Leftover PCM from a transcription that was cancelled or crashed.
            recordingFiles.clearTranscodeCache()
            featureFlagProvider.refresh()
        }
    }
}
