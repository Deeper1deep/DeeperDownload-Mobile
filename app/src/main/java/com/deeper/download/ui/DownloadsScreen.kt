package com.deeper.download.ui

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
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
import androidx.lifecycle.viewmodel.compose.viewModel
import com.deeper.download.R
import com.deeper.download.core.FileCategory
import com.deeper.download.core.Format
import com.deeper.download.core.formatDownloadsJson
import com.deeper.download.core.formatLinksTxt
import com.deeper.download.engine.DownloadItem
import com.deeper.download.engine.DownloadStatus
import com.deeper.download.platform.FileActions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.deeper.download.core.NotificationPermissionAction
import com.deeper.download.core.notificationPermissionAction
import com.deeper.download.deeperApp

@Composable
fun errorText(code: String?, wifiOnlyBlocked: Boolean = false): String {
    // D18: when third-party-cookie blocking is on, a 403/401 carries the hint that the setting
    // may be why the CDN's auth cookie was never stored. No behaviour change to the setting.
    val appSettings by LocalContext.current.deeperApp.settings.settings.collectAsStateWithLifecycle()
    val info = com.deeper.download.core.failureInfoFor(
        code,
        wifiOnlyBlocked = wifiOnlyBlocked,
        thirdPartyCookiesBlocked = appSettings.blockThirdPartyCookies,
    )
    val base = when (info.message) {
        com.deeper.download.core.FailureMessage.NO_NETWORK -> stringResource(R.string.error_network)
        com.deeper.download.core.FailureMessage.STORAGE_FULL -> stringResource(R.string.error_storage)
        com.deeper.download.core.FailureMessage.LINK_EXPIRED -> stringResource(R.string.error_link_expired)
        com.deeper.download.core.FailureMessage.WIFI_ONLY_BLOCKED -> stringResource(R.string.error_wifi_only)
        com.deeper.download.core.FailureMessage.NOT_FOUND -> stringResource(R.string.error_http_404)
        com.deeper.download.core.FailureMessage.RATE_LIMITED -> stringResource(R.string.error_rate_limited)
        com.deeper.download.core.FailureMessage.SERVER_ERROR -> stringResource(R.string.error_server_error, info.httpCode)
        com.deeper.download.core.FailureMessage.HTTP_ERROR -> stringResource(R.string.error_http, info.httpCode)
        com.deeper.download.core.FailureMessage.STREAM_ERROR -> stringResource(R.string.error_stream)
        com.deeper.download.core.FailureMessage.SIGN_IN_REQUIRED -> stringResource(R.string.error_sign_in_required)
        com.deeper.download.core.FailureMessage.HTTP_REFUSED -> stringResource(R.string.error_http_refused, info.httpCode)
        com.deeper.download.core.FailureMessage.TLS_ERROR -> stringResource(R.string.error_tls)
        com.deeper.download.core.FailureMessage.DNS_ERROR -> stringResource(R.string.error_dns)
        com.deeper.download.core.FailureMessage.TIMEOUT_ERROR -> stringResource(R.string.error_timeout)
        com.deeper.download.core.FailureMessage.MERGE_FAILED -> stringResource(R.string.error_merge_failed)
        com.deeper.download.core.FailureMessage.QUALITY_GONE -> stringResource(R.string.error_quality_gone)
        com.deeper.download.core.FailureMessage.UNKNOWN -> stringResource(R.string.error_unknown)
    }
    return if (info.thirdPartyCookiesBlocked) {
        "$base — ${stringResource(R.string.error_third_party_cookies_hint)}"
    } else {
        base
    }
}

