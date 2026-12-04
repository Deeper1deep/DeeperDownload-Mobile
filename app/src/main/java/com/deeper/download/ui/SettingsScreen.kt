package com.deeper.download.ui

import android.os.Build
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deeper.download.DeeperApp
import com.deeper.download.R
import com.deeper.download.core.ChunkPlan
import com.deeper.download.core.Format
import com.deeper.download.deeperApp
import com.deeper.download.platform.SettingsRepository
import com.deeper.download.platform.ThemeMode
import com.deeper.download.update.UpdateCore
import com.deeper.download.update.UpdateState
import kotlinx.coroutines.launch

private val LANGUAGES = listOf(
    "ar" to "العربية", "en" to "English", "fr" to "Français", "es" to "Español",
    "de" to "Deutsch", "pt" to "Português", "tr" to "Türkçe", "ru" to "Русский",
)

@Composable
private fun <T> ChoiceDialog(
    title: String,
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                options.forEach { option ->
                    ChoiceLine(label(option), option == selected, onClick = { onSelect(option); onDismiss() })
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) } },
    )
}

private enum class Dialog { NONE, CONNECTIONS, CONCURRENT, SPEED, THEME, LANGUAGE, ALLOWED, CLEAR }

@Composable
fun SettingsScreen(onClearBrowsingData: () -> Unit) {
    val context = LocalContext.current
    val app = context.deeperApp
    val repo = app.settings
    val settings by repo.settings.collectAsStateWithLifecycle()
    val protection = app.protection
    val protectionOn by protection.enabled.collectAsStateWithLifecycle()
    val allowed by protection.allowedSites.collectAsStateWithLifecycle()
    val filterStatus by protection.filterStatus.collectAsStateWithLifecycle()
    val filterUpdate by protection.updateState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val c = Deeper.colors
    var dialog by remember { mutableStateOf(Dialog.NONE) }
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
    }
    val currentTag = AppCompatDelegate.getApplicationLocales().toLanguageTags().substringBefore(',').substringBefore('-')
    val unlimited = stringResource(R.string.settings_unlimited)
    val noLimit = stringResource(R.string.speed_unlimited)

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Text(
            stringResource(R.string.nav_settings),
            style = MaterialTheme.typography.headlineLarge,
            color = c.textPrimary,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
        )
        Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {

            SettingGroup(stringResource(R.string.settings_section_downloads)) {
                SettingRow(
                    Icons.Rounded.Wifi, stringResource(R.string.settings_connections),
                    subtitle = stringResource(R.string.settings_connections_hint),
                    value = settings.connections.toString(), onClick = { dialog = Dialog.CONNECTIONS },
                )
                SettingDivider()
                SettingRow(
                    Icons.Rounded.Layers, stringResource(R.string.settings_concurrent),
                    subtitle = stringResource(R.string.settings_concurrent_hint),
                    value = if (settings.maxConcurrent == 0) unlimited else settings.maxConcurrent.toString(),
                    onClick = { dialog = Dialog.CONCURRENT },
                )
                SettingDivider()
                SettingRow(
                    Icons.Rounded.Speed, stringResource(R.string.settings_speed_limit),
                    value = if (settings.globalSpeedLimitBps == 0L) noLimit else Format.speed(settings.globalSpeedLimitBps),
                    onClick = { dialog = Dialog.SPEED },
                )
                SettingDivider()
                SettingRow(
                    Icons.Rounded.FolderOpen, stringResource(R.string.settings_folder_per_type),
                    subtitle = stringResource(R.string.settings_folder_per_type_hint),
                    trailing = { DeeperSwitch(settings.folderPerType) { v -> repo.update { it.copy(folderPerType = v) } } },
                )
                SettingDivider()
                SettingRow(
                    Icons.Rounded.CloudDownload, stringResource(R.string.settings_save_location),
                    subtitle = stringResource(R.string.settings_save_location_hint),
                    value = "Download/Deeper",
                )
                SettingDivider()
                SettingRow(
                    Icons.Rounded.Notifications, stringResource(R.string.settings_notify_finish),
                    subtitle = stringResource(R.string.settings_notify_finish_hint),
                    trailing = { DeeperSwitch(settings.notifyOnFinish) { v -> repo.update { it.copy(notifyOnFinish = v) } } },
                )
            }

            SettingGroup(stringResource(R.string.settings_section_browser)) {
                SettingRow(
                    Icons.Rounded.Shield, stringResource(R.string.settings_protection),
                    subtitle = stringResource(R.string.settings_protection_hint),
                    trailing = { DeeperSwitch(protectionOn) { protection.setEnabled(it) } },
                )
                SettingDivider()
                SettingRow(
                    Icons.Rounded.Public, stringResource(R.string.settings_allowed_sites),
                    subtitle = stringResource(R.string.settings_allowed_sites_hint),
                    value = allowed.size.toString(), onClick = { dialog = Dialog.ALLOWED },
                )
                SettingDivider()
                SettingRow(
                    Icons.Rounded.Dns, stringResource(R.string.filters_title),
                    subtitle = filterUpdatedText(filterStatus) + " · " +
                        stringResource(R.string.filters_total, filterStatus.builtInDomains + filterStatus.downloadedDomains),
                    trailing = null,
                )
                Column(Modifier.padding(start = 68.dp, end = 16.dp, bottom = 12.dp)) {
                    FilterUpdateButton(filterUpdate) { scope.launch { protection.updateFilterList() } }
                }
                SettingDivider()
                SettingRow(
                    Icons.Rounded.Block, stringResource(R.string.settings_media_detection),
                    subtitle = stringResource(R.string.settings_media_detection_hint),
                    trailing = { DeeperSwitch(settings.mediaDetection) { v -> repo.update { it.copy(mediaDetection = v) } } },
                )
                SettingDivider()
                SettingRow(
                    Icons.Rounded.Delete, stringResource(R.string.browser_clear_data),
                    subtitle = stringResource(R.string.browser_clear_data_hint),
                    onClick = { dialog = Dialog.CLEAR },
                )
            }

            SettingGroup(stringResource(R.string.settings_section_torrent)) {
                SettingRow(
                    Icons.Rounded.FolderOpen, stringResource(R.string.torrent_save_location),
                    value = "Download/Deeper/Torrents",
                )
                SettingDivider()
                SettingRow(
                    Icons.Rounded.Info, stringResource(R.string.settings_torrent_engine),
                    subtitle = stringResource(
                        if (app.torrents.engine.available) R.string.settings_torrent_engine_on else R.string.torrent_engine_missing,
                    ),
                )
            }

            SettingGroup(stringResource(R.string.settings_section_appearance)) {
                SettingRow(
                    Icons.Rounded.Palette, stringResource(R.string.settings_theme),
                    value = stringResource(themeLabel(settings.theme)), onClick = { dialog = Dialog.THEME },
                )
                SettingDivider()
                SettingRow(
                    Icons.Rounded.Language, stringResource(R.string.settings_language),
                    value = LANGUAGES.firstOrNull { it.first == currentTag }?.second ?: stringResource(R.string.language_system),
                    onClick = { dialog = Dialog.LANGUAGE },
                )
            }

            SettingGroup(stringResource(R.string.settings_section_updates)) {
                UpdateSection(version)
            }

            SettingGroup(stringResource(R.string.settings_section_privacy)) {
                PrivacyLine(stringResource(R.string.privacy_no_account))
                SettingDivider()
                PrivacyLine(stringResource(R.string.privacy_no_ads))
                SettingDivider()
                PrivacyLine(stringResource(R.string.privacy_no_telemetry))
                SettingDivider()
                PrivacyLine(stringResource(R.string.privacy_local_first))
            }

            SettingGroup(stringResource(R.string.settings_section_about)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        DeeperLogo(44.dp)
                        Column(Modifier.padding(start = 12.dp)) {
                            Text("Deeper Download", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                            Text(
                                stringResource(R.string.settings_version) + " " + version,
                                style = MaterialTheme.typography.bodySmall.merge(NumberStyle), color = c.textSecondary,
                            )
                        }
                    }
                    LabeledValue(stringResource(R.string.settings_developer), "Deepe", numeric = false)
                    Text(stringResource(R.string.settings_licenses), style = MaterialTheme.typography.bodySmall, color = c.textMuted)
                    Text(stringResource(R.string.settings_fonts), style = MaterialTheme.typography.bodySmall, color = c.textMuted)
                }
            }
            Spacer(Modifier.size(8.dp))
        }
    }

    when (dialog) {
        Dialog.NONE -> Unit
        Dialog.CONNECTIONS -> ChoiceDialog(
            stringResource(R.string.settings_connections), ChunkPlan.CONNECTION_OPTIONS, settings.connections,
            { it.toString() }, { v -> repo.update { it.copy(connections = v) } }, { dialog = Dialog.NONE },
        )
        Dialog.CONCURRENT -> ChoiceDialog(
            stringResource(R.string.settings_concurrent), SettingsRepository.CONCURRENT_OPTIONS, settings.maxConcurrent,
            { if (it == 0) unlimited else it.toString() }, { v -> repo.update { it.copy(maxConcurrent = v) } }, { dialog = Dialog.NONE },
        )
        Dialog.SPEED -> ChoiceDialog(
            stringResource(R.string.settings_speed_limit), SettingsRepository.SPEED_LIMIT_OPTIONS, settings.globalSpeedLimitBps,
            { if (it == 0L) noLimit else Format.speed(it) }, { v -> repo.update { it.copy(globalSpeedLimitBps = v) } }, { dialog = Dialog.NONE },
        )
        Dialog.THEME -> ChoiceDialog(
            stringResource(R.string.settings_theme), ThemeMode.entries, settings.theme,
            { stringResource(themeLabel(it)) },
            { v -> repo.update { it.copy(theme = v) }; DeeperApp.applyTheme(v) }, { dialog = Dialog.NONE },
        )
        Dialog.LANGUAGE -> {
            val options = listOf("" to stringResource(R.string.language_system)) + LANGUAGES
            ChoiceDialog(
                stringResource(R.string.settings_language), options.map { it.first }, currentTag,
                { tag -> options.first { it.first == tag }.second },
                { tag -> AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag)) },
                { dialog = Dialog.NONE },
            )
        }
        Dialog.ALLOWED -> AllowedSitesDialog(protection) { dialog = Dialog.NONE }
        Dialog.CLEAR -> AlertDialog(
            onDismissRequest = { dialog = Dialog.NONE },
            title = { Text(stringResource(R.string.clear_data_title)) },
            text = { Text(stringResource(R.string.clear_data_body)) },
            confirmButton = {
                TextButton(onClick = { dialog = Dialog.NONE; onClearBrowsingData() }) {
                    Text(stringResource(R.string.clear_data_confirm), color = c.error)
                }
            },
            dismissButton = { TextButton(onClick = { dialog = Dialog.NONE }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

private fun themeLabel(mode: ThemeMode): Int = when (mode) {
    ThemeMode.SYSTEM -> R.string.theme_system
    ThemeMode.LIGHT -> R.string.theme_light
    ThemeMode.DARK -> R.string.theme_dark
}

@Composable
private fun PrivacyLine(text: String) {
    val c = Deeper.colors
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = c.secondary, modifier = Modifier.size(20.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = c.textPrimary, modifier = Modifier.padding(start = 16.dp))
    }
}

// ---- Updates ----

@Composable
private fun UpdateSection(version: String) {
    val c = Deeper.colors
    val context = LocalContext.current
    val manager = context.deeperApp.updates
    val state by manager.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val arch = remember { UpdateCore.archLabel(manager.deviceAbis) }

    SettingRow(
        Icons.Rounded.SystemUpdate, stringResource(R.string.update_current),
        value = version,
    )
    SettingDivider()
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Sync, null, tint = c.textSecondary, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(8.dp))
            Text(
                stringResource(R.string.update_device_arch, arch ?: Build.SUPPORTED_ABIS.firstOrNull().orEmpty()),
                style = MaterialTheme.typography.bodySmall.merge(NumberStyle), color = c.textSecondary,
            )
        }
        when (val s = state) {
            UpdateState.Idle -> Unit
            UpdateState.Checking -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = c.primary)
                Spacer(Modifier.size(12.dp))
                Text(stringResource(R.string.update_checking), style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
            }
            is UpdateState.UpToDate -> StatusLine(Icons.Rounded.CheckCircle, c.success, stringResource(R.string.update_up_to_date))
            is UpdateState.Available -> {
                ReleaseBlock(s.info.versionName, s.info.versionCode, s.info.notes)
                val asset = s.asset
                if (asset == null) {
                    StatusLine(Icons.Rounded.Error, c.error, stringResource(R.string.update_no_compatible, arch ?: Build.SUPPORTED_ABIS.firstOrNull().orEmpty()))
                } else {
                    PackageLine(UpdateCore.assetArchLabel(asset), asset.sizeBytes)
                    VerificationLine(Verification.WAITING, asset.sha256, null)
                    PrimaryButton(stringResource(R.string.update_download), { scope.launch { manager.download() } }, Modifier.fillMaxWidth(), icon = Icons.Rounded.CloudDownload)
                }
            }
            is UpdateState.Downloading -> {
                ReleaseBlock(s.info.versionName, s.info.versionCode, s.info.notes)
                Text(stringResource(R.string.update_downloading, (s.progress * 100).toInt()), style = MaterialTheme.typography.bodyMedium.merge(NumberStyle), color = c.textPrimary)
                LinearProgressIndicator(progress = { s.progress }, modifier = Modifier.fillMaxWidth(), color = c.primary, trackColor = c.surfaceVariant, drawStopIndicator = {})
                VerificationLine(Verification.WAITING, s.asset.sha256, null)
            }
            is UpdateState.WaitingVerification -> {
                ReleaseBlock(s.info.versionName, s.info.versionCode, s.info.notes)
                VerificationLine(Verification.WAITING, s.asset.sha256, null)
            }
            is UpdateState.Verifying -> {
                ReleaseBlock(s.info.versionName, s.info.versionCode, s.info.notes)
                VerificationLine(Verification.VERIFYING, s.asset.sha256, null)
            }
            is UpdateState.Verified -> {
                ReleaseBlock(s.info.versionName, s.info.versionCode, s.info.notes)
                VerificationLine(Verification.VERIFIED, s.asset.sha256, null)
                PrimaryButton(
                    stringResource(R.string.update_install),
                    {
                        scope.launch {
                            if (manager.needsInstallPermission()) {
                                context.startActivity(manager.installPermissionIntent())
                            } else {
                                manager.installIntent()?.let { context.startActivity(it) }
                            }
                        }
                    },
                    Modifier.fillMaxWidth(), icon = Icons.Rounded.VerifiedUser,
                )
                if (manager.needsInstallPermission()) {
                    Text(stringResource(R.string.update_install_permission), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                }
            }
            is UpdateState.VerificationFailed -> {
                ReleaseBlock(s.info.versionName, s.info.versionCode, s.info.notes)
                VerificationLine(Verification.FAILED, s.asset.sha256, s.actual)
                Text(stringResource(R.string.update_verification_failed_body), style = MaterialTheme.typography.bodyMedium, color = c.error)
                OutlinedButton(onClick = { scope.launch { manager.download() } }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.update_download_again))
                }
            }
            is UpdateState.Failed -> StatusLine(
                Icons.Rounded.Error, c.error,
                stringResource(
                    when {
                        s.offline -> R.string.update_failed_offline
                        s.duringDownload -> R.string.update_failed_download
                        else -> R.string.update_failed_check
                    },
                ),
            )
        }
        val busy = state is UpdateState.Checking || state is UpdateState.Downloading || state is UpdateState.Verifying
        OutlinedButton(
            onClick = { scope.launch { manager.check() } },
            enabled = !busy,
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Icon(Icons.Rounded.Schedule, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(8.dp))
            Text(stringResource(R.string.update_check))
        }
    }
}

