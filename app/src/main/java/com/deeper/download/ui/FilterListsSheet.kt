package com.deeper.download.ui

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deeper.download.R
import com.deeper.download.browser.ListStatus
import com.deeper.download.browser.ProtectionManager
import com.deeper.download.core.ListUpdateOutcome
import com.deeper.download.core.UpdateSummary
import com.deeper.download.core.summarizeUpdate
import com.deeper.download.core.validateFilterListUrl

/**
 * The filter-list manager (Settings → Privacy): every list with its switch,
 * freshness and rule count, "update all", and adding/removing custom lists.
 * The bundled seed lists are listed first and cannot be removed or switched
 * off.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilterListsSheet(protection: ProtectionManager, onDismiss: () -> Unit) {
    val c = Deeper.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val lists by protection.lists.collectAsStateWithLifecycle()
    val seeds by protection.seedLists.collectAsStateWithLifecycle()
    val updating = lists.any { it.updating }

    var summary by remember { mutableStateOf<UpdateSummary?>(null) }
    var wasUpdating by remember { mutableStateOf(false) }
    LaunchedEffect(updating) {
        if (wasUpdating && !updating) {
            summary = summarizeUpdate(lists.map { ListUpdateOutcome(it.list.name, ok = !it.failed) })
        }
        wasUpdating = updating
    }

    var newName by remember { mutableStateOf("") }
    var newUrl by remember { mutableStateOf("") }
    var addError by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = c.surface) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = DeeperTokens.Space16),
            verticalArrangement = Arrangement.spacedBy(DeeperTokens.Space12),
        ) {
            SheetHeader(stringResource(R.string.privacy_filter_lists), onClose = onDismiss)

            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { summary = null; protection.updateNow() }, enabled = !updating) {
                    Text(stringResource(if (updating) R.string.protection_updating else R.string.protection_update_now))
                }
                if (summary != null) {
                    Text(
                        stringResource(R.string.lists_update_result, summary!!.updatedCount, summary!!.failedNames.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (summary!!.allOk) c.textSecondary else c.error,
                        modifier = Modifier.padding(start = DeeperTokens.Space12),
                    )
                }
            }
            if (summary != null && summary!!.failedNames.isNotEmpty()) {
                Text(
                    summary!!.failedNames.joinToString(", "),
                    style = MaterialTheme.typography.bodySmall,
                    color = c.error,
                )
            }

            seeds.forEach { status -> SeedRow(status) }
            lists.forEach { status ->
                DownloadableRow(
                    status = status,
                    onToggle = { protection.setListEnabled(status.list.id, it) },
                    onRemove = if (status.custom) ({ protection.removeCustomList(status.list.id) }) else null,
                )
            }

            Spacer(Modifier.height(DeeperTokens.Space4))
            Text(stringResource(R.string.lists_add_title), style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
            OutlinedTextField(
                value = newName,
                onValueChange = { newName = it },
                label = { Text(stringResource(R.string.lists_add_name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = newUrl,
                onValueChange = { newUrl = it; addError = false },
                label = { Text(stringResource(R.string.lists_add_url)) },
                singleLine = true,
                isError = addError,
                modifier = Modifier.fillMaxWidth(),
            )
            if (addError) {
                Text(stringResource(R.string.lists_add_error), style = MaterialTheme.typography.bodySmall, color = c.error)
            }
            Button(
                onClick = {
                    val created = protection.addCustomList(newName, newUrl)
                    if (created == null) {
                        addError = true
                    } else {
                        newName = ""
                        newUrl = ""
                        addError = false
                    }
                },
                enabled = validateFilterListUrl(newUrl) != null,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.lists_add))
            }
            Spacer(Modifier.height(DeeperTokens.Space16))
        }
    }
}

@Composable
private fun SeedRow(status: ListStatus) {
    val c = Deeper.colors
    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(DeeperTokens.Space12), verticalArrangement = Arrangement.spacedBy(DeeperTokens.Space2)) {
            Text(status.list.name, style = MaterialTheme.typography.bodyLarge, color = c.textPrimary)
            Row(horizontalArrangement = Arrangement.spacedBy(DeeperTokens.Space8)) {
                Text(stringResource(R.string.lists_bundled), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                Text(
                    stringResource(R.string.protection_rules, status.ruleLines),
                    style = MaterialTheme.typography.bodySmall.merge(NumberStyle),
                    color = c.textSecondary,
                )
            }
        }
    }
}

@Composable
private fun DownloadableRow(status: ListStatus, onToggle: (Boolean) -> Unit, onRemove: (() -> Unit)?) {
    val c = Deeper.colors
    // The freshness text and the rule count are laid out as separate
    // values, never joined into one meta string. The Switch keeps the
    // sheet's existing control; its position is the enabled indicator
    // and the freshness line says in words whether the list is usable.
    val statusText = when {
        status.updating -> stringResource(R.string.protection_updating)
        status.failed -> stringResource(R.string.protection_update_failed)
        status.updatedAt == 0L -> stringResource(R.string.protection_never_updated)
        else -> stringResource(
            R.string.protection_updated_at,
            DateUtils.getRelativeTimeSpanString(status.updatedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString(),
        )
    }
    val rulesText = if (!status.updating && !status.failed && status.updatedAt != 0L) {
        stringResource(R.string.protection_rules, status.ruleLines)
    } else {
        null
    }
    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(DeeperTokens.Space12), verticalArrangement = Arrangement.spacedBy(DeeperTokens.Space4)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(status.list.name, style = MaterialTheme.typography.bodyLarge, color = c.textPrimary, modifier = Modifier.weight(1f))
                Switch(checked = status.enabled, onCheckedChange = onToggle)
            }
            Text(
                status.list.url,
                style = MaterialTheme.typography.bodySmall,
                color = c.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (status.failed) c.error else c.textSecondary,
                    modifier = Modifier.weight(1f),
                )
                if (rulesText != null) {
                    Text(
                        rulesText,
                        style = MaterialTheme.typography.bodySmall.merge(NumberStyle),
                        color = c.textSecondary,
                    )
                }
                if (onRemove != null) {
                    TextButton(onClick = onRemove) { Text(stringResource(R.string.protection_remove)) }
                }
            }
        }
    }
}
