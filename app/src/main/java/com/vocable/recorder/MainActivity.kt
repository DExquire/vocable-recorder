package com.vocable.recorder

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.vocable.recorder.domain.repository.EntitlementRepository
import com.vocable.recorder.ui.navigation.VocableNavHost
import com.vocable.recorder.ui.theme.VocableTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var entitlementRepository: EntitlementRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            VocableTheme {
                VocableNavHost()
            }
        }

        // Re-query Play on every foreground entry. The user can subscribe,
        // cancel or get refunded in the Play Store app while Vocable is sitting
        // in the background, and entitlement is only ever as current as the last
        // query. The repeatOnLifecycle body runs once per STARTED transition.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                entitlementRepository.refresh()
            }
        }
    }
}
