package com.deeper.download.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.deeper.download.R
import com.deeper.download.core.Format
import com.deeper.download.core.ReleaseManifest
import com.deeper.download.core.UpdateDecision
import com.deeper.download.platform.AppUpdateInstall
import com.deeper.download.platform.LinkState

/** The dismissible "a new version is available" banner on the Downloads tab (Panel pattern, like the clipboard offer). */
@Composable
fun UpdateBanner(
    manifest: ReleaseManifest,
    onUpdate: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Deeper.colors
    Panel(modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                stringResource(R.string.update_available),
                style = MaterialTheme.typography.titleSmall,
                color = c.textPrimary,
            )
            Text(
                stringResource(R.string.update_version_size, manifest.versionName, Format.bytes(manifest.sizeBytes)),
                style = MaterialTheme.typography.bodySmall.merge(NumberStyle),
                color = c.textSecondary,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.update_dismiss))
                }
                Button(onClick = onUpdate) {
                    Text(stringResource(R.string.update_button))
                }
            }
        }
    }
}

/** The rows of the Updates section in Settings: the available update (if any) and the manual check row. */
@Composable
fun UpdateSettingsRows(
    state: UpdateState,
    onCheckNow: () -> Unit,
    onUpdate: () -> Unit,
) {
    val manifest = state.manifest
    val updateAvailable = manifest != null && state.decision != null &&
        state.decision != UpdateDecision.UP_TO_DATE
    Column {
        if (updateAvailable && manifest != null) {
            val buttonLabel = if (state.readyToInstallFile != null) {
                stringResource(R.string.update_install)
            } else {
                stringResource(R.string.update_button)
            }
            val subtitle = when (state.downloadError) {
                UpdateDownloadError.VERIFICATION -> stringResource(R.string.update_verify_failed)
                UpdateDownloadError.DOWNLOAD -> stringResource(R.string.update_download_failed)
                UpdateDownloadError.NONE -> stringResource(
                    R.string.update_version_size,
                    manifest.versionName,
                    Format.bytes(manifest.sizeBytes),
                )
            }
            SettingRow(
                Icons.Rounded.Download,
                stringResource(R.string.update_available),
                subtitle = subtitle,
                trailing = {
                    Button(onClick = onUpdate) { Text(buttonLabel) }
                },
            )
            SettingDivider()
        }
        val statusSubtitle = when {
            state.checking -> stringResource(R.string.update_checking)
            state.manualCheckFailed -> stringResource(R.string.update_check_failed)
            manifest != null && state.decision == UpdateDecision.UP_TO_DATE ->
                stringResource(R.string.update_up_to_date)
            else -> null
        }
        SettingRow(
            Icons.Rounded.Refresh,
            stringResource(R.string.update_check_now),
            subtitle = statusSubtitle,
            onClick = onCheckNow,
        )
        if (!updateAvailable && state.installedVersionName.isNotEmpty()) {
            SettingDivider()
            SettingRow(
                Icons.Rounded.Download,
                stringResource(R.string.update_current_version, state.installedVersionName),
            )
        }
    }
}

/**
 * Every update dialog, rendered once from AppRoot (never from
 * SettingsScreen, so two copies can never stack). Precedence:
 * unknown-sources, then download progress, then the forced dialog,
 * then the confirmation dialog.
 */
