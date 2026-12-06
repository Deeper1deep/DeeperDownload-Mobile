package com.deeper.download.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.SwitchDefaults
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deeper.download.R
import com.deeper.download.DeeperApp
import com.deeper.download.core.ACCENT_PRESETS
import com.deeper.download.core.ChunkPlan
import com.deeper.download.core.saveFolderDisplayName
import com.deeper.download.core.DEFAULT_ACCENT_ID
import com.deeper.download.core.Format
import com.deeper.download.deeperApp
import com.deeper.download.platform.BrowserMode
import com.deeper.download.platform.SettingsRepository
import com.deeper.download.platform.ThemeMode

private val LANGUAGES = listOf(
    "ar" to "العربية", "en" to "English", "fr" to "Français", "es" to "Español",
    "de" to "Deutsch", "pt" to "Português", "tr" to "Türkçe", "ru" to "Русский",
)

@Composable
private fun <T> ChoiceRow(options: List<T>, selected: T, label: @Composable (T) -> String, onSelect: (T) -> Unit) {
    val c = Deeper.colors
    LazyRow(horizontalArrangement = Arrangement.spacedBy(DeeperTokens.Space8)) {
        items(options, key = { it.toString() }) { option ->
            FilterChip(
                selected = option == selected,
                onClick = { onSelect(option) },
                label = { Text(label(option)) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = c.primaryContainer,
                    selectedLabelColor = c.onPrimaryContainer,
                    labelColor = c.textSecondary,
                ),
            )
        }
    }
}

/** A tappable Settings row that opens one of the privacy manager sheets. */
@Composable
private fun PrivacyRow(title: String, onClick: () -> Unit) {
    SettingRow(Icons.Rounded.Shield, title, onClick = onClick)
}

/** A Settings switch row for one of the stored privacy toggles. */
@Composable
private fun PrivacySwitch(title: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    SettingRow(Icons.Rounded.Block, title, trailing = { DeeperSwitch(checked, onCheckedChange) })
}

/** One plain statement about privacy, with a check mark. */
@Composable
private fun PrivacyLine(text: String) {
    val c = Deeper.colors
    Row(Modifier.fillMaxWidth().padding(horizontal = DeeperTokens.Space16, vertical = DeeperTokens.Space12), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = c.secondary, modifier = Modifier.size(DeeperTokens.IconMedium))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = c.textPrimary, modifier = Modifier.padding(start = DeeperTokens.Space16))
    }
}

@Composable
private fun deeperSwitchColors() = SwitchDefaults.colors(
    checkedTrackColor = Deeper.colors.primary,
    checkedThumbColor = Deeper.colors.onPrimary,
    uncheckedTrackColor = Deeper.colors.surfaceVariant,
    uncheckedThumbColor = Deeper.colors.textMuted,
    uncheckedBorderColor = Deeper.colors.border,
)

@Composable
fun DeeperSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Switch(checked = checked, onCheckedChange = onCheckedChange, colors = deeperSwitchColors())
}

@Composable
private fun SettingBlock(title: String, hint: String? = null, content: @Composable () -> Unit) {
    val c = Deeper.colors
    Column(Modifier.fillMaxWidth().padding(DeeperTokens.Space16), verticalArrangement = Arrangement.spacedBy(DeeperTokens.Space8)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
        if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        content()
    }
}

