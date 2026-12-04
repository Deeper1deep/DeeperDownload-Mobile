package com.deeper.download.ui

import android.content.ActivityNotFoundException
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deeper.download.R
import com.deeper.download.core.Format
import com.deeper.download.engine.DownloadItem
import com.deeper.download.engine.DownloadStatus
import com.deeper.download.platform.FileActions
import kotlinx.coroutines.launch

@Composable
fun errorText(code: String?): String = when {
    code == null -> stringResource(R.string.error_unknown)
    code == "http:404" -> stringResource(R.string.error_http_404)
    code.startsWith("http:") -> stringResource(R.string.error_http, code.removePrefix("http:").toIntOrNull() ?: 0)
    code == "network" -> stringResource(R.string.error_network)
    code == "storage" -> stringResource(R.string.error_storage)
    else -> stringResource(R.string.error_unknown)
}

@Composable
fun DownloadsScreen(
    vm: DownloadsViewModel,
    listState: LazyListState,
    snackbar: SnackbarHostState,
    onAddLink: () -> Unit,
    onOpenDetails: (Long) -> Unit,
    onOpenFiles: () -> Unit,
    online: Boolean,
) {
    val all by vm.items.collectAsStateWithLifecycle()
    val visible by vm.visible.collectAsStateWithLifecycle()
    val history by vm.speedHistory.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val selection by vm.selection.collectAsStateWithLifecycle()
    var searching by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<Set<Long>?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    fun say(text: String) {
        scope.launch { snackbar.showSnackbar(text) }
    }

    fun open(item: DownloadItem) {
        scope.launch {
            if (!vm.fileStillExists(item)) {
                say(context.getString(R.string.snack_file_missing))
                return@launch
            }
            val intent = FileActions.openIntent(context, item) ?: return@launch
            try {
                context.startActivity(intent)
            } catch (e: ActivityNotFoundException) {
                say(context.getString(R.string.snack_no_app))
            }
        }
    }

    fun share(item: DownloadItem) {
        scope.launch {
            if (!vm.fileStillExists(item)) {
                say(context.getString(R.string.snack_file_missing))
                return@launch
            }
            FileActions.shareIntent(context, item)?.let { context.startActivity(it) }
        }
    }

    Column(Modifier.fillMaxSize()) {
        when {
            selection.isNotEmpty() -> SelectionBar(
                count = selection.size,
                onClear = vm::clearSelection,
                onSelectAll = vm::selectAllVisible,
                onPause = { vm.pause(selection); vm.clearSelection() },
                onResume = { vm.resume(selection); vm.clearSelection() },
                onDelete = { confirmDelete = selection },
            )
            searching -> SearchBar(
                query = query,
                onQuery = vm::setQuery,
                onClose = { searching = false; vm.setQuery("") },
            )
            else -> TopHeader(
                onSearch = { searching = true },
                onPauseAll = vm::pauseAll,
                onResumeAll = vm::resumeAll,
                onOpenFiles = onOpenFiles,
            )
        }
        if (!online) OfflineBanner(stringResource(R.string.offline_banner))

        if (all.isEmpty()) {
            EmptyState(
                title = stringResource(R.string.empty_title),
                body = stringResource(R.string.empty_body),
            ) {
                androidx.compose.material3.Button(onClick = onAddLink) { Text(stringResource(R.string.action_add_link)) }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item(key = "summary") { SummaryCard(all, history) }
                item(key = "filters") { FilterRow(filter, vm::setFilter) }
                if (visible.isEmpty()) {
                    item(key = "empty") {
                        EmptyState(
                            title = stringResource(R.string.empty_filtered_title),
                            body = stringResource(R.string.empty_filtered_body),
                            modifier = Modifier.height(260.dp),
                        )
                    }
                }
                val groups = if (filter == DownloadFilter.ALL) groupByState(visible) else listOf(null to visible)
                groups.forEach { (group, list) ->
                    if (group != null) item(key = "group-${group.name}") { GroupHeader(group, list.size) }
                    items(list, key = { it.id }) { item ->
                        DownloadCard(
                            item = item,
                            selected = item.id in selection,
                            selectionMode = selection.isNotEmpty(),
                            onClick = { if (selection.isNotEmpty()) vm.toggleSelected(item.id) else onOpenDetails(item.id) },
                            onLongClick = { vm.toggleSelected(item.id) },
                            onPause = { vm.pause(listOf(item.id)) },
                            onResume = { vm.resume(listOf(item.id)) },
                            onRetry = { vm.retry(listOf(item.id)) },
                            onOpen = { open(item) },
                            onShare = { share(item) },
                            onDetails = { onOpenDetails(item.id) },
                            onDelete = { confirmDelete = setOf(item.id) },
                        )
                    }
                }
            }
        }
    }

    confirmDelete?.let { ids ->
        val chosen = all.filter { it.id in ids }
        DeleteDialog(
            items = chosen,
            onDismiss = { confirmDelete = null },
            onConfirm = { withFile ->
                vm.remove(ids, withFile)
                confirmDelete = null
            },
        )
    }
}

