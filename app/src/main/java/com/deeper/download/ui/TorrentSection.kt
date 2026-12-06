package com.deeper.download.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.deeper.download.R
import com.deeper.download.core.FileCategory
import com.deeper.download.core.Format
import com.deeper.download.torrent.TorrentExportPlan
import com.deeper.download.torrent.TorrentItem
import com.deeper.download.torrent.TorrentPhase
import kotlinx.coroutines.launch

/** The label shown on a torrent's state chip. */
fun torrentPhaseLabel(phase: TorrentPhase): Int = when (phase) {
    TorrentPhase.FETCHING_METADATA -> R.string.torrent_phase_metadata
    TorrentPhase.CHECKING -> R.string.torrent_phase_checking
    TorrentPhase.DOWNLOADING -> R.string.status_downloading
    TorrentPhase.PAUSED -> R.string.status_paused
    TorrentPhase.EXPORTING -> R.string.torrent_phase_exporting
    TorrentPhase.COMPLETED -> R.string.status_completed
    TorrentPhase.ERROR -> R.string.status_failed
}

private fun torrentPhaseTone(phase: TorrentPhase): DeeperStatusTone = when (phase) {
    TorrentPhase.DOWNLOADING, TorrentPhase.EXPORTING -> DeeperStatusTone.Info
    TorrentPhase.COMPLETED -> DeeperStatusTone.Success
    TorrentPhase.ERROR -> DeeperStatusTone.Error
    TorrentPhase.CHECKING, TorrentPhase.FETCHING_METADATA -> DeeperStatusTone.Warning
    TorrentPhase.PAUSED -> DeeperStatusTone.Neutral
}

/** The banners above the torrent list: engine failure and the Wi-Fi-only block. */
@Composable
fun TorrentBanners(torrentVm: TorrentViewModel) {
    val startError by torrentVm.startError.collectAsStateWithLifecycle()
    val wifiBlocked by torrentVm.wifiBlocked.collectAsStateWithLifecycle()
    Column(verticalArrangement = Arrangement.spacedBy(DeeperTokens.Space8)) {
        if (startError != null) {
            DeeperInfoBanner(
                text = stringResource(R.string.torrent_engine_error),
                tone = DeeperStatusTone.Error,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (wifiBlocked) {
            DeeperInfoBanner(
                text = stringResource(R.string.torrent_wifi_blocked),
                tone = DeeperStatusTone.Warning,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** One torrent row: name, phase chip, progress, speed/ETA and peers/seeds while live, and its actions. */
@Composable
fun TorrentCard(
    item: TorrentItem,
    torrentVm: TorrentViewModel,
    onShowDetails: (String) -> Unit,
    onMessage: (Int) -> Unit,
) {
    val c = Deeper.colors
    val record = item.record
    val clipboard = LocalClipboardManager.current
    var menu by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }

    DeeperCard(onClick = { onShowDetails(record.infoHash) }) {
        Row(
            Modifier.padding(
                start = DeeperTokens.Space12,
                top = DeeperTokens.Space12,
                bottom = DeeperTokens.Space12,
                end = DeeperTokens.Space6,
            ),
            verticalAlignment = Alignment.Top,
        ) {
            FileTypeBadge(FileCategory.TORRENT)
            Spacer(Modifier.size(DeeperTokens.Space12))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(DeeperTokens.Space6)) {
                Text(record.name, style = MaterialTheme.typography.titleMedium, color = c.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(DeeperTokens.Space6), verticalAlignment = Alignment.CenterVertically) {
                    DeeperStatusChip(
                        text = stringResource(torrentPhaseLabel(record.phase)),
                        tone = torrentPhaseTone(record.phase),
                    )
                    val peersText = item.live?.let { stringResource(R.string.torrent_peers_seeds, it.peers, it.seeds) }
                    val meta = torrentMetaLine(item, peersText)
                    if (meta.isNotEmpty()) {
                        Text(meta, style = MaterialTheme.typography.labelMedium.merge(NumberStyle), color = c.textSecondary)
                    }
                }
                if (record.phase != TorrentPhase.COMPLETED) {
                    val progress = if (record.phase == TorrentPhase.EXPORTING && record.totalBytes > 0) {
                        (item.exportedBytes.toFloat() / record.totalBytes).coerceIn(0f, 1f)
                    } else {
                        record.progress
                    }
                    DeeperProgressBar(progress = progress)
                }
                val sizes = when {
                    record.totalBytes > 0 -> "${Format.bytes(record.doneBytes)} / ${Format.bytes(record.totalBytes)}"
                    record.doneBytes > 0 -> Format.bytes(record.doneBytes)
                    else -> ""
                }
                if (sizes.isNotEmpty()) {
                    Text(sizes, style = MaterialTheme.typography.bodySmall.merge(NumberStyle), color = c.textSecondary)
                }
                if (record.phase == TorrentPhase.ERROR && record.errorMessage != null) {
                    Text(record.errorMessage, style = MaterialTheme.typography.bodySmall, color = c.error)
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                when (record.phase) {
                    TorrentPhase.FETCHING_METADATA, TorrentPhase.CHECKING, TorrentPhase.DOWNLOADING ->
                        IconButton(onClick = { torrentVm.pause(record.infoHash) }) {
                            Icon(Icons.Rounded.Pause, contentDescription = stringResource(R.string.action_pause), tint = c.primary)
                        }
                    TorrentPhase.PAUSED, TorrentPhase.ERROR ->
                        IconButton(onClick = { torrentVm.resume(record.infoHash) }) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = stringResource(R.string.action_resume), tint = c.primary)
                        }
                    TorrentPhase.COMPLETED ->
                        IconButton(onClick = { if (!torrentVm.openExported(item)) onMessage(R.string.snack_file_missing) }) {
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = stringResource(R.string.action_open), tint = c.primary)
                        }
                    TorrentPhase.EXPORTING -> Spacer(Modifier.size(MinTouch))
                }
                Box {
                    IconButton(onClick = { menu = true }) {
                        Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.action_more), tint = c.textSecondary)
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_details)) },
                            onClick = { menu = false; onShowDetails(record.infoHash) },
                        )
                        if (record.magnet != null) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.torrent_copy_magnet)) },
                                onClick = {
                                    menu = false
                                    clipboard.setText(AnnotatedString(record.magnet))
                                    onMessage(R.string.snack_link_copied)
                                },
                            )
                        }
                        if (record.phase == TorrentPhase.COMPLETED) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.torrent_open_folder)) },
                                onClick = { menu = false; if (!torrentVm.openExported(item)) onMessage(R.string.snack_file_missing) },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_delete)) },
                            onClick = { menu = false; confirmRemove = true },
                        )
                    }
                }
            }
        }
    }

    if (confirmRemove) {
        TorrentRemoveDialog(
            item = item,
            onDismiss = { confirmRemove = false },
            onConfirm = { deleteExported ->
                torrentVm.remove(record.infoHash, deleteExported)
                confirmRemove = false
            },
        )
    }
}

