package com.vocable.recorder.data.install

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.vocable.recorder.di.IoDispatcher
import com.vocable.recorder.domain.repository.InstallIdProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private val Context.installDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "vocable_install",
)

/**
 * Creates one random UUID on first launch and never changes it.
 *
 * Writes go through a mutex so two concurrent first-launch callers cannot
 * generate two ids and race to persist them - which would be invisible in
 * testing and would quietly split a user across both A/B arms.
 */
@Singleton
class DataStoreInstallIdProvider @Inject constructor(
    @ApplicationContext private val context: Context,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : InstallIdProvider {

    private val cached = AtomicReference<String?>(null)
    private val mutex = Mutex()

    override fun peek(): String? = cached.get()

    override suspend fun get(): String {
        cached.get()?.let { return it }
        return mutex.withLock {
            cached.get() ?: withContext(ioDispatcher) {
                val existing = context.installDataStore.data.first()[KEY_INSTALL_ID]
                val id = existing ?: UUID.randomUUID().toString().also { generated ->
                    context.installDataStore.edit { prefs -> prefs[KEY_INSTALL_ID] = generated }
                }
                cached.set(id)
                id
            }
        }
    }

    private companion object {
        val KEY_INSTALL_ID: Preferences.Key<String> = stringPreferencesKey("install_id")
    }
}