@Composable
fun DownloadsScreen(
    vm: DownloadsViewModel,
    listState: LazyListState,
    snackbar: SnackbarHostState,
    onAddLink: () -> Unit,
    onOpenDetails: (Long) -> Unit,
    onOpenFiles: () -> Unit = {},
    torrentVm: TorrentViewModel = viewModel(),
) {
    val all by vm.items.collectAsStateWithLifecycle()
    val visible by vm.visible.collectAsStateWithLifecycle()
    val history by vm.speedHistory.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val selection by vm.selection.collectAsStateWithLifecycle()
    val groupMode by vm.groupMode.collectAsStateWithLifecycle()
    val sortMode by vm.sortMode.collectAsStateWithLifecycle()
    var showViewOptions by remember { mutableStateOf(false) }
    val organized by vm.organized.collectAsStateWithLifecycle()
    var searching by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<Set<Long>?>(null) }
    val torrentItems by torrentVm.items.collectAsStateWithLifecycle()
    var torrentDetailsHash by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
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

    // ---- Export (links .txt / data .json, via the system document creator) ----

    var pendingExport by remember { mutableStateOf<String?>(null) }

    fun writeExport(uri: android.net.Uri, content: String) {
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(content.toByteArray()) }
                        ?: throw java.io.IOException("no output stream")
                }.isSuccess
            }
            if (!ok) say(context.getString(R.string.export_failed))
        }
    }

    val exportTxtLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val content = pendingExport
        pendingExport = null
        if (uri != null && content != null) writeExport(uri, content)
    }
    val exportJsonLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val content = pendingExport
        pendingExport = null
        if (uri != null && content != null) writeExport(uri, content)
    }

    fun export(items: List<DownloadItem>, json: Boolean) {
        pendingExport = if (json) formatDownloadsJson(items) else formatLinksTxt(items)
        if (json) exportJsonLauncher.launch("deeper-downloads.json") else exportTxtLauncher.launch("deeper-links.txt")
    }

    Column(Modifier.fillMaxSize()) {
        NotificationPermissionBanner(vm)

        when {
            selection.isNotEmpty() -> SelectionBar(
                count = selection.size,
                onClear = vm::clearSelection,
                onSelectAll = vm::selectAllVisible,
                onPause = { vm.pause(selection); vm.clearSelection() },
                onResume = { vm.resume(selection); vm.clearSelection() },
                onDelete = { confirmDelete = selection },
                onExportLinks = { export(all.filter { it.id in selection }, json = false) },
                onExportJson = { export(all.filter { it.id in selection }, json = true) },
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
                onExportLinks = { export(all, json = false) },
                onExportJson = { export(all, json = true) },
                onOpenFiles = onOpenFiles,
            )
        }

        if (all.isEmpty() && filter != DownloadFilter.TORRENTS) {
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
                item(key = "filters") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { FilterRow(filter, vm::setFilter) }
                        if (filter != DownloadFilter.TORRENTS) {
                            IconButton(onClick = { showViewOptions = true }) {
                                Icon(
                                    Icons.Rounded.Tune,
                                    contentDescription = stringResource(R.string.view_options_title),
                                    tint = Deeper.colors.textSecondary,
                                )
                            }
                        }
                    }
                }
                if (filter == DownloadFilter.TORRENTS) {
                    item(key = "torrent-banners") { TorrentBanners(torrentVm) }
                    if (torrentItems.isEmpty()) {
                        item(key = "torrent-empty") {
                            EmptyState(
                                title = stringResource(R.string.torrent_empty_title),
                                body = stringResource(R.string.torrent_empty),
                                modifier = Modifier.height(260.dp),
                            )
                        }
                    }
                    items(torrentItems, key = { it.record.infoHash }) { tItem ->
                        TorrentCard(
                            item = tItem,
                            torrentVm = torrentVm,
                            onShowDetails = { torrentDetailsHash = it },
                            onMessage = { res -> say(context.getString(res)) },
                        )
                    }
                }
                if (visible.isEmpty() && filter != DownloadFilter.TORRENTS) {
                    item(key = "empty") {
                        EmptyState(
                            title = stringResource(R.string.empty_filtered_title),
                            body = stringResource(R.string.empty_filtered_body),
                            modifier = Modifier.height(260.dp),
                        )
                    }
                }
                if (filter != DownloadFilter.TORRENTS && groupMode == GroupMode.NONE) {
                    items(organized.firstOrNull()?.items.orEmpty(), key = { it.id }) { item ->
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
                            onCopyLink = {
                                clipboard.setText(androidx.compose.ui.text.AnnotatedString(item.url))
                                say(context.getString(R.string.snack_link_copied))
                            },
                        )
                    }
                } else if (filter != DownloadFilter.TORRENTS) {
                    organized.forEach { section ->
                        item(key = "section-" + (section.statusGroup?.name ?: section.category?.name ?: "")) {
                            SectionHeader(section)
                        }
                        items(section.items, key = { it.id }) { item ->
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
                                onCopyLink = {
                                    clipboard.setText(androidx.compose.ui.text.AnnotatedString(item.url))
                                    say(context.getString(R.string.snack_link_copied))
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    torrentDetailsHash?.let { hash ->
        torrentItems.firstOrNull { it.record.infoHash == hash }?.let { tItem ->
            TorrentDetailsSheet(item = tItem, onDismiss = { torrentDetailsHash = null })
        }
    }

    if (showViewOptions) {
        ViewOptionsSheet(
            groupMode = groupMode,
            sortMode = sortMode,
            onGroup = vm::setGroupMode,
            onSort = vm::setSortMode,
            onDismiss = { showViewOptions = false },
        )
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
private fun TopHeader(
    onSearch: () -> Unit,
    onPauseAll: () -> Unit,
    onResumeAll: () -> Unit,
    onExportLinks: () -> Unit,
    onExportJson: () -> Unit,
    onOpenFiles: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val c = Deeper.colors
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            DeeperLogo(32.dp)
            Spacer(Modifier.size(10.dp))
            Text("Deeper", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
            Spacer(Modifier.weight(1f))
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
                        text = { Text(stringResource(R.string.menu_export_links)) },
                        leadingIcon = { Icon(Icons.Rounded.Share, null) },
                        onClick = { menu = false; onExportLinks() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.menu_export_json)) },
                        leadingIcon = { Icon(Icons.Rounded.Share, null) },
                        onClick = { menu = false; onExportJson() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.menu_file_manager)) },
                        leadingIcon = { Icon(Icons.Rounded.FolderOpen, null) },
                        onClick = { menu = false; onOpenFiles() },
                    )
                }
            }
        }
        Text(
            stringResource(R.string.nav_downloads),
            style = MaterialTheme.typography.headlineLarge,
            color = c.textPrimary,
            modifier = Modifier.padding(top = 4.dp, end = 8.dp),
        )
    }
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
    onExportLinks: () -> Unit,
    onExportJson: () -> Unit,
) {
    val c = Deeper.colors
    var exportMenu by remember { mutableStateOf(false) }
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
        Box {
            IconButton(onClick = { exportMenu = true }) {
                Icon(Icons.Rounded.Share, contentDescription = stringResource(R.string.menu_export_links), tint = c.textSecondary)
            }
            DropdownMenu(expanded = exportMenu, onDismissRequest = { exportMenu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.menu_export_links)) },
                    onClick = { exportMenu = false; onExportLinks() },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.menu_export_json)) },
                    onClick = { exportMenu = false; onExportJson() },
                )
            }
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.action_delete), tint = c.error)
        }
    }
}