/** "Speed · ETA · peers/seeds" for a live torrent; empty when there is nothing to say. */
private fun torrentMetaLine(item: TorrentItem, peersText: String?): String {
    val parts = ArrayList<String>()
    if (item.record.phase == TorrentPhase.DOWNLOADING || item.record.phase == TorrentPhase.FETCHING_METADATA) {
        if (item.speed > 0) {
            var speed = Format.speed(item.speed)
            val eta = item.etaSeconds
            if (eta != null) speed += " · " + Format.eta(eta)
            parts += speed
        }
        if (peersText != null) parts += peersText
    }
    return parts.joinToString("  ")
}

/** The remove confirmation. Unfinished torrents always lose their partial files (the engine's rule). */
@Composable
fun TorrentRemoveDialog(item: TorrentItem, onDismiss: () -> Unit, onConfirm: (Boolean) -> Unit) {
    val completed = item.record.phase == TorrentPhase.COMPLETED
    var deleteFiles by remember { mutableStateOf(false) }
    // The confirm action: for a completed torrent the checkbox decides whether
    // the exported files go too; for an unfinished one the argument stays
    // false exactly as before (its partial files are deleted by the engine).
    val confirmOnlyTask = completed && !deleteFiles
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.torrent_remove_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(DeeperTokens.Space12)) {
                Text(stringResource(if (completed) R.string.torrent_remove_body_done else R.string.torrent_remove_body_active))
                if (completed) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = MinTouch)
                            .clickable(role = Role.Checkbox, onClick = { deleteFiles = !deleteFiles }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = deleteFiles, onCheckedChange = { deleteFiles = it })
                        Text(
                            stringResource(R.string.torrent_remove_with_files),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Deeper.colors.textPrimary,
                            modifier = Modifier.padding(start = DeeperTokens.Space8),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(if (completed) deleteFiles else false) }) {
                Text(
                    stringResource(if (confirmOnlyTask) R.string.torrent_remove_task_only else R.string.torrent_remove_with_files),
                    color = if (confirmOnlyTask) Deeper.colors.textPrimary else Deeper.colors.error,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.delete_keep)) }
        },
    )
}