private enum class Verification { WAITING, VERIFYING, VERIFIED, FAILED }

@Composable
private fun StatusLine(icon: ImageVector, tint: androidx.compose.ui.graphics.Color, text: String) {
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Deeper.colors.textPrimary)
    }
}

@Composable
private fun ReleaseBlock(name: String, code: Long, notes: String?) {
    val c = Deeper.colors
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.update_available, name), style = MaterialTheme.typography.titleSmall.merge(NumberStyle), color = c.textPrimary)
        Text(stringResource(R.string.update_release_notes), style = MaterialTheme.typography.labelMedium, color = c.textSecondary)
        Text(notes ?: stringResource(R.string.update_no_notes), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
    }
}

@Composable
private fun PackageLine(arch: String?, sizeBytes: Long) {
    val c = Deeper.colors
    val archText = arch ?: stringResource(R.string.update_arch_universal)
    Text(
        stringResource(R.string.update_package, archText) + if (sizeBytes > 0) " · " + Format.bytes(sizeBytes) else "",
        style = MaterialTheme.typography.bodySmall.merge(NumberStyle), color = c.textSecondary,
    )
}

/** The checksum status. "Verified" only ever appears after the comparison actually succeeded. */
@Composable
private fun VerificationLine(state: Verification, expected: String, actual: String?) {
    val c = Deeper.colors
    val (icon, tint, label) = when (state) {
        Verification.WAITING -> Triple(Icons.Rounded.Schedule, c.textSecondary, R.string.verify_waiting)
        Verification.VERIFYING -> Triple(Icons.Rounded.Sync, c.info, R.string.verify_running)
        Verification.VERIFIED -> Triple(Icons.Rounded.VerifiedUser, c.success, R.string.verify_ok)
        Verification.FAILED -> Triple(Icons.Rounded.Error, c.error, R.string.verify_failed)
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
            Text(stringResource(label), style = MaterialTheme.typography.titleSmall, color = tint)
        }
        Text(stringResource(R.string.verify_expected), style = MaterialTheme.typography.labelSmall, color = c.textSecondary)
        LtrText(expected.chunked(32).joinToString("\n"))
        if (state == Verification.FAILED && actual != null) {
            Text(stringResource(R.string.verify_actual), style = MaterialTheme.typography.labelSmall, color = c.textSecondary)
            LtrText(actual.chunked(32).joinToString("\n"))
        }
    }
}
