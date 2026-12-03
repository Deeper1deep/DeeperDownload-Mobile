package com.deeper.download.ui

import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deeper.download.R
import com.deeper.download.DeeperApp
import com.deeper.download.core.ChunkPlan
import com.deeper.download.core.Format
import com.deeper.download.deeperApp
import com.deeper.download.platform.SettingsRepository
import com.deeper.download.platform.ThemeMode

private val LANGUAGES = listOf(
    "ar" to "العربية", "en" to "English", "fr" to "Français", "es" to "Español",
    "de" to "Deutsch", "pt" to "Português", "tr" to "Türkçe", "ru" to "Русский",
)

@Composable
private fun <T> ChoiceRow(options: List<T>, selected: T, label: @Composable (T) -> String, onSelect: (T) -> Unit) {
    val c = Deeper.colors
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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

@Composable
private fun SettingBlock(title: String, hint: String? = null, content: @Composable () -> Unit) {
    val c = Deeper.colors
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
        if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        content()
    }
}

@Composable
fun SettingsScreen() {
    val context = LocalContext.current
    val repo = context.deeperApp.settings
    val settings by repo.settings.collectAsStateWithLifecycle()
    val c = Deeper.colors
    var languageDialog by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
    }
    val currentTag = AppCompatDelegate.getApplicationLocales().toLanguageTags().substringBefore(',').substringBefore('-')

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Text(
            stringResource(R.string.nav_settings),
            style = MaterialTheme.typography.headlineLarge,
            color = c.textPrimary,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
        )
        Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            SectionTitle(stringResource(R.string.settings_section_downloads))
            Panel(Modifier.fillMaxWidth()) {
                Column {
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
                    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(stringResource(R.string.settings_folder_per_type), style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                            Text(stringResource(R.string.settings_folder_per_type_hint), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                        }
                        Switch(checked = settings.folderPerType, onCheckedChange = { v -> repo.update { it.copy(folderPerType = v) } })
                    }
                    SettingBlock(stringResource(R.string.settings_save_location)) {
                        Text("Download/Deeper", style = MaterialTheme.typography.bodyMedium.merge(NumberStyle), color = c.textSecondary)
                    }
                }
            }

            SectionTitle(stringResource(R.string.settings_section_appearance))
            Panel(Modifier.fillMaxWidth()) {
                Column {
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
                    Row(
                        Modifier.fillMaxWidth().clickable { languageDialog = true }.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(stringResource(R.string.settings_language), style = MaterialTheme.typography.titleMedium, color = c.textPrimary, modifier = Modifier.weight(1f))
                        Text(
                            LANGUAGES.firstOrNull { it.first == currentTag }?.second ?: stringResource(R.string.language_system),
                            style = MaterialTheme.typography.bodyMedium,
                            color = c.primary,
                        )
                    }
                }
            }

            SectionTitle(stringResource(R.string.settings_section_privacy))
            Panel(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.privacy_body), style = MaterialTheme.typography.bodyMedium, color = c.textSecondary, modifier = Modifier.padding(16.dp))
            }

            SectionTitle(stringResource(R.string.settings_section_about))
            Panel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        DeeperLogo(40.dp)
                        Column(Modifier.padding(start = 12.dp)) {
                            Text("Deeper Download", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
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
            androidx.compose.foundation.layout.Spacer(Modifier.padding(8.dp))
        }
    }

    if (showAbout) {
        AboutSheet(onDismiss = { showAbout = false })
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
                            Text(name, modifier = Modifier.padding(12.dp))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { languageDialog = false }) { Text(stringResource(R.string.action_close)) } },
        )
    }
}
