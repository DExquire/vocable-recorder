package com.vocable.recorder.ui.permissions

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.vocable.recorder.ui.findActivity

/**
 * Runtime permission state for recording.
 *
 * Two permissions, deliberately requested together but treated very differently:
 *
 *  - `RECORD_AUDIO` is load-bearing. Without it there is no product, so the UI
 *    blocks on it and offers a rationale.
 *  - `POST_NOTIFICATIONS` (API 33+) is not. A denied notification permission
 *    only costs the user the ongoing-capture controls; recording still works, so
 *    it is requested once alongside the microphone and then let go. Blocking the
 *    app on it would be user-hostile.
 *
 * Permission status is re-read on every `ON_RESUME` because the user can change
 * it in Settings while the app is alive, and a screen that caches "denied"
 * forever is a screen that stays broken after the user fixes it.
 */
@Immutable
data class RecordPermissionState(
    val hasRecordAudio: Boolean,
    val hasNotifications: Boolean,
    /** True when Android says an explanation is warranted before asking again. */
    val shouldShowRationale: Boolean,
    val request: () -> Unit,
)

@Composable
fun rememberRecordPermissionState(
    onRecordAudioResult: (granted: Boolean) -> Unit = {},
): RecordPermissionState {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }

    var hasRecordAudio by remember {
        mutableStateOf(context.isPermissionGranted(Manifest.permission.RECORD_AUDIO))
    }
    var hasNotifications by remember { mutableStateOf(context.hasNotificationPermission()) }
    var shouldShowRationale by remember {
        mutableStateOf(
            activity?.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO) == true,
        )
    }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        hasRecordAudio = results[Manifest.permission.RECORD_AUDIO]
            ?: context.isPermissionGranted(Manifest.permission.RECORD_AUDIO)
        hasNotifications = context.hasNotificationPermission()
        shouldShowRationale =
            activity?.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO) == true
        onRecordAudioResult(hasRecordAudio)
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasRecordAudio = context.isPermissionGranted(Manifest.permission.RECORD_AUDIO)
                hasNotifications = context.hasNotificationPermission()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    return RecordPermissionState(
        hasRecordAudio = hasRecordAudio,
        hasNotifications = hasNotifications,
        shouldShowRationale = shouldShowRationale,
        request = { launcher.launch(recordingPermissions()) },
    )
}

private fun recordingPermissions(): Array<String> = buildList {
    add(Manifest.permission.RECORD_AUDIO)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        add(Manifest.permission.POST_NOTIFICATIONS)
    }
}.toTypedArray()

private fun Context.isPermissionGranted(permission: String): Boolean =
    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

private fun Context.hasNotificationPermission(): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        isPermissionGranted(Manifest.permission.POST_NOTIFICATIONS)
    } else {
        true
    }