@Composable
private fun SummaryCard(items: List<DownloadItem>, history: List<Long>) {
    val c = Deeper.colors
    val running = items.filter { it.status == DownloadStatus.DOWNLOADING }
    val speed = running.sumOf { it.speedBps }
    val active = items.count { it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.SAVING }
    val queued = items.count { it.status == DownloadStatus.QUEUED || it.status == DownloadStatus.WAITING_NETWORK }
    val completed = items.count { it.status == DownloadStatus.COMPLETED }
    val failed = items.count { it.status == DownloadStatus.FAILED }
    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.summary_current_speed), style = MaterialTheme.typography.labelMedium, color = c.textSecondary)
            Text(
                Format.speed(speed),
                style = MaterialTheme.typography.headlineMedium.merge(NumberStyle),
                color = c.textPrimary,
            )
            Sparkline(history)
            Row(Modifier.fillMaxWidth()) {
                Counter(active, stringResource(R.string.summary_active), Modifier.weight(1f))
                Counter(queued, stringResource(R.string.summary_queued), Modifier.weight(1f))
                Counter(completed, stringResource(R.string.summary_completed), Modifier.weight(1f))
                Counter(failed, stringResource(R.string.summary_failed), Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun Counter(value: Int, label: String, modifier: Modifier) {
    val c = Deeper.colors
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value.toString(), style = MaterialTheme.typography.titleLarge.merge(NumberStyle), color = c.textPrimary)
        Text(label, style = MaterialTheme.typography.labelSmall, color = c.textSecondary)
    }
}

