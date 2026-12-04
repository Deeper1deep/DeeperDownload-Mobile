package com.deeper.download.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deeper.download.R
import com.deeper.download.core.Format
import com.deeper.download.torrent.TorrentAddResult
import com.deeper.download.torrent.TorrentItem
import com.deeper.download.torrent.TorrentState
import kotlinx.coroutines.launch

private fun stateLabel(s: TorrentState): Int = when (s) {
    TorrentState.DOWNLOADING -> R.string.tstate_downloading
    TorrentState.PAUSED -> R.string.tstate_paused
    TorrentState.SEEDING -> R.string.tstate_seeding
    TorrentState.QUEUED -> R.string.tstate_queued
    TorrentState.CHECKING -> R.string.tstate_checking
    TorrentState.FINISHED -> R.string.tstate_finished
    TorrentState.ERROR -> R.string.tstate_error
}

@Composable
private fun stateColor(s: TorrentState): Color {
    val c = Deeper.colors
    return when (s) {
        TorrentState.DOWNLOADING, TorrentState.CHECKING -> c.primary
        TorrentState.SEEDING, TorrentState.FINISHED -> c.success
        TorrentState.ERROR -> c.error
        TorrentState.PAUSED, TorrentState.QUEUED -> c.textSecondary
    }
}

@Composable
fun TorrentScreen(
    vm: TorrentViewModel,
    online: Boolean,
    onOpenDetails: (Long) -> Unit,
    onAdd: () -> Unit,
    onImportFile: () -> Unit,
) {
    val c = Deeper.colors
    val all by vm.items.collectAsStateWithLifecycle()
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val shown = all.filter { query.isBlank() || it.name.contains(query, ignoreCase = true) }.sortedByDescending { it.createdAt }

    Column(Modifier.fillMaxSize()) {
        if (searching) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { searching = false; query = "" }) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_close), tint = c.textSecondary)
                }
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    placeholder = { Text(stringResource(R.string.torrent_search_hint)) },
                    modifier = Modifier.weight(1f),
                )
            }
        } else {
            AppHeader(title = stringResource(R.string.nav_torrent)) {
                if (all.isNotEmpty()) {
                    IconButton(onClick = { searching = true }) {
                        Icon(Icons.Rounded.Search, stringResource(R.string.action_search), tint = c.textSecondary)
                    }
                }
                IconButton(onClick = onAdd) {
                    Icon(DeeperIcons.Magnet, stringResource(R.string.torrent_add_magnet), tint = c.primary)
                }
                IconButton(onClick = onImportFile) {
                    Icon(Icons.Rounded.FolderOpen, stringResource(R.string.torrent_open_file), tint = c.textSecondary)
                }
            }
        }
        if (!online) OfflineBanner(stringResource(R.string.offline_banner))
        if (!vm.engineAvailable) EngineNotice()

        if (all.isEmpty()) {
            TorrentEmpty(onAdd, onImportFile)
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val active = shown.filterNot { it.isDone }
                val done = shown.filter { it.isDone }
                if (active.isNotEmpty()) {
                    item(key = "h-active") { Text(stringResource(R.string.torrent_group_active, active.size), style = MaterialTheme.typography.titleSmall, color = c.textSecondary, modifier = Modifier.padding(start = 4.dp)) }
                    items(active, key = { it.id }) { TorrentCard(it) { onOpenDetails(it.id) } }
                }
                if (done.isNotEmpty()) {
                    item(key = "h-done") { Text(stringResource(R.string.torrent_group_done, done.size), style = MaterialTheme.typography.titleSmall, color = c.textSecondary, modifier = Modifier.padding(start = 4.dp, top = 8.dp)) }
                    items(done, key = { it.id }) { TorrentCard(it) { onOpenDetails(it.id) } }
                }
                if (shown.isEmpty()) {
                    item { EmptyState(stringResource(R.string.empty_filtered_title), stringResource(R.string.empty_filtered_body), Modifier.heightIn(min = 240.dp)) }
                }
            }
        }
    }
}

/** Tells the truth about what this build can do with torrents. */
@Composable
private fun EngineNotice() {
    val c = Deeper.colors
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clip(MaterialTheme.shapes.medium).background(c.primaryContainer).padding(12.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Rounded.Info, null, tint = c.primary, modifier = Modifier.size(20.dp))
        Text(stringResource(R.string.torrent_engine_missing), style = MaterialTheme.typography.bodySmall, color = c.onPrimaryContainer)
    }
}