@Composable
private fun TopHeader(onSearch: () -> Unit, onPauseAll: () -> Unit, onResumeAll: () -> Unit, onOpenFiles: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val c = Deeper.colors
    AppHeader(title = stringResource(R.string.nav_downloads)) {
        IconButton(onClick = onSearch) {
            Icon(Icons.Rounded.Search, contentDescription = stringResource(R.string.action_search), tint = c.textSecondary)
        }
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.action_more), tint = c.textSecondary)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.menu_pause_all)) },
                    leadingIcon = { Icon(Icons.Rounded.Pause, null) },
                    onClick = { menu = false; onPauseAll() },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.menu_resume_all)) },
                    leadingIcon = { Icon(Icons.Rounded.PlayArrow, null) },
                    onClick = { menu = false; onResumeAll() },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.menu_file_manager)) },
                    leadingIcon = { Icon(Icons.Rounded.FolderOpen, null) },
                    onClick = { menu = false; onOpenFiles() },
                )
            }
        }
    }
}

private enum class StateGroup(val title: Int) {
    ACTIVE(R.string.group_active),
    WAITING(R.string.group_waiting),
    FAILED(R.string.group_failed),
    DONE(R.string.group_done),
}

private fun groupOf(item: DownloadItem) = when (item.status) {
    DownloadStatus.DOWNLOADING, DownloadStatus.SAVING -> StateGroup.ACTIVE
    DownloadStatus.QUEUED, DownloadStatus.WAITING_NETWORK, DownloadStatus.PAUSED -> StateGroup.WAITING
    DownloadStatus.FAILED -> StateGroup.FAILED
    DownloadStatus.COMPLETED -> StateGroup.DONE
}

private fun groupByState(list: List<DownloadItem>): List<Pair<StateGroup?, List<DownloadItem>>> =
    StateGroup.entries.mapNotNull { g -> list.filter { groupOf(it) == g }.takeIf { it.isNotEmpty() }?.let { g to it } }

@Composable
private fun GroupHeader(group: StateGroup, count: Int) {
    Text(
        stringResource(group.title, count),
        style = MaterialTheme.typography.titleSmall,
        color = Deeper.colors.textSecondary,
        modifier = Modifier.padding(start = 4.dp, top = 8.dp),
    )
}

@Composable
private fun SearchBar(query: String, onQuery: (String) -> Unit, onClose: () -> Unit) {
    val c = Deeper.colors
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onClose) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.action_close), tint = c.textSecondary)
        }
        TextField(
            value = query,
            onValueChange = onQuery,
            singleLine = true,
            placeholder = { Text(stringResource(R.string.search_hint)) },
            shape = RoundedCornerShape(14.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = c.surfaceVariant,
                unfocusedContainerColor = c.surfaceVariant,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
            modifier = Modifier.weight(1f).focusRequester(focus),
        )
    }
}

@Composable
private fun SelectionBar(
    count: Int,
    onClear: () -> Unit,
    onSelectAll: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onDelete: () -> Unit,
) {
    val c = Deeper.colors
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClear) {
            Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.action_clear_selection), tint = c.textSecondary)
        }
        Text(
            stringResource(R.string.selected_count, count),
            style = MaterialTheme.typography.titleMedium,
            color = c.textPrimary,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onSelectAll) {
            Icon(Icons.Rounded.SelectAll, contentDescription = stringResource(R.string.action_select_all), tint = c.textSecondary)
        }
        IconButton(onClick = onPause) {
            Icon(Icons.Rounded.Pause, contentDescription = stringResource(R.string.action_pause), tint = c.textSecondary)
        }
        IconButton(onClick = onResume) {
            Icon(Icons.Rounded.PlayArrow, contentDescription = stringResource(R.string.action_resume), tint = c.textSecondary)
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.action_delete), tint = c.error)
        }
    }
}