@Composable
private fun FilterRow(selected: DownloadFilter, onSelect: (DownloadFilter) -> Unit) {
    val c = Deeper.colors
    val labels = listOf(
        DownloadFilter.ALL to R.string.filter_all,
        DownloadFilter.ACTIVE to R.string.filter_active,
        DownloadFilter.COMPLETED to R.string.filter_completed,
        DownloadFilter.FAILED to R.string.filter_failed,
        DownloadFilter.VIDEOS to R.string.filter_videos,
        DownloadFilter.TORRENTS to R.string.filter_torrents,
    )
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 2.dp)) {
        items(labels, key = { it.first.name }) { (filter, label) ->
            FilterChip(
                selected = selected == filter,
                onClick = { onSelect(filter) },
                label = { Text(stringResource(label)) },
                colors = deeperChipColors(),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ViewOptionsSheet(
    groupMode: GroupMode,
    sortMode: SortMode,
    onGroup: (GroupMode) -> Unit,
    onSort: (SortMode) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = Deeper.colors
    val sheetState = rememberModalBottomSheetState()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 32.dp)) {
            Text(
                stringResource(R.string.view_options_title),
                style = MaterialTheme.typography.titleMedium,
                color = c.textPrimary,
            )
            Spacer(Modifier.height(12.dp))
            ViewRow(groupMode, sortMode, onGroup, onSort)
        }
    }
}

@Composable
private fun ViewRow(
    groupMode: GroupMode,
    sortMode: SortMode,
    onGroup: (GroupMode) -> Unit,
    onSort: (SortMode) -> Unit,
) {
    Column {
        ChipLine(
            stringResource(R.string.view_group_title),
            listOf(
                GroupMode.NONE to R.string.group_none,
                GroupMode.STATUS to R.string.group_by_status,
                GroupMode.TYPE to R.string.group_by_type,
            ),
            groupMode, onGroup,
        )
        ChipLine(
            stringResource(R.string.view_sort_title),
            listOf(
                SortMode.DATE to R.string.sort_date,
                SortMode.NAME to R.string.sort_name,
                SortMode.SIZE to R.string.sort_size,
            ),
            sortMode, onSort,
        )
    }
}

@Composable
private fun <T> ChipLine(label: String, options: List<Pair<T, Int>>, selected: T, onSelect: (T) -> Unit) {
    val c = Deeper.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = c.textSecondary, modifier = Modifier.width(64.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(options, key = { it.first.toString() }) { (value, labelRes) ->
                FilterChip(
                    selected = value == selected,
                    onClick = { onSelect(value) },
                    label = { Text(stringResource(labelRes)) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = c.primaryContainer,
                        selectedLabelColor = c.onPrimaryContainer,
                        labelColor = c.textSecondary,
                    ),
                )
            }
        }
    }
}