@Composable
private fun TorrentEmpty(onAdd: () -> Unit, onImportFile: () -> Unit) {
    val c = Deeper.colors
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(104.dp).clip(CircleShape).background(c.primaryContainer), contentAlignment = Alignment.Center) {
            Icon(DeeperIcons.Magnet, contentDescription = null, tint = c.primary, modifier = Modifier.size(56.dp))
        }
        Text(stringResource(R.string.torrent_empty_title), style = MaterialTheme.typography.titleLarge, color = c.textPrimary, textAlign = TextAlign.Center)
        Text(stringResource(R.string.torrent_empty_body), style = MaterialTheme.typography.bodyMedium, color = c.textSecondary, textAlign = TextAlign.Center)
        PrimaryButton(stringResource(R.string.torrent_add_magnet), onAdd, Modifier.fillMaxWidth(), icon = DeeperIcons.Magnet)
        OutlinedButton(onClick = onImportFile, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Icon(Icons.Rounded.FolderOpen, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(8.dp))
            Text(stringResource(R.string.torrent_open_file))
        }
    }
}

@Composable
private fun TorrentCard(item: TorrentItem, onClick: () -> Unit) {
    val c = Deeper.colors
    val shape = MaterialTheme.shapes.large
    Row(
        Modifier.fillMaxWidth().clip(shape).background(c.surface).border(1.dp, c.border, shape).clickable(onClick = onClick).padding(14.dp),
        verticalAlignment = Alignment.Top,
    ) {
        FileTypeBadge(com.deeper.download.core.FileCategory.TORRENT)
        Spacer(Modifier.size(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(item.name, style = MaterialTheme.typography.titleMedium, color = c.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (item.totalBytes > 0 && !item.isDone) {
                LinearProgressIndicator(
                    progress = { item.progress },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 6.dp, max = 6.dp).clip(MaterialTheme.shapes.extraSmall),
                    color = stateColor(item.state), trackColor = c.surfaceVariant, drawStopIndicator = {},
                )
            }
            Text(
                if (item.totalBytes > 0) "${Format.bytes(item.downloadedBytes)} / ${Format.bytes(item.totalBytes)} · ${(item.progress * 100).toInt()}%"
                else stringResource(R.string.details_unknown_size),
                style = MaterialTheme.typography.bodySmall.merge(NumberStyle), color = c.textSecondary,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                StatusPill(stringResource(stateLabel(item.state)), stateColor(item.state))
                if (item.state == TorrentState.DOWNLOADING || item.state == TorrentState.SEEDING) {
                    SpeedChip(Icons.Rounded.ArrowDownward, Format.speed(item.downSpeedBps))
                    SpeedChip(Icons.Rounded.ArrowUpward, Format.speed(item.upSpeedBps))
                }
                if (item.seeders >= 0) Text("${item.seeders}/${item.leechers.coerceAtLeast(0)}", style = MaterialTheme.typography.labelMedium.merge(NumberStyle), color = c.textSecondary)
                if (item.etaSeconds >= 0 && item.state == TorrentState.DOWNLOADING) Text(Format.eta(item.etaSeconds), style = MaterialTheme.typography.labelMedium.merge(NumberStyle), color = c.textSecondary)
            }
        }
    }
}

@Composable
private fun SpeedChip(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    val c = Deeper.colors
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        Icon(icon, null, tint = c.textSecondary, modifier = Modifier.size(14.dp))
        Text(text, style = MaterialTheme.typography.labelMedium.merge(NumberStyle), color = c.textSecondary)
    }
}

// ---- Add sheet ----