@Composable
private fun SummaryCard(items: List<DownloadItem>, history: List<Long>) {
    val c = Deeper.colors
    val speed = items.filter { it.status == DownloadStatus.DOWNLOADING }.sumOf { it.speedBps }
    val active = items.count { it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.SAVING }
    val queued = items.count { it.status == DownloadStatus.QUEUED || it.status == DownloadStatus.WAITING_NETWORK }
    val completed = items.count { it.status == DownloadStatus.COMPLETED }
    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.Bolt, contentDescription = null, tint = c.primary, modifier = Modifier.size(26.dp))
                        Text(
                            Format.speed(speed),
                            style = MaterialTheme.typography.headlineMedium.merge(NumberStyle),
                            color = c.textPrimary,
                            maxLines = 1,
                        )
                    }
                    Text(
                        stringResource(R.string.summary_current_speed),
                        style = MaterialTheme.typography.labelMedium,
                        color = c.textSecondary,
                    )
                }
                Sparkline(history, Modifier.weight(1f), height = 52.dp)
            }
            HorizontalDivider(color = c.border)
            Row(Modifier.fillMaxWidth()) {
                SummaryCounter(active, stringResource(R.string.summary_downloading), Icons.Rounded.Download, c.primary, Modifier.weight(1f))
                SummaryCounter(queued, stringResource(R.string.summary_queued), Icons.Rounded.Schedule, c.warning, Modifier.weight(1f))
                SummaryCounter(completed, stringResource(R.string.summary_completed), Icons.Rounded.CheckCircle, c.success, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun FilterRow(selected: DownloadFilter, onSelect: (DownloadFilter) -> Unit) {
    val c = Deeper.colors
    val labels = listOf(
        DownloadFilter.ALL to R.string.filter_all,
        DownloadFilter.ACTIVE to R.string.filter_active,
        DownloadFilter.COMPLETED to R.string.filter_completed,
        DownloadFilter.VIDEOS to R.string.filter_videos,
        DownloadFilter.TORRENTS to R.string.filter_torrents,
    )
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 2.dp)) {
        items(labels, key = { it.first.name }) { (filter, label) ->
            FilterChip(
                selected = selected == filter,
                onClick = { onSelect(filter) },
                label = { Text(stringResource(label)) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = c.primaryContainer,
                    selectedLabelColor = c.onPrimaryContainer,
                    labelColor = c.textSecondary,
                ),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DownloadCard(
    item: DownloadItem,
    selected: Boolean,
    selectionMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRetry: () -> Unit,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onDetails: () -> Unit,
    onDelete: () -> Unit,
) {
    val c = Deeper.colors
    val shape = MaterialTheme.shapes.large
    var menu by remember { mutableStateOf(false) }
    Box(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) c.primaryContainer else c.surface)
            .border(1.dp, if (selected) c.primary else c.border, shape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Row(Modifier.padding(start = 14.dp, top = 14.dp, bottom = 14.dp, end = 6.dp), verticalAlignment = Alignment.Top) {
            FileTypeBadge(item.category)
            Spacer(Modifier.size(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    item.fileName,
                    style = MaterialTheme.typography.titleMedium,
                    color = c.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (item.status != DownloadStatus.COMPLETED) {
                    val color = statusColor(item.status)
                    if (item.status == DownloadStatus.DOWNLOADING && item.totalBytes <= 0) {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                            color = color,
                            trackColor = c.surfaceVariant,
                        )
                    } else {
                        LinearProgressIndicator(
                            progress = { item.progress },
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                            color = color,
                            trackColor = c.surfaceVariant,
                            drawStopIndicator = {},
                        )
                    }
                }
                SizeLine(item)
                StatusLine(item)
                if (item.status == DownloadStatus.FAILED) {
                    Text(errorText(item.errorCode), style = MaterialTheme.typography.bodySmall, color = c.error)
                }
            }
            if (!selectionMode) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    when (item.status) {
                        DownloadStatus.DOWNLOADING, DownloadStatus.QUEUED, DownloadStatus.WAITING_NETWORK ->
                            CardAction(Icons.Rounded.Pause, R.string.action_pause, onPause)
                        DownloadStatus.PAUSED -> CardAction(Icons.Rounded.PlayArrow, R.string.action_resume, onResume)
                        DownloadStatus.FAILED -> CardAction(Icons.Rounded.Refresh, R.string.action_retry, onRetry)
                        DownloadStatus.COMPLETED -> CardAction(Icons.AutoMirrored.Rounded.OpenInNew, R.string.action_open, onOpen)
                        DownloadStatus.SAVING -> Spacer(Modifier.size(48.dp))
                    }
                    Box {
                        IconButton(onClick = { menu = true }) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.action_more), tint = c.textSecondary)
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.action_details)) },
                                onClick = { menu = false; onDetails() },
                            )
                            if (item.status == DownloadStatus.COMPLETED) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.action_share)) },
                                    leadingIcon = { Icon(Icons.Rounded.Share, null) },
                                    onClick = { menu = false; onShare() },
                                )
                            }
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(if (item.status == DownloadStatus.COMPLETED) R.string.action_delete else R.string.action_cancel),
                                    )
                                },
                                leadingIcon = { Icon(Icons.Rounded.Delete, null) },
                                onClick = { menu = false; onDelete() },
                            )
                        }
                    }
                }
            } else {
                Spacer(Modifier.size(8.dp))
            }
        }
    }
}