@Composable
fun SettingsScreen() {
    val context = LocalContext.current
    val repo = context.deeperApp.settings
    val protection = context.deeperApp.protection
    val settings by repo.settings.collectAsStateWithLifecycle()
    var showFilterLists by remember { mutableStateOf(false) }
    var showEngine by remember { mutableStateOf(false) }
    var showCustomRules by remember { mutableStateOf(false) }
    var showAllowedSites by remember { mutableStateOf(false) }
    val c = Deeper.colors
    var languageDialog by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var showClearData by remember { mutableStateOf(false) }
    val browserVm: BrowserViewModel = viewModel()
    val updateVm: AppUpdateViewModel = viewModel()
    val updateState by updateVm.state.collectAsStateWithLifecycle()
    // Folder picker for the save-folder setting: the chosen tree URI is stored
    // as a string, and the persistable permission is taken so it survives
    // restarts. The engine does not read it yet (a later change wires that).
    val folderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            repo.update { it.copy(saveFolderUri = uri.toString()) }
        }
    }
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
    }
    val currentTag = AppCompatDelegate.getApplicationLocales().toLanguageTags().substringBefore(',').substringBefore('-')

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Text(
            stringResource(R.string.nav_settings),
            style = MaterialTheme.typography.headlineLarge,
            color = c.textPrimary,
            modifier = Modifier.padding(start = DeeperTokens.Space16, end = DeeperTokens.Space16, top = DeeperTokens.Space16, bottom = DeeperTokens.Space8),
        )
        Column(Modifier.padding(horizontal = DeeperTokens.Space16, vertical = DeeperTokens.Space4), verticalArrangement = Arrangement.spacedBy(DeeperTokens.Space12)) {
            // 1. Downloads: every row stores a value the repository holds and
            // the engine reads, except the save folder (see Storage below).
            SettingGroup(stringResource(R.string.settings_section_downloads)) {
                SettingBlock(stringResource(R.string.settings_connections), stringResource(R.string.settings_connections_hint)) {
                    ChoiceRow(ChunkPlan.CONNECTION_OPTIONS, settings.connections, { it.toString() }) { v ->
                        repo.update { it.copy(connections = v) }
                    }
                }
                SettingBlock(stringResource(R.string.settings_concurrent)) {
                    val unlimited = stringResource(R.string.settings_unlimited)
                    ChoiceRow(SettingsRepository.CONCURRENT_OPTIONS, settings.maxConcurrent, { if (it == 0) unlimited else it.toString() }) { v ->
                        repo.update { it.copy(maxConcurrent = v) }
                    }
                }
                SettingBlock(stringResource(R.string.settings_speed_limit)) {
                    val unlimited = stringResource(R.string.speed_unlimited)
                    ChoiceRow(SettingsRepository.SPEED_LIMIT_OPTIONS, settings.globalSpeedLimitBps, { if (it == 0L) unlimited else Format.speed(it) }) { v ->
                        repo.update { it.copy(globalSpeedLimitBps = v) }
                    }
                }
                SettingRow(
                    Icons.Rounded.FolderOpen, stringResource(R.string.settings_folder_per_type),
                    subtitle = stringResource(R.string.settings_folder_per_type_hint),
                    trailing = { DeeperSwitch(settings.folderPerType) { v -> repo.update { it.copy(folderPerType = v) } } },
                )
                SettingRow(
                    Icons.Rounded.Wifi, stringResource(R.string.settings_wifi_only),
                    subtitle = stringResource(R.string.settings_wifi_only_hint),
                    trailing = { DeeperSwitch(settings.wifiOnly) { v -> repo.update { it.copy(wifiOnly = v) } } },
                )
            }

            // 2. Browser: only the stored browser options. No home-page or
            // search-engine settings exist; they need new logic (known gap).
            SettingGroup(stringResource(R.string.settings_section_browser)) {
                SettingBlock(stringResource(R.string.settings_browser_mode), stringResource(R.string.settings_browser_mode_hint)) {
                    ChoiceRow(
                        BrowserMode.entries,
                        settings.browserMode,
                        {
                            stringResource(
                                when (it) {
                                    BrowserMode.MOBILE -> R.string.browser_mode_mobile
                                    BrowserMode.DESKTOP -> R.string.browser_mode_desktop
                                },
                            )
                        },
                    ) { v ->
                        repo.update { it.copy(browserMode = v) }
                    }
                }
                PrivacyRow(stringResource(R.string.engine_title)) { showEngine = true }
                SettingRow(
                    Icons.Rounded.Delete, stringResource(R.string.browser_clear_data),
                    subtitle = stringResource(R.string.browser_clear_data_hint),
                    onClick = { showClearData = true },
                )
            }

            // 3. Privacy & Security: the stored toggles and the existing
            // manager-sheet entry points, unchanged.
            SettingGroup(stringResource(R.string.settings_section_privacy)) {
                Text(stringResource(R.string.privacy_body), style = MaterialTheme.typography.bodyMedium, color = c.textSecondary, modifier = Modifier.padding(DeeperTokens.Space16))
                PrivacyLine(stringResource(R.string.privacy_no_account))
                PrivacyLine(stringResource(R.string.privacy_no_ads))
                PrivacyLine(stringResource(R.string.privacy_no_telemetry))
                PrivacyLine(stringResource(R.string.privacy_local_first))
                PrivacyRow(stringResource(R.string.privacy_filter_lists)) { showFilterLists = true }
                PrivacyRow(stringResource(R.string.privacy_custom_rules)) { showCustomRules = true }
                PrivacyRow(stringResource(R.string.protection_allowed_sites)) { showAllowedSites = true }
                PrivacySwitch(
                    stringResource(R.string.privacy_block_cookies),
                    settings.blockThirdPartyCookies,
                ) { v -> repo.update { it.copy(blockThirdPartyCookies = v) } }
                PrivacySwitch(
                    stringResource(R.string.privacy_do_not_track),
                    settings.doNotTrack,
                ) { v -> repo.update { it.copy(doNotTrack = v) } }
                PrivacySwitch(
                    stringResource(R.string.privacy_block_cosmetic),
                    settings.blockCosmeticAds,
                ) { v -> repo.update { it.copy(blockCosmeticAds = v) } }
            }

            // 4. Appearance: theme mode and accent presets. The accent
            // picker is this screen's one bold moment.
            SettingGroup(stringResource(R.string.settings_section_appearance)) {
                SettingBlock(stringResource(R.string.settings_theme)) {
                    ChoiceRow(
                        ThemeMode.entries,
                        settings.theme,
                        {
                            stringResource(
                                when (it) {
                                    ThemeMode.SYSTEM -> R.string.theme_system
                                    ThemeMode.LIGHT -> R.string.theme_light
                                    ThemeMode.DARK -> R.string.theme_dark
                                },
                            )
                        },
                    ) { v ->
                        repo.update { it.copy(theme = v) }
                        DeeperApp.applyTheme(v)
                    }
                }
                SettingBlock(stringResource(R.string.settings_accent)) {
                    AccentRow(selected = settings.accentId, onSelect = { v -> repo.update { it.copy(accentId = v) } })
                }
            }

            // 5. Language: all supported languages via the existing locale flow.
            SettingGroup(stringResource(R.string.settings_language)) {
                SettingRow(
                    Icons.Rounded.Language, stringResource(R.string.settings_language),
                    value = LANGUAGES.firstOrNull { it.first == currentTag }?.second ?: stringResource(R.string.language_system),
                    onClick = { languageDialog = true },
                )
            }

            // 6. Storage: the save-folder picker, kept exactly as-is. The
            // value is stored but the engine does not read it yet (known gap).
            SettingGroup(stringResource(R.string.settings_save_location)) {
                Column(Modifier.fillMaxWidth().padding(DeeperTokens.Space16), verticalArrangement = Arrangement.spacedBy(DeeperTokens.Space8)) {
                    val folderLabel = when {
                        settings.saveFolderUri.isBlank() -> "Download/Deeper"
                        else -> saveFolderDisplayName(settings.saveFolderUri) ?: settings.saveFolderUri
                    }
                    Text(
                        folderLabel,
                        style = MaterialTheme.typography.bodyMedium.merge(NumberStyle),
                        color = c.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(DeeperTokens.Space8)) {
                        OutlinedButton(onClick = { folderLauncher.launch(null) }) {
                            Text(stringResource(R.string.settings_choose_folder))
                        }
                        if (settings.saveFolderUri.isNotBlank()) {
                            TextButton(onClick = { repo.update { it.copy(saveFolderUri = "") } }) {
                                Text(stringResource(R.string.settings_reset_folder))
                            }
                        }
                    }
                }
            }

            // Updates: presentation only here — the wiring lives in
            // AppUpdateUi.kt and is never touched from this file.
            SettingGroup(stringResource(R.string.settings_section_updates)) {
                UpdateSettingsRows(
                    state = updateState,
                    onCheckNow = { updateVm.check(manual = true) },
                    onUpdate = { updateVm.onUpdateTapped() },
                )
            }

            // 7. Advanced: no backing exists (diagnostics lives inside the
            // About sheet). No section is invented; see the known gaps.
            // 8. About: app info, version, changelog, licenses and privacy
            // entry points, unchanged.
            SettingGroup(stringResource(R.string.settings_section_about)) {
                Column(Modifier.padding(DeeperTokens.Space16), verticalArrangement = Arrangement.spacedBy(DeeperTokens.Space12)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        DeeperLogo(40.dp)
                        Column(Modifier.padding(start = DeeperTokens.Space12)) {
                            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                            Text(stringResource(R.string.settings_version) + " " + version, style = MaterialTheme.typography.bodySmall.merge(NumberStyle), color = c.textSecondary)
                        }
                    }
                    LabeledValue(stringResource(R.string.settings_developer), "Deepe", numeric = false)
                    Text(stringResource(R.string.settings_fonts), style = MaterialTheme.typography.bodySmall, color = c.textMuted)
                    OutlinedButton(onClick = { showAbout = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.about_title))
                    }
                }
            }
            androidx.compose.foundation.layout.Spacer(Modifier.padding(DeeperTokens.Space8))
        }
    }

    if (showClearData) {
        AlertDialog(
            onDismissRequest = { showClearData = false },
            title = { Text(stringResource(R.string.clear_data_title)) },
            text = { Text(stringResource(R.string.clear_data_body)) },
            confirmButton = {
                TextButton(onClick = {
                    showClearData = false
                    browserVm.clearHistory()
                    com.deeper.download.browser.FaviconStore.clear(context)
                    android.webkit.CookieManager.getInstance().removeAllCookies(null)
                    android.webkit.WebStorage.getInstance().deleteAllData()
                    runCatching { browserVm.controller.webView.clearCache(true) }
                }) { Text(stringResource(R.string.clear_data_confirm)) }
            },
            dismissButton = { TextButton(onClick = { showClearData = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
    if (showAbout) {
        AboutSheet(onDismiss = { showAbout = false })
    }
    if (showEngine) {
        BrowserEngineSheet(onDismiss = { showEngine = false })
    }
    if (showFilterLists) {
        FilterListsSheet(protection = protection, onDismiss = { showFilterLists = false })
    }
    if (showCustomRules) {
        CustomRulesSheet(protection = protection, onDismiss = { showCustomRules = false })
    }
    if (showAllowedSites) {
        AllowedSitesSheet(protection = protection, onDismiss = { showAllowedSites = false })
    }

    if (languageDialog) {
        AlertDialog(
            onDismissRequest = { languageDialog = false },
            title = { Text(stringResource(R.string.settings_language)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    val options = listOf("" to stringResource(R.string.language_system)) + LANGUAGES
                    options.forEach { (tag, name) ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                languageDialog = false
                                AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag))
                            },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = tag == currentTag, onClick = null)
                            Text(name, modifier = Modifier.padding(DeeperTokens.Space12))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { languageDialog = false }) { Text(stringResource(R.string.action_close)) } },
        )
    }
}

/** The string for an accent id's name; unknown ids read as the default. */
private fun accentNameRes(id: String): Int = when (id) {
    "teal" -> R.string.accent_teal
    "green" -> R.string.accent_green
    "purple" -> R.string.accent_purple
    "pink" -> R.string.accent_pink
    "orange" -> R.string.accent_orange
    "red" -> R.string.accent_red
    "indigo" -> R.string.accent_indigo
    else -> R.string.accent_default
}

/** The accent picker: the default swatch (the palette's own primary) plus one swatch per preset. */
@Composable
private fun AccentRow(selected: String, onSelect: (String) -> Unit) {
    val c = Deeper.colors
    Column(verticalArrangement = Arrangement.spacedBy(DeeperTokens.Space8)) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(DeeperTokens.Space8)) {
            item {
                AccentSwatch(
                    // The base palettes' own primaries (see Theme.kt), not the
                    // currently accented primary. Kept as literals: the
                    // unaccented palettes are private to Theme.kt, so no
                    // token or preset colour can express this swatch.
                    color = if (c.isDark) Color(0xFF4C9AFF) else Color(0xFF1769D2),
                    selected = selected == DEFAULT_ACCENT_ID,
                    label = stringResource(R.string.accent_default),
                    onClick = { onSelect(DEFAULT_ACCENT_ID) },
                )
            }
            items(ACCENT_PRESETS, key = { it.id }) { preset ->
                AccentSwatch(
                    color = Color(if (c.isDark) preset.primaryDark else preset.primaryLight),
                    selected = selected == preset.id,
                    label = stringResource(accentNameRes(preset.id)),
                    onClick = { onSelect(preset.id) },
                )
            }
        }
        Text(stringResource(accentNameRes(selected)), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
    }
}

@Composable
private fun AccentSwatch(color: Color, selected: Boolean, label: String, onClick: () -> Unit) {
    val c = Deeper.colors
    Box(
        Modifier
            // 48dp touch target around the 40dp circle (padding inside the target).
            .size(MinTouch)
            .clickable(onClick = onClick)
            .padding(DeeperTokens.Space4)
            .clip(CircleShape)
            .background(color)
            .border(if (selected) 2.dp else 1.dp, if (selected) c.textPrimary else c.border, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Icon(
                Icons.Rounded.Check,
                contentDescription = label,
                tint = if (c.isDark) Color(0xFF0A1428) else Color.White,
                modifier = Modifier.size(DeeperTokens.IconMedium),
            )
        }
    }
}
