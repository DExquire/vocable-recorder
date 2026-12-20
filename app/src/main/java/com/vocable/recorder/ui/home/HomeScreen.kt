package com.vocable.recorder.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vocable.recorder.domain.model.Recording
import com.vocable.recorder.ui.components.EmptyLibraryState
import com.vocable.recorder.ui.components.InfoBanner
import com.vocable.recorder.ui.components.ProPill
import com.vocable.recorder.ui.components.SectionHeader
import com.vocable.recorder.ui.components.UpgradePill
import com.vocable.recorder.ui.permissions.rememberRecordPermissionState
import com.vocable.recorder.ui.theme.spacing
import androidx.compose.runtime.LaunchedEffect

/**
 * Home: the recorder and the library.
 *
 * The route composable is the only place that knows about navigation,
 * clipboards and snackbars; [HomeScreen] itself takes state and lambdas, so it
 * can be previewed and (if it earns it) screenshot-tested without Hilt.
 */
@Composable
fun HomeRoute(
    onNavigateToPaywall: (source: String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val clipboard = LocalClipboardManager.current

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is HomeEffect.ShowPaywall -> onNavigateToPaywall(effect.source)
                is HomeEffect.Message -> {
                    snackbarHostState.currentSnackbarData?.dismiss()
                    snackbarHostState.showSnackbar(effect.text)
                }
                is HomeEffect.CopyToClipboard -> {
                    clipboard.setText(AnnotatedString(effect.text))
                }
            }
        }
    }

    HomeScreen(
        state = state,
        snackbarHostState = snackbarHostState,
        onRecordClick = viewModel::onRecordButtonClick,
        onPauseResumeClick = viewModel::onPauseResumeClick,
        onDiscardClick = viewModel::onDiscardClick,
        onUpgradeClick = viewModel::onUpgradeClick,
        onRecordingClick = viewModel::onRecordingClick,
        onPlayPauseClick = viewModel::onPlayPauseClick,
        onSeek = viewModel::onSeek,
        onRenameRequested = viewModel::onRenameRequested,
        onRenameConfirmed = viewModel::onRenameConfirmed,
        onDeleteRequested = viewModel::onDeleteRequested,
        onDeleteConfirmed = viewModel::onDeleteConfirmed,
        onTranscribeClick = viewModel::onTranscribeClick,
        onShowTranscript = viewModel::onShowTranscript,
        onCopyTranscript = viewModel::onCopyTranscriptClick,
        onDialogDismissed = viewModel::onDialogDismissed,
        modifier = modifier,
    )
}

