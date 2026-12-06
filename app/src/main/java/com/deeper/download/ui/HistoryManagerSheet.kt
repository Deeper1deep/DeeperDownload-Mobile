package com.deeper.download.ui

import android.text.format.DateUtils
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
import com.deeper.download.core.ClearRange
import com.deeper.download.core.HistoryDayLabel
import com.deeper.download.core.dayStartMs
import com.deeper.download.core.groupHistoryByDay
import com.deeper.download.core.searchHistory
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * The history manager: search, entries grouped by day (Today / Yesterday /
 * date), tap to open, long-press to multi-select and delete, and clearing
 * by range. Grouping uses the device's time zone.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun HistoryManagerSheet(vm: BrowserViewModel, onDismiss: () -> Unit, onOpen: (String) -> Unit) {
    val c = Deeper.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val history by vm.history.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showClear by remember { mutableStateOf(false) }

    val now = remember { System.currentTimeMillis() }
    val offsetMinutes = remember { TimeZone.getDefault().getOffset(now) / 60_000 }
    val groups = remember(history, query, now) { groupHistoryByDay(searchHistory(history, query), now, offsetMinutes) }
    val dateFormat = remember { SimpleDateFormat("EEE, d MMM yyyy", Locale.getDefault()) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = c.surface) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = DeeperTokens.Space16)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.browser_history),
                    style = MaterialTheme.typography.titleLarge,
                    color = c.textPrimary,
                    modifier = Modifier.weight(1f),
                )
                if (history.isNotEmpty()) {
                    TextButton(onClick = { showClear = true }) { Text(stringResource(R.string.browser_clear_history)) }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.action_close), tint = c.textSecondary)
                }
            }
            DeeperTextField(
                value = query,
                onValueChange = { query = it },
                label = stringResource(R.string.search_hint),
                modifier = Modifier.fillMaxWidth(),
            )
            if (selected.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.history_selected_count, selected.size),
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { selected = emptySet() }) { Text(stringResource(R.string.action_cancel)) }
                    TextButton(
                        onClick = { vm.deleteHistoryEntries(selected); selected = emptySet() },
                    ) { Text(stringResource(R.string.history_delete_selected), color = c.error) }
                }
            }
            Spacer(Modifier.height(DeeperTokens.Space8))
            if (groups.isEmpty()) {
                Text(
                    stringResource(R.string.browser_history_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = c.textSecondary,
                    modifier = Modifier.padding(vertical = DeeperTokens.Space24),
                )
            } else {
                LazyColumn(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(DeeperTokens.Space2)) {
                    groups.forEach { group ->
                        item(key = "day-${group.dayIndex}") {
                            Text(
                                when (group.label) {
                                    HistoryDayLabel.TODAY -> stringResource(R.string.history_today)
                                    HistoryDayLabel.YESTERDAY -> stringResource(R.string.history_yesterday)
                                    HistoryDayLabel.EARLIER -> dateFormat.format(Date(dayStartMs(group.dayIndex, offsetMinutes)))
                                },
                                style = MaterialTheme.typography.titleSmall,
                                color = c.primary,
                                modifier = Modifier.padding(top = DeeperTokens.Space12, bottom = DeeperTokens.Space2),
                            )
                        }
                        items(group.entries, key = { it.url + it.visitedAt }) { entry ->
                            val isSelected = entry.url in selected
                            Column(
                                Modifier.fillMaxWidth()
                                    .combinedClickable(
                                        onClick = {
                                            if (selected.isNotEmpty()) {
                                                selected = if (isSelected) selected - entry.url else selected + entry.url
                                            } else {
                                                onOpen(entry.url)
                                            }
                                        },
                                        onLongClick = { selected = selected + entry.url },
                                    )
                                    .padding(vertical = DeeperTokens.Space6),
                            ) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    if (isSelected) {
                                        Icon(Icons.Rounded.Check, contentDescription = null, tint = c.primary, modifier = Modifier.size(DeeperTokens.IconMedium))
                                        Spacer(Modifier.width(DeeperTokens.Space4))
                                    }
                                    Text(
                                        entry.title,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = if (isSelected) c.primary else c.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                Text(entry.url, style = MaterialTheme.typography.bodySmall, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    DateUtils.getRelativeTimeSpanString(entry.visitedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = c.textMuted,
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(DeeperTokens.Space16))
        }
    }

    if (showClear) {
        ClearRangeDialog(
            onDismiss = { showClear = false },
            onClear = { range -> vm.clearHistoryRange(range); showClear = false },
        )
    }
}

/** The clear-history range choices. */
@Composable
private fun ClearRangeDialog(onDismiss: () -> Unit, onClear: (ClearRange) -> Unit) {
    var chosen by remember { mutableStateOf(ClearRange.ALL_TIME) }
    val labels = listOf(
        ClearRange.LAST_HOUR to stringResource(R.string.range_last_hour),
        ClearRange.TODAY to stringResource(R.string.range_today),
        ClearRange.LAST_7_DAYS to stringResource(R.string.range_last_7_days),
        ClearRange.ALL_TIME to stringResource(R.string.range_all_time),
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.browser_clear_history)) },
        text = {
            Column {
                labels.forEach { (range, label) ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = DeeperTokens.Space2),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = chosen == range, onClick = { chosen = range })
                        Text(label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onClear(chosen) }) { Text(stringResource(R.string.action_delete)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}
