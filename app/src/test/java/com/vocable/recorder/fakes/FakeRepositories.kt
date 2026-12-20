package com.vocable.recorder.fakes

import android.app.Activity
import com.vocable.recorder.domain.model.BillingConnectionState
import com.vocable.recorder.domain.model.Entitlement
import com.vocable.recorder.domain.model.EntitlementSource
import com.vocable.recorder.domain.model.PlaybackSnapshot
import com.vocable.recorder.domain.model.PurchaseRecord
import com.vocable.recorder.domain.model.RecorderEffectEvent
import com.vocable.recorder.domain.model.RecorderSnapshot
import com.vocable.recorder.domain.model.Recording
import com.vocable.recorder.domain.model.SubscriptionProduct
import com.vocable.recorder.domain.model.TranscriptionOutcome
import com.vocable.recorder.domain.repository.AudioPlayer
import com.vocable.recorder.domain.repository.BillingPurchaseEvent
import com.vocable.recorder.domain.repository.BillingRepository
import com.vocable.recorder.domain.repository.EntitlementRepository
import com.vocable.recorder.domain.repository.InstallIdProvider
import com.vocable.recorder.domain.repository.RecordingController
import com.vocable.recorder.domain.repository.RecordingsRepository
import com.vocable.recorder.domain.repository.SpeechTranscriber
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

class FakeRecordingsRepository(
    initial: List<Recording> = emptyList(),
) : RecordingsRepository {

    private val _recordings = MutableStateFlow(initial)
    override val recordings: StateFlow<List<Recording>> = _recordings.asStateFlow()

    var loadCalls: Int = 0
        private set
    val deleted: MutableList<String> = mutableListOf()
    val renamed: MutableList<Pair<String, String>> = mutableListOf()
    val transcripts: MutableMap<String, String> = mutableMapOf()

    override suspend fun load() {
        loadCalls++
    }

    override suspend fun add(
        filePath: String,
        durationMs: Long,
        title: String?,
        waveform: List<Float>,
    ): Recording {
        val recording = Recording(
            id = "id-${_recordings.value.size + 1}",
            title = title ?: "Recording ${_recordings.value.size + 1}",
            filePath = filePath,
            createdAtEpochMs = 0L,
            durationMs = durationMs,
            sizeBytes = 0L,
            waveform = waveform,
        )
        _recordings.value = listOf(recording) + _recordings.value
        return recording
    }

    override suspend fun rename(id: String, title: String) {
        renamed.add(id to title)
        _recordings.value = _recordings.value.map {
            if (it.id == id) it.copy(title = title) else it
        }
    }

    override suspend fun delete(id: String) {
        deleted.add(id)
        _recordings.value = _recordings.value.filterNot { it.id == id }
    }

    override suspend fun updateTranscript(id: String, transcript: String) {
        transcripts[id] = transcript
        _recordings.value = _recordings.value.map {
            if (it.id == id) it.copy(transcript = transcript) else it
        }
    }

    override fun find(id: String): Recording? = _recordings.value.firstOrNull { it.id == id }

    fun setRecordings(recordings: List<Recording>) {
        _recordings.value = recordings
    }
}

class FakeEntitlementRepository(isPro: Boolean = false) : EntitlementRepository {

    private val _entitlement = MutableStateFlow(
        if (isPro) {
            Entitlement(isPro = true, source = EntitlementSource.PlaySubscription)
        } else {
            Entitlement.Free
        },
    )
    override val entitlement: StateFlow<Entitlement> = _entitlement.asStateFlow()

    private val _isPro = MutableStateFlow(isPro)
    override val isPro: StateFlow<Boolean> = _isPro.asStateFlow()

    var refreshCalls: Int = 0
        private set

    override suspend fun refresh() {
        refreshCalls++
    }

    fun setPro(value: Boolean) {
        _isPro.value = value
        _entitlement.value = if (value) {
            Entitlement(isPro = true, source = EntitlementSource.PlaySubscription)
        } else {
            Entitlement.Free
        }
    }
}

class FakeBillingRepository : BillingRepository {

    private val _connectionState =
        MutableStateFlow<BillingConnectionState>(BillingConnectionState.Connected)
    override val connectionState: StateFlow<BillingConnectionState> = _connectionState.asStateFlow()

    private val _products = MutableStateFlow<List<SubscriptionProduct>>(emptyList())
    override val products: StateFlow<List<SubscriptionProduct>> = _products.asStateFlow()

