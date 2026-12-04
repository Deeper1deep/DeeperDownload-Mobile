package com.deeper.download.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deeper.download.R
import com.deeper.download.core.HostRules
import com.deeper.download.deeperApp
import com.deeper.download.platform.FilterListStatus
import com.deeper.download.platform.FilterUpdate
import com.deeper.download.platform.ProtectionManager
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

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
fun filterUpdatedText(status: FilterListStatus): String =
    if (status.updatedAt == 0L) {
        stringResource(R.string.filters_never_updated)
    } else {
        stringResource(R.string.filters_updated_at, DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(status.updatedAt)))
    }

/** The "update lists" action with its real progress and result. */
@Composable
fun FilterUpdateButton(update: FilterUpdate, onUpdate: () -> Unit) {
    val c = Deeper.colors
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedButton(onClick = onUpdate, enabled = update != FilterUpdate.Running, modifier = Modifier.heightIn(min = 48.dp)) {
            if (update == FilterUpdate.Running) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = c.primary)
                Spacer(Modifier.size(8.dp))
            }
            Text(stringResource(R.string.filters_update))
        }
        when (update) {
            is FilterUpdate.Done -> Text(stringResource(R.string.filters_update_done, update.domains), style = MaterialTheme.typography.bodySmall, color = c.success)
            is FilterUpdate.Failed -> Text(
                stringResource(if (update.offline) R.string.filters_update_offline else R.string.filters_update_failed),
                style = MaterialTheme.typography.bodySmall,
                color = c.error,
            )
            else -> Unit
        }
    }
}

/** Manage the sites where protection is switched off. Adding one is an explicit choice, with the consequence spelled out. */
@Composable
fun AllowedSitesDialog(protection: ProtectionManager, onDismiss: () -> Unit) {
    val c = Deeper.colors
    val sites by protection.allowedSites.collectAsStateWithLifecycle()
    var input by remember { mutableStateOf("") }
    val normalized = HostRules.normalize(input.removePrefix("https://").removePrefix("http://").substringBefore('/'))
    val valid = HostRules.isValidHostname(normalized)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.allowed_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.allowed_warning), style = MaterialTheme.typography.bodySmall, color = c.warning)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        label = { Text(stringResource(R.string.allowed_add_hint)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { protection.allowSite(normalized); input = "" }, enabled = valid) {
                        Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.allowed_add))
                    }
                }
                if (sites.isEmpty()) {
                    Text(stringResource(R.string.allowed_empty), style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
                } else {
                    LazyColumn(Modifier.heightIn(max = 240.dp)) {
                        items(sites.sorted(), key = { it }) { site ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(site, style = MaterialTheme.typography.bodyMedium.merge(NumberStyle), color = c.textPrimary, modifier = Modifier.weight(1f))
                                IconButton(onClick = { protection.removeAllowedSite(site) }) {
                                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.allowed_remove, site), tint = c.textSecondary)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) } },
    )
}

/** The protection dashboard: switch, real counters, this site's setting, and block-list status. */
@Composable
fun ProtectionSheet(currentHost: String?, onDismiss: () -> Unit) {
    val c = Deeper.colors
    val protection = LocalContext.current.deeperApp.protection
    val scope = rememberCoroutineScope()
    val enabled by protection.enabled.collectAsStateWithLifecycle()
    val stats by protection.stats.collectAsStateWithLifecycle()
    val allowed by protection.allowedSites.collectAsStateWithLifecycle()
    val status by protection.filterStatus.collectAsStateWithLifecycle()
    val update by protection.updateState.collectAsStateWithLifecycle()
    var showAllowed by remember { mutableStateOf(false) }
    val siteAllowed = currentHost != null && HostRules.matches(currentHost, allowed)

    DeeperSheet(onDismiss = onDismiss) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Shield, contentDescription = null, tint = if (enabled) c.secondary else c.textMuted, modifier = Modifier.size(28.dp))
            Spacer(Modifier.size(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.protection_title), style = MaterialTheme.typography.titleLarge, color = c.textPrimary)
                Text(
                    stringResource(if (enabled) R.string.protection_on else R.string.protection_off),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (enabled) c.secondary else c.textSecondary,
                )
            }
            DeeperSwitch(enabled) { protection.setEnabled(it) }
        }
        Panel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth()) {
                    ProtectionCounter(stats.ads, stringResource(R.string.protection_ads), Icons.Rounded.Block, Modifier.weight(1f))
                    ProtectionCounter(stats.trackers, stringResource(R.string.protection_trackers), Icons.Rounded.VisibilityOff, Modifier.weight(1f))
                    ProtectionCounter(stats.popups, stringResource(R.string.protection_popups), Icons.Rounded.Layers, Modifier.weight(1f))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.protection_counted_note), style = MaterialTheme.typography.bodySmall, color = c.textSecondary, modifier = Modifier.weight(1f))
                    TextButton(onClick = { protection.resetStats() }) { Text(stringResource(R.string.protection_reset)) }
                }
            }
        }
        if (currentHost != null) {
            Panel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.protection_this_site), style = MaterialTheme.typography.labelMedium, color = c.textSecondary)
                            Text(currentHost, style = MaterialTheme.typography.titleSmall.merge(NumberStyle), color = c.textPrimary)
                        }
                        Text(stringResource(R.string.protection_allow_site), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                        Spacer(Modifier.size(8.dp))
                        DeeperSwitch(siteAllowed) { on ->
                            if (on) protection.allowSite(currentHost) else protection.removeAllowedSite(HostRules.normalize(currentHost))
                        }
                    }
                    if (siteAllowed) {
                        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.Warning, contentDescription = null, tint = c.warning, modifier = Modifier.size(18.dp))
                            Text(stringResource(R.string.protection_site_bypassed), style = MaterialTheme.typography.bodySmall, color = c.warning)
                        }
                    }
                }
            }
        }
        Panel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.filters_title), style = MaterialTheme.typography.titleSmall, color = c.textPrimary)
                Text(stringResource(R.string.filters_builtin, status.builtInDomains), style = MaterialTheme.typography.bodySmall.merge(NumberStyle), color = c.textSecondary)
                Text(
                    if (status.downloadedDomains > 0) stringResource(R.string.filters_downloaded, status.downloadedDomains, ProtectionManager.LIST_NAME)
                    else stringResource(R.string.filters_no_download),
                    style = MaterialTheme.typography.bodySmall.merge(NumberStyle),
                    color = c.textSecondary,
                )
                Text(filterUpdatedText(status), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                FilterUpdateButton(update) { scope.launch { protection.updateFilterList() } }
            }
        }
        OutlinedButton(onClick = { showAllowed = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(stringResource(R.string.allowed_manage, allowed.size))
        }
        Text(stringResource(R.string.protection_limits), style = MaterialTheme.typography.bodySmall, color = c.textMuted)
    }
    if (showAllowed) AllowedSitesDialog(protection) { showAllowed = false }
}