/** Add a magnet link or a .torrent file. Shows what was read before anything is saved. */
@Composable
fun TorrentAddSheet(vm: TorrentViewModel, initialMagnet: String, snackbar: SnackbarHostState, onDismiss: () -> Unit, onPickFile: () -> Unit) {
    val c = Deeper.colors
    val input by vm.input.collectAsStateWithLifecycle()
    var text by rememberSaveable { mutableStateOf(initialMagnet) }
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current

    LaunchedEffect(text) { if (input !is TorrentInput.Ready || text.isNotBlank()) vm.onMagnetText(text) }

    DeeperSheet(onDismiss = { vm.reset(); onDismiss() }, skipPartial = true) {
        Text(stringResource(R.string.torrent_add_title), style = MaterialTheme.typography.titleLarge, color = c.textPrimary)
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            label = { Text(stringResource(R.string.torrent_magnet_label)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            textStyle = MaterialTheme.typography.bodyMedium.merge(NumberStyle),
            maxLines = 3,
            trailingIcon = { TextButton(onClick = { clipboard.getText()?.text?.let { text = it.trim() } }) { Text(stringResource(R.string.add_paste)) } },
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedButton(onClick = onPickFile, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Icon(Icons.Rounded.FolderOpen, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(8.dp))
            Text(stringResource(R.string.torrent_open_file))
        }
        when (val s = input) {
            TorrentInput.Empty -> Unit
            TorrentInput.Invalid -> Text(stringResource(R.string.torrent_invalid_magnet), style = MaterialTheme.typography.bodyMedium, color = c.error)
            TorrentInput.UnreadableFile -> Text(stringResource(R.string.torrent_invalid_file), style = MaterialTheme.typography.bodyMedium, color = c.error)
            is TorrentInput.Ready -> {
                Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(c.surfaceVariant).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(s.meta.name, style = MaterialTheme.typography.titleSmall, color = c.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOfNotNull(
                            if (s.meta.totalBytes > 0) Format.bytes(s.meta.totalBytes) else stringResource(R.string.details_unknown_size),
                            if (s.meta.files.isNotEmpty()) stringResource(R.string.torrent_files_count, s.meta.files.size) else null,
                            stringResource(R.string.torrent_trackers_count, s.meta.trackers.size),
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall.merge(NumberStyle), color = c.textSecondary,
                    )
                }
                PrimaryButton(
                    stringResource(R.string.torrent_add_confirm), modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        val result = vm.addCurrent()
                        val msg = if (result is TorrentAddResult.Duplicate) R.string.torrent_duplicate else R.string.torrent_added
                        scope.launch { snackbar.showSnackbar(context.getString(msg)) }
                        onDismiss()
                    },
                )
            }
        }
    }
}

// ---- Details ----

@Composable
fun TorrentDetailsScreen(vm: TorrentViewModel, id: Long, onBack: () -> Unit) {
    val c = Deeper.colors
    val all by vm.items.collectAsStateWithLifecycle()
    val item = all.firstOrNull { it.id == id }
    var confirmRemove by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    BackHandler(onBack = onBack)
    if (item == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    Column(Modifier.fillMaxSize().background(c.background)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back), tint = c.textPrimary) }
            Text(stringResource(R.string.torrent_details_title), style = MaterialTheme.typography.titleLarge, color = c.textPrimary, modifier = Modifier.weight(1f))
            IconButton(onClick = { confirmRemove = true }) { Icon(Icons.Rounded.Delete, stringResource(R.string.torrent_remove), tint = c.error) }
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FileTypeBadge(com.deeper.download.core.FileCategory.TORRENT, 56.dp)
                Spacer(Modifier.size(12.dp))
                Column {
                    Text(item.name, style = MaterialTheme.typography.titleLarge, color = c.textPrimary)
                    StatusPill(stringResource(stateLabel(item.state)), stateColor(item.state))
                }
            }
            Panel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (item.totalBytes > 0) {
                        LinearProgressIndicator(
                            progress = { item.progress }, modifier = Modifier.fillMaxWidth().heightIn(min = 8.dp, max = 8.dp).clip(MaterialTheme.shapes.extraSmall),
                            color = stateColor(item.state), trackColor = c.surfaceVariant, drawStopIndicator = {},
                        )
                    }
                    Row(Modifier.fillMaxWidth()) {
                        LabeledValue(stringResource(R.string.details_progress), if (item.totalBytes > 0) "${(item.progress * 100).toInt()}%" else "—", Modifier.weight(1f))
                        LabeledValue(stringResource(R.string.details_size), if (item.totalBytes > 0) Format.bytes(item.totalBytes) else stringResource(R.string.details_unknown_size), Modifier.weight(1f))
                    }
                    Row(Modifier.fillMaxWidth()) {
                        LabeledValue(stringResource(R.string.torrent_down_speed), Format.speed(item.downSpeedBps), Modifier.weight(1f))
                        LabeledValue(stringResource(R.string.torrent_up_speed), Format.speed(item.upSpeedBps), Modifier.weight(1f))
                    }
                    Row(Modifier.fillMaxWidth()) {
                        LabeledValue(stringResource(R.string.torrent_seeds), if (item.seeders >= 0) item.seeders.toString() else "—", Modifier.weight(1f))
                        LabeledValue(stringResource(R.string.torrent_peers), if (item.leechers >= 0) item.leechers.toString() else "—", Modifier.weight(1f))
                    }
                }
            }
            if (!vm.engineAvailable) EngineNoticeInline()

            DetailBlock(stringResource(R.string.torrent_save_location)) { LtrText("Download/Deeper/Torrents") }
            DetailBlock(stringResource(R.string.torrent_info_hash)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LtrText(item.infoHash, Modifier.weight(1f))
                    IconButton(onClick = { clipboard.setText(AnnotatedString(item.infoHash)) }) { Icon(Icons.Rounded.ContentCopy, stringResource(R.string.action_copy), tint = c.textSecondary) }
                }
            }
            if (item.pieceCount > 0) {
                DetailBlock(stringResource(R.string.torrent_pieces)) {
                    LtrText(stringResource(R.string.torrent_pieces_value, item.pieceCount, Format.bytes(item.pieceLength)))
                }
            }
            DetailBlock(stringResource(R.string.torrent_trackers)) {
                if (item.trackers.isEmpty()) Text(stringResource(R.string.torrent_no_trackers), style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
                item.trackers.forEach { LtrText(it) }
            }
            SectionTitle(stringResource(R.string.torrent_files))
            Panel(Modifier.fillMaxWidth()) {
                if (item.files.isEmpty()) {
                    Text(stringResource(R.string.torrent_files_pending), style = MaterialTheme.typography.bodyMedium, color = c.textSecondary, modifier = Modifier.padding(16.dp))
                } else {
                    Column {
                        item.files.forEachIndexed { index, f ->
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable { vm.setFileSelected(item.id, index, !f.selected) }.padding(end = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(f.selected, { vm.setFileSelected(item.id, index, it) }, colors = CheckboxDefaults.colors(checkedColor = c.primary))
                                Column(Modifier.weight(1f)) {
                                    LtrText(f.path, maxLines = 2)
                                    Text(Format.bytes(f.size), style = MaterialTheme.typography.bodySmall.merge(NumberStyle), color = c.textSecondary)
                                }
                            }
                            if (index < item.files.lastIndex) HorizontalDivider(color = c.border)
                        }
                    }
                }
            }
            Spacer(Modifier.size(16.dp))
        }
    }

    if (confirmRemove) {
        // Removing the task and deleting downloaded data are two separate, clearly named choices.
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text(stringResource(R.string.torrent_remove_title)) },
            text = {
                Text(
                    stringResource(R.string.torrent_remove_body) +
                        if (item.downloadedBytes == 0L) "\n\n" + stringResource(R.string.torrent_remove_nothing_downloaded) else "",
                )
            },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = { confirmRemove = false; vm.remove(setOf(item.id)); onBack() }) { Text(stringResource(R.string.torrent_remove_task_only)) }
                    if (item.downloadedBytes > 0L) {
                        TextButton(onClick = { confirmRemove = false; vm.remove(setOf(item.id)); onBack() }) {
                            Text(stringResource(R.string.torrent_remove_with_files), color = c.error)
                        }
                    }
                    TextButton(onClick = { confirmRemove = false }) { Text(stringResource(R.string.delete_keep)) }
                }
            },
        )
    }
}

@Composable
private fun EngineNoticeInline() = EngineNotice()

@Composable
private fun DetailBlock(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SectionTitle(title)
        Panel(Modifier.fillMaxWidth()) { Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { content() } }
    }
}

/** Hashes, URLs and paths always read left-to-right, aligned to the start of their own line. */
@Composable
fun LtrText(text: String, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) {
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
        Text(text, modifier = modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium.merge(NumberStyle), color = Deeper.colors.textPrimary, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
    }
}