@Composable
private fun SectionHeader(section: DownloadSection) {
    val c = Deeper.colors
    val label = when {
        section.statusGroup != null -> stringResource(
            when (section.statusGroup) {
                StatusGroup.ACTIVE -> R.string.summary_active
                StatusGroup.QUEUED -> R.string.summary_queued
                StatusGroup.COMPLETED -> R.string.summary_completed
                StatusGroup.FAILED -> R.string.group_failed
            },
        )
        section.category != null -> stringResource(
            when (section.category) {
                FileCategory.VIDEO -> R.string.cat_video
                FileCategory.AUDIO -> R.string.cat_audio
                FileCategory.DOCUMENT -> R.string.cat_document
                FileCategory.IMAGE -> R.string.cat_image
                FileCategory.ARCHIVE -> R.string.cat_archive
                FileCategory.APK -> R.string.cat_apk
                FileCategory.TORRENT -> R.string.cat_torrent
                FileCategory.OTHER -> R.string.cat_other
            },
        )
        else -> ""
    }
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.titleSmall, color = c.textPrimary)
        Spacer(Modifier.size(8.dp))
        Text(section.items.size.toString(), style = MaterialTheme.typography.labelMedium.merge(NumberStyle), color = c.textMuted)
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
    onCopyLink: () -> Unit,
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
                    Text(
                        errorText(item.errorCode, wifiOnlyBlocked = item.holdReason != null),
                        style = MaterialTheme.typography.bodySmall,
                        color = c.error,
                    )
                    // Diagnostic detail (host + failing stage only, never
                    // the full URL): the HTTP code is part of the message
                    // above; this line says where it failed.
                    item.diagnostics?.let { diagnostics ->
                        val detail = listOfNotNull(diagnostics.host, diagnostics.stage).joinToString(" · ")
                        if (detail.isNotEmpty()) {
                            Text(detail, style = MaterialTheme.typography.bodySmall, color = c.error)
                        }
                    }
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
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.action_copy_link)) },
                                onClick = { menu = false; onCopyLink() },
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
        StatusChip(item.status)
        if (item.status == DownloadStatus.DOWNLOADING) {
            val meta = progressMetaText(item.downloadedBytes, item.totalBytes, item.speedBps)
            if (meta.isNotEmpty()) {
                Text(meta, style = MaterialTheme.typography.labelMedium.merge(NumberStyle), color = c.textSecondary)
            }
        }
    }
}

@Composable
internal fun DeleteDialog(items: List<DownloadItem>, onDismiss: () -> Unit, onConfirm: (deleteFile: Boolean) -> Unit) {
    val anyFinished = items.any { it.status == DownloadStatus.COMPLETED }
    var deleteFile by remember { mutableStateOf(false) }
    val title = when {
        items.size > 1 -> stringResource(R.string.delete_selected_title, items.size)
        anyFinished -> stringResource(R.string.delete_title_done)
        else -> stringResource(R.string.delete_title_active)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                Text(stringResource(if (anyFinished) R.string.delete_body_done else R.string.delete_body_active))
                if (anyFinished) {
                    Row(
                        Modifier.fillMaxWidth().clickable { deleteFile = !deleteFile }.padding(top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = deleteFile, onCheckedChange = { deleteFile = it })
                        Text(stringResource(R.string.delete_also_file), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(deleteFile && anyFinished) }) {
                Text(stringResource(R.string.action_delete), color = Deeper.colors.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.delete_keep)) }
        },
    )
}

/**
 * The notification-permission banner: shown only after the permission
 * was asked for and denied (the ask itself happens at the first
 * download, with an explanation). Re-asks while the system still
 * allows it; otherwise sends the user to the app settings.
 */
@Composable
private fun NotificationPermissionBanner(vm: DownloadsViewModel) {
    val c = Deeper.colors
    val context = LocalContext.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    var dismissed by remember { mutableStateOf(false) }
    var checks by remember { mutableStateOf(0) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        context.deeperApp.settings.update { it.copy(notificationAsked = true) }
        checks++
    }
    val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED
    val canAskAgain = (context as? Activity)?.let {
        ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.POST_NOTIFICATIONS)
    } ?: false
    val action = remember(settings.notificationAsked, granted, canAskAgain, checks) {
        notificationPermissionAction(Build.VERSION.SDK_INT, granted, settings.notificationAsked, canAskAgain)
    }
    if (dismissed || (action != NotificationPermissionAction.SHOW_DENIED_BANNER && action != NotificationPermissionAction.SHOW_SETTINGS_BANNER)) {
        return
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(MaterialTheme.shapes.medium).background(c.warning.copy(alpha = 0.12f)).padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.notif_banner_text),
            style = MaterialTheme.typography.bodyMedium,
            color = c.textPrimary,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = {
            if (action == NotificationPermissionAction.SHOW_DENIED_BANNER) {
                launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            }
        }) {
            Text(stringResource(if (action == NotificationPermissionAction.SHOW_DENIED_BANNER) R.string.notif_allow else R.string.notif_open_settings))
        }
        IconButton(onClick = { dismissed = true }) {
            Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.action_close), tint = c.textSecondary)
        }
    }
}