@Composable
fun UpdateDialogs(
    vm: AppUpdateViewModel,
    state: UpdateState,
    linkState: LinkState,
) {
    val context = LocalContext.current
    val manifest = state.manifest

    // A verified APK waits: hand it to the installer (or show the
    // unknown-sources dialog) exactly once per file.
    val readyFile = state.readyToInstallFile
    LaunchedEffect(readyFile) {
        if (readyFile != null) vm.attemptInstall()
    }

    val settingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        vm.onReturnedFromInstallSettings()
    }

    if (state.showInstallBlocked && manifest != null) {
        AlertDialog(
            containerColor = Deeper.colors.surface,
            onDismissRequest = { if (!state.forced) vm.hideInstallBlocked() },
            title = { Text(stringResource(R.string.update_install_blocked_title)) },
            text = {
                Text(
                    if (state.installPermissionDenied) {
                        stringResource(R.string.update_install_denied)
                    } else {
                        stringResource(R.string.update_install_blocked_body)
                    },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    settingsLauncher.launch(AppUpdateInstall.unknownSourcesSettingsIntent(context))
                }) { Text(stringResource(R.string.update_open_settings)) }
            },
            dismissButton = {
                if (!state.forced) {
                    TextButton(onClick = { vm.hideInstallBlocked() }) {
                        Text(stringResource(R.string.action_cancel))
                    }
                }
            },
        )
        return
    }

    if (state.downloading && manifest != null) {
        val fraction = if (manifest.sizeBytes > 0) {
            (state.receivedBytes.toFloat() / manifest.sizeBytes.toFloat()).coerceIn(0f, 1f)
        } else {
            null
        }
        AlertDialog(
            containerColor = Deeper.colors.surface,
            onDismissRequest = {},
            title = { Text(stringResource(R.string.update_downloading)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (fraction != null) {
                        LinearProgressIndicator(
                            progress = { fraction },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    Text(
                        Format.bytes(state.receivedBytes) + " / " + Format.bytes(manifest.sizeBytes),
                        style = MaterialTheme.typography.bodySmall.merge(NumberStyle),
                        color = Deeper.colors.textSecondary,
                    )
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { vm.cancelDownload() }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
        return
    }

    if (state.forced && manifest != null) {
        val metered = linkState.metered
        AlertDialog(
            containerColor = Deeper.colors.surface,
            // Non-dismissible: no dismiss button, back/backdrop does nothing.
            onDismissRequest = {},
            title = { Text(stringResource(R.string.update_forced_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.update_forced_body))
                    Text(
                        stringResource(
                            R.string.update_version_size,
                            manifest.versionName,
                            Format.bytes(manifest.sizeBytes),
                        ),
                        style = MaterialTheme.typography.bodyMedium.merge(NumberStyle),
                    )
                    if (manifest.notes.isNotBlank()) {
                        Text(
                            stringResource(R.string.update_whats_new) + ": " + manifest.notes,
                            style = MaterialTheme.typography.bodySmall,
                            color = Deeper.colors.textSecondary,
                        )
                    }
                    if (metered) {
                        Text(
                            stringResource(R.string.update_mobile_data_warning, Format.bytes(manifest.sizeBytes)),
                            style = MaterialTheme.typography.bodySmall,
                            color = Deeper.colors.textSecondary,
                        )
                    }
                    // A failed attempt is never a dead end: the error and
                    // Retry stay inside this same dialog.
                    if (state.downloadError == UpdateDownloadError.DOWNLOAD) {
                        Text(stringResource(R.string.update_download_failed))
                    }
                    if (state.downloadError == UpdateDownloadError.VERIFICATION) {
                        Text(stringResource(R.string.update_verify_failed))
                    }
                }
            },
            confirmButton = {
                val label = when {
                    state.downloadError != UpdateDownloadError.NONE -> stringResource(R.string.update_retry)
                    state.readyToInstallFile != null -> stringResource(R.string.update_install)
                    else -> stringResource(R.string.update_button)
                }
                Button(onClick = {
                    when {
                        state.readyToInstallFile != null -> vm.attemptInstall()
                        else -> vm.startDownload(context)
                    }
                }) { Text(label) }
            },
        )
        return
    }

    if (state.showConfirm && manifest != null && !state.forced) {
        val metered = linkState.metered
        AlertDialog(
            containerColor = Deeper.colors.surface,
            onDismissRequest = { vm.hideConfirm() },
            title = { Text(stringResource(R.string.update_confirm_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(
                            R.string.update_confirm_body,
                            manifest.versionName,
                            Format.bytes(manifest.sizeBytes),
                        ),
                    )
                    if (manifest.notes.isNotBlank()) {
                        Text(
                            stringResource(R.string.update_whats_new) + ": " + manifest.notes,
                            style = MaterialTheme.typography.bodySmall,
                            color = Deeper.colors.textSecondary,
                        )
                    }
                    if (metered) {
                        Text(
                            stringResource(R.string.update_mobile_data_warning, Format.bytes(manifest.sizeBytes)),
                            style = MaterialTheme.typography.bodySmall,
                            color = Deeper.colors.textSecondary,
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = { vm.startDownload(context) }) {
                    Text(stringResource(R.string.update_confirm_action))
                }
            },
            dismissButton = {
                TextButton(onClick = { vm.hideConfirm() }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}