/** Everything known about one torrent, in a sheet. */
@Composable
fun TorrentDetailsSheet(item: TorrentItem, onDismiss: () -> Unit) {
    val c = Deeper.colors
    val record = item.record
    DeeperSheet(onDismiss = onDismiss, skipPartial = true) {
        SheetHeader(title = stringResource(R.string.torrent_details_title), onClose = onDismiss)
        Text(record.name, style = MaterialTheme.typography.titleLarge, color = c.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        DeeperStatusChip(
            text = stringResource(torrentPhaseLabel(record.phase)),
            tone = torrentPhaseTone(record.phase),
        )
        DetailLine(stringResource(R.string.torrent_hash), record.infoHash)
        DetailLine(
            stringResource(R.string.torrent_total_size),
            if (record.totalBytes > 0) Format.bytes(record.totalBytes) else stringResource(R.string.details_unknown_size),
        )
        DetailLine(stringResource(R.string.torrent_downloaded), Format.bytes(record.doneBytes))
        item.live?.let { live ->
            DetailLine(stringResource(R.string.torrent_peers), live.peers.toString())
            DetailLine(stringResource(R.string.torrent_seeds), live.seeds.toString())
        }
        DetailLine(
            stringResource(R.string.torrent_save_path),
            record.exportedPath ?: ("Download/" + TorrentExportPlan.ROOT + "/" + TorrentExportPlan.folderName(record)),
        )
        if (record.phase == TorrentPhase.ERROR && record.errorMessage != null) {
            Text(record.errorMessage, style = MaterialTheme.typography.bodyMedium, color = c.error)
        }
        if (record.files.isNotEmpty()) {
            Text(stringResource(R.string.torrent_files), style = MaterialTheme.typography.titleSmall, color = c.textPrimary, modifier = Modifier.padding(top = DeeperTokens.Space6))
            record.files.forEach { file ->
                Row(Modifier.fillMaxWidth()) {
                    Text(file.path, style = MaterialTheme.typography.bodyMedium, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text(Format.bytes(file.size), style = MaterialTheme.typography.bodySmall.merge(NumberStyle), color = c.textSecondary)
                }
            }
        }
        Spacer(Modifier.height(DeeperTokens.Space16))
        Spacer(Modifier.navigationBarsPadding())
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    val c = Deeper.colors
    Column(verticalArrangement = Arrangement.spacedBy(DeeperTokens.Space2)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = c.textSecondary)
        Text(value, style = MaterialTheme.typography.bodyMedium.merge(NumberStyle), color = c.textPrimary)
    }
}

/** The whole torrent tab: banners, the list, and the details sheet, with its own snackbar. */
@Composable
fun TorrentListScreen(torrentVm: TorrentViewModel) {
    val c = Deeper.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val items by torrentVm.items.collectAsStateWithLifecycle()
    var detailsHash by remember { mutableStateOf<String?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    val downloadsVm: DownloadsViewModel = viewModel()

    fun say(res: Int) {
        scope.launch { snackbar.showSnackbar(context.getString(res)) }
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = DeeperTokens.Space16, end = DeeperTokens.Space16, top = DeeperTokens.Space12, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "banners") { TorrentBanners(torrentVm) }
            if (items.isEmpty()) {
                item(key = "empty") {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = DeeperTokens.Space40),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(DeeperTokens.Space12),
                    ) {
                        DeeperLogo(72.dp)
                        Text(
                            stringResource(R.string.torrent_empty_title),
                            style = MaterialTheme.typography.titleLarge,
                            color = c.textPrimary,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            stringResource(R.string.torrent_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = c.textSecondary,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
            items(items, key = { it.record.infoHash }) { item ->
                TorrentCard(item, torrentVm, onShowDetails = { detailsHash = it }, onMessage = ::say)
            }
        }
        FloatingActionButton(
            onClick = { showAdd = true },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(DeeperTokens.Space16),
            containerColor = c.primary,
            contentColor = c.onPrimary,
        ) {
            Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.torrent_add))
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }

    if (showAdd) {
        AddLinkSheet(
            vm = downloadsVm,
            initialUrl = "",
            onDismiss = { showAdd = false },
            onStarted = { showAdd = false },
            torrentVm = torrentVm,
        )
    }

    detailsHash?.let { hash ->
        items.firstOrNull { it.record.infoHash == hash }?.let { item ->
            TorrentDetailsSheet(item, onDismiss = { detailsHash = null })
        } ?: run { detailsHash = null }
    }
}