    private val _purchases = MutableStateFlow<List<PurchaseRecord>>(emptyList())
    override val purchases: StateFlow<List<PurchaseRecord>> = _purchases.asStateFlow()

    private val _purchaseEvents = MutableSharedFlow<BillingPurchaseEvent>(
        replay = 0,
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.SUSPEND,
    )
    override val purchaseEvents: SharedFlow<BillingPurchaseEvent> = _purchaseEvents.asSharedFlow()

    var startCalls: Int = 0
        private set
    var refreshCalls: Int = 0
        private set
    var refreshResult: Boolean = true
    val launched: MutableList<SubscriptionProduct> = mutableListOf()

    override fun start() {
        startCalls++
    }

    override suspend fun refreshPurchases(): Boolean {
        refreshCalls++
        return refreshResult
    }

    override fun launchPurchaseFlow(activity: Activity, product: SubscriptionProduct) {
        launched.add(product)
    }

    fun setProducts(products: List<SubscriptionProduct>) {
        _products.value = products
    }

    fun setPurchases(purchases: List<PurchaseRecord>) {
        _purchases.value = purchases
    }

    fun setConnectionState(state: BillingConnectionState) {
        _connectionState.value = state
    }

    suspend fun emit(event: BillingPurchaseEvent) {
        _purchaseEvents.emit(event)
    }
}

class FakeRecordingController : RecordingController {

    private val _snapshot = MutableStateFlow(RecorderSnapshot())
    override val snapshot: StateFlow<RecorderSnapshot> = _snapshot.asStateFlow()

    private val _events = MutableSharedFlow<RecorderEffectEvent>(
        replay = 0,
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.SUSPEND,
    )
    override val events: SharedFlow<RecorderEffectEvent> = _events.asSharedFlow()

    val startCalls: MutableList<Long?> = mutableListOf()
    var pauseCalls: Int = 0
        private set
    var resumeCalls: Int = 0
        private set
    var stopCalls: Int = 0
        private set
    var cancelCalls: Int = 0
        private set

    override fun start(maxDurationMs: Long?) {
        startCalls.add(maxDurationMs)
    }

    override fun pause() {
        pauseCalls++
    }

    override fun resume() {
        resumeCalls++
    }

    override fun stop() {
        stopCalls++
    }

    override fun cancel() {
        cancelCalls++
    }

    fun setSnapshot(snapshot: RecorderSnapshot) {
        _snapshot.value = snapshot
    }

    suspend fun emit(event: RecorderEffectEvent) {
        _events.emit(event)
    }
}

class FakeAudioPlayer : AudioPlayer {

    private val _snapshot = MutableStateFlow(PlaybackSnapshot())
    override val snapshot: StateFlow<PlaybackSnapshot> = _snapshot.asStateFlow()

    val played: MutableList<String> = mutableListOf()
    var stopCalls: Int = 0
        private set
    var pauseCalls: Int = 0
        private set
    var resumeCalls: Int = 0
        private set
    val seeks: MutableList<Long> = mutableListOf()

    override fun play(recording: Recording) {
        played.add(recording.id)
        _snapshot.value = PlaybackSnapshot(
            recordingId = recording.id,
            isPlaying = true,
            positionMs = 0L,
            durationMs = recording.durationMs,
        )
    }

    override fun pause() {
        pauseCalls++
        _snapshot.value = _snapshot.value.copy(isPlaying = false)
    }

    override fun resume() {
        resumeCalls++
        _snapshot.value = _snapshot.value.copy(isPlaying = true)
    }

    override fun seekTo(positionMs: Long) {
        seeks.add(positionMs)
    }

    override fun stop() {
        stopCalls++
        _snapshot.value = PlaybackSnapshot()
    }
}

class FakeSpeechTranscriber(
    private var available: Boolean = true,
    var outcome: TranscriptionOutcome = TranscriptionOutcome.Success("hello world"),
) : SpeechTranscriber {

    val requested: MutableList<String> = mutableListOf()

    override fun isAvailable(): Boolean = available

    override suspend fun transcribe(recording: Recording): TranscriptionOutcome {
        requested.add(recording.id)
        return outcome
    }

    fun setAvailable(value: Boolean) {
        available = value
    }
}

class FakeInstallIdProvider(
    private val id: String = "install-id-fixture",
    private val warm: Boolean = true,
) : InstallIdProvider {

    var getCalls: Int = 0
        private set

    override suspend fun get(): String {
        getCalls++
        return id
    }

    override fun peek(): String? = if (warm) id else null
}
