package com.vocable.recorder.di

import com.vocable.recorder.core.Clock
import com.vocable.recorder.core.SystemClock
import com.vocable.recorder.data.config.LocalFeatureFlagProvider
import com.vocable.recorder.data.experiment.DeterministicExperimentAssigner
import com.vocable.recorder.data.install.DataStoreInstallIdProvider
import com.vocable.recorder.data.player.MediaPlayerAudioPlayer
import com.vocable.recorder.data.recorder.MediaRecorderCaptureEngine
import com.vocable.recorder.data.recorder.ServiceRecordingController
import com.vocable.recorder.data.recordings.RecordingsRepositoryImpl
import com.vocable.recorder.data.transcription.OnDeviceSpeechTranscriber
import com.vocable.recorder.domain.config.FeatureFlagProvider
import com.vocable.recorder.domain.experiment.ExperimentAssigner
import com.vocable.recorder.domain.repository.AudioCaptureEngine
import com.vocable.recorder.domain.repository.AudioPlayer
import com.vocable.recorder.domain.repository.InstallIdProvider
import com.vocable.recorder.domain.repository.RecordingController
import com.vocable.recorder.domain.repository.RecordingsRepository
import com.vocable.recorder.domain.repository.SpeechTranscriber
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * Interface -> implementation wiring for everything except billing.
 *
 * Every consumer depends on the interface in `domain`, so swapping an
 * implementation (a different recogniser, a Room-backed library, a fake clock in
 * an instrumented test) is a one-line change here.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class DataModule {

    @Binds
    abstract fun bindClock(impl: SystemClock): Clock

    @Binds
    abstract fun bindFeatureFlagProvider(impl: LocalFeatureFlagProvider): FeatureFlagProvider

    @Binds
    abstract fun bindExperimentAssigner(impl: DeterministicExperimentAssigner): ExperimentAssigner

    @Binds
    abstract fun bindInstallIdProvider(impl: DataStoreInstallIdProvider): InstallIdProvider

    @Binds
    abstract fun bindRecordingsRepository(impl: RecordingsRepositoryImpl): RecordingsRepository

    @Binds
    abstract fun bindAudioCaptureEngine(impl: MediaRecorderCaptureEngine): AudioCaptureEngine

    @Binds
    abstract fun bindRecordingController(impl: ServiceRecordingController): RecordingController

    @Binds
    abstract fun bindAudioPlayer(impl: MediaPlayerAudioPlayer): AudioPlayer

    @Binds
    abstract fun bindSpeechTranscriber(impl: OnDeviceSpeechTranscriber): SpeechTranscriber
}