@Composable
fun HomeScreen(
    state: HomeUiState,
    snackbarHostState: SnackbarHostState,
    onRecordClick: () -> Unit,
    onPauseResumeClick: () -> Unit,
    onDiscardClick: () -> Unit,
    onUpgradeClick: () -> Unit,
    onRecordingClick: (Recording) -> Unit,
    onPlayPauseClick: (Recording) -> Unit,
    onSeek: (Long) -> Unit,
    onRenameRequested: (Recording) -> Unit,
    onRenameConfirmed: (Recording, String) -> Unit,
    onDeleteRequested: (Recording) -> Unit,
    onDeleteConfirmed: (Recording) -> Unit,
    onTranscribeClick: (Recording) -> Unit,
    onShowTranscript: (Recording) -> Unit,
    onCopyTranscript: (Recording) -> Unit,
    onDialogDismissed: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val permissions = rememberRecordPermissionState()

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { contentPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = MaterialTheme.spacing.screen,
                end = MaterialTheme.spacing.screen,
                top = contentPadding.calculateTopPadding() + MaterialTheme.spacing.sm,
                bottom = contentPadding.calculateBottomPadding() + MaterialTheme.spacing.xxl,
            ),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.md),
        ) {
            item(key = "header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = MaterialTheme.spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Vocable",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    if (state.isPro) {
                        ProPill()
                    } else {
                        UpgradePill(onClick = onUpgradeClick)
                    }
                }
            }

            item(key = "recorder") {
                RecorderPanel(
                    snapshot = state.recorder,
                    isPro = state.isPro,
                    hasPermission = permissions.hasRecordAudio,
                    remainingFreeSlots = state.remainingFreeSlots,
                    onRecordClick = {
                        if (permissions.hasRecordAudio) {
                            onRecordClick()
                        } else {
                            permissions.request()
                        }
                    },
                    onPauseResumeClick = onPauseResumeClick,
                    onDiscardClick = onDiscardClick,
                )
            }

            if (!permissions.hasRecordAudio) {
                item(key = "permission") {
                    InfoBanner(
                        text = if (permissions.shouldShowRationale) {
                            "Vocable needs microphone access to record. Nothing leaves the device."
                        } else {
                            "Grant microphone access to start recording."
                        },
                        icon = Icons.Rounded.Info,
                        container = MaterialTheme.colorScheme.tertiaryContainer,
                        content = MaterialTheme.colorScheme.onTertiaryContainer,
                        action = {
                            TextButton(onClick = permissions.request) {
                                Text("Allow")
                            }
                        },
                    )
                }
            }

            if (state.hasPendingPurchase) {
                item(key = "pending") {
                    InfoBanner(
                        text = "Your payment is still pending with Google Play. " +
                            "Pro unlocks automatically once it clears.",
                        icon = Icons.Rounded.Info,
                    )
                }
            }

            if (state.recordings.isNotEmpty()) {
                item(key = "section") {
                    SectionHeader(
                        title = "Recordings",
                        modifier = Modifier.padding(top = MaterialTheme.spacing.sm),
                        trailing = {
                            val max = state.limits.maxSavedRecordings
                            Text(
                                text = if (max != null) {
                                    "${state.recordings.size} / $max"
                                } else {
                                    "${state.recordings.size}"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                    )
                }
            }

            if (state.recordings.isEmpty()) {
                item(key = "empty") { EmptyLibraryState() }
            } else {
                items(items = state.recordings, key = { it.id }) { recording ->
                    RecordingRow(
                        recording = recording,
                        playback = state.playback,
                        isExpanded = state.expandedRecordingId == recording.id,
                        isTranscribing = state.transcribingRecordingId == recording.id,
                        transcriptionSupported = state.transcriptionSupported,
                        onClick = { onRecordingClick(recording) },
                        onPlayPause = { onPlayPauseClick(recording) },
                        onSeek = onSeek,
                        onRename = { onRenameRequested(recording) },
                        onDelete = { onDeleteRequested(recording) },
                        onTranscribe = { onTranscribeClick(recording) },
                        onShowTranscript = { onShowTranscript(recording) },
                        onCopyTranscript = { onCopyTranscript(recording) },
                    )
                }
            }
        }
    }

    when (val dialog = state.dialog) {
        is HomeDialog.Rename -> RenameDialog(
            recording = dialog.recording,
            onConfirm = { title -> onRenameConfirmed(dialog.recording, title) },
            onDismiss = onDialogDismissed,
        )

        is HomeDialog.ConfirmDelete -> AlertDialog(
            onDismissRequest = onDialogDismissed,
            title = { Text("Delete recording?") },
            text = {
                Text("\"${dialog.recording.title}\" and its audio file will be removed from this device.")
            },
            confirmButton = {
                TextButton(onClick = { onDeleteConfirmed(dialog.recording) }) {
                    Text(
                        text = "Delete",
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = onDialogDismissed) { Text("Cancel") }
            },
        )

        is HomeDialog.Transcript -> AlertDialog(
            onDismissRequest = onDialogDismissed,
            title = { Text(dialog.recording.title) },
            text = {
                SelectionContainer {
                    Column(
                        modifier = Modifier
                            .heightIn(max = 360.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        Text(
                            text = dialog.recording.transcript.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { onCopyTranscript(dialog.recording) }) { Text("Copy") }
            },
            dismissButton = {
                TextButton(onClick = onDialogDismissed) { Text("Close") }
            },
        )

        null -> Unit
    }
}

@Composable
private fun RenameDialog(
    recording: Recording,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var title by rememberSaveable(recording.id) { mutableStateOf(recording.title) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename recording") },
        text = {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it.take(80) },
                singleLine = true,
                label = { Text("Title") },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(title) },
                enabled = title.isNotBlank(),
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