@Composable
private fun CardAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: Int, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(icon, contentDescription = stringResource(label), tint = Deeper.colors.primary)
    }
}

@Composable
private fun SizeLine(item: DownloadItem) {
    val c = Deeper.colors
    val text = when {
        item.status == DownloadStatus.COMPLETED && item.totalBytes > 0 -> Format.bytes(item.totalBytes)
        item.totalBytes > 0 -> {
            val pct = (item.progress * 100).toInt()
            "${Format.bytes(item.downloadedBytes)} / ${Format.bytes(item.totalBytes)} · $pct%"
        }
        item.downloadedBytes > 0 -> Format.bytes(item.downloadedBytes)
        else -> ""
    }
    if (text.isNotEmpty()) {
        Text(text, style = MaterialTheme.typography.bodySmall.merge(NumberStyle), color = c.textSecondary)
    }
}

@Composable
private fun StatusLine(item: DownloadItem) {
    val c = Deeper.colors
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(statusLabel(item.status)),
            style = MaterialTheme.typography.labelMedium,
            color = statusColor(item.status),
        )
        if (item.status == DownloadStatus.DOWNLOADING && item.speedBps > 0) {
            val eta = Format.etaSeconds(item.downloadedBytes, item.totalBytes, item.speedBps)
            val meta = Format.speed(item.speedBps) + if (eta >= 0) " · " + Format.eta(eta) else ""
            Text("· $meta", style = MaterialTheme.typography.labelMedium.merge(NumberStyle), color = c.textSecondary)
            if (item.activeConnections > 1) {
                Icon(Icons.Rounded.Group, contentDescription = stringResource(R.string.details_connections), tint = c.textSecondary, modifier = Modifier.size(14.dp))
                Text(item.activeConnections.toString(), style = MaterialTheme.typography.labelMedium.merge(NumberStyle), color = c.textSecondary)
            }
        }
    }
}

@Composable
fun DeleteDialog(items: List<DownloadItem>, onDismiss: () -> Unit, onConfirm: (deleteFile: Boolean) -> Unit) {
    val anyFinished = items.any { it.status == DownloadStatus.COMPLETED }
    val title = when {
        items.size > 1 -> stringResource(R.string.delete_selected_title, items.size)
        anyFinished -> stringResource(R.string.delete_title_done)
        else -> stringResource(R.string.delete_title_active)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(stringResource(if (anyFinished) R.string.delete_body_done else R.string.delete_body_active)) },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                if (anyFinished) {
                    TextButton(onClick = { onConfirm(true) }) {
                        Text(stringResource(R.string.delete_with_file), color = Deeper.colors.error)
                    }
                    TextButton(onClick = { onConfirm(false) }) { Text(stringResource(R.string.delete_remove_only)) }
                } else {
                    TextButton(onClick = { onConfirm(false) }) {
                        Text(stringResource(R.string.action_cancel), color = Deeper.colors.error)
                    }
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.delete_keep)) }
            }
        },
    )
}
