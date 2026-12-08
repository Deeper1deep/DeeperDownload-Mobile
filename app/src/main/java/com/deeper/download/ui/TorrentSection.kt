package com.deeper.download.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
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
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.deeper.download.R
import com.deeper.download.core.FileCategory
import com.deeper.download.core.Format
import com.deeper.download.core.NetworkGate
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

@Composable
private fun torrentPhaseColor(phase: TorrentPhase): Color {
    val c = Deeper.colors
    return when (phase) {
        TorrentPhase.DOWNLOADING -> c.primary
        TorrentPhase.COMPLETED -> c.success
        TorrentPhase.ERROR -> c.error
        TorrentPhase.EXPORTING -> c.info
        TorrentPhase.CHECKING, TorrentPhase.FETCHING_METADATA -> c.warning
        TorrentPhase.PAUSED -> c.textSecondary
    }
}

/** A small pill with the torrent's phase, in the style of the downloads status chip. */
@Composable
fun TorrentPhaseChip(phase: TorrentPhase) {
    val color = torrentPhaseColor(phase)
    Box(
        Modifier.clip(CircleShape).background(color.copy(alpha = TintAlpha.normal)).padding(horizontal = Spacing.sm, vertical = 2.dp),
    ) {
        Text(stringResource(torrentPhaseLabel(phase)), style = MaterialTheme.typography.labelSmall, color = color)
    }
}

/** The banners above the torrent list: engine failure and the Wi-Fi-only block. */
@Composable
fun TorrentBanners(torrentVm: TorrentViewModel) {
    val startError by torrentVm.startError.collectAsStateWithLifecycle()
    val wifiBlocked by torrentVm.wifiBlocked.collectAsStateWithLifecycle()
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        if (startError != null) {
            InfoBanner(stringResource(R.string.torrent_engine_error), tone = BannerTone.ERROR)
        }
        if (wifiBlocked) {
            InfoBanner(stringResource(R.string.torrent_wifi_blocked), tone = BannerTone.WARNING)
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
    DeeperCard(Modifier.fillMaxWidth(), onClick = { onShowDetails(record.infoHash) }) {
        Row(Modifier.padding(start = Spacing.lg, top = Spacing.lg, bottom = Spacing.md, end = Spacing.xs), verticalAlignment = Alignment.Top) {
            FileTypeBadge(FileCategory.TORRENT)
            Spacer(Modifier.size(Spacing.md))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(record.name, style = MaterialTheme.typography.titleMedium, color = c.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    TorrentPhaseChip(record.phase)
                    val peersText = item.live?.let { stringResource(R.string.torrent_peers_seeds, it.peers, it.seeds) }
                    val meta = when (item.held) {
                        NetworkGate.WIFI_ONLY -> stringResource(R.string.torrent_waiting_wifi)
                        NetworkGate.OFFLINE -> stringResource(R.string.torrent_waiting_network)
                        NetworkGate.OPEN -> torrentMetaLine(item, peersText)
                    }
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
                    val animatedProgress by animateFloatAsState(targetValue = progress, animationSpec = tween(400), label = "torrent-progress")
                    DeeperProgress(
                        progress = animatedProgress,
                        color = if (record.phase == TorrentPhase.DOWNLOADING) null else torrentPhaseColor(record.phase),
                    )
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
                    TorrentPhase.EXPORTING -> Spacer(Modifier.size(48.dp))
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
            var speed = "↓ " + Format.speed(item.speed)
            val eta = item.etaSeconds
            if (eta != null) speed += " · " + Format.eta(eta)
            parts += speed
        }
        val upload = item.live?.uploadRate ?: 0L
        if (upload > 0) parts += "↑ " + Format.speed(upload)
        if (peersText != null) parts += peersText
    }
    return parts.joinToString("  ")
}

/** The remove confirmation. Unfinished torrents always lose their partial files (the engine's rule). */
@Composable
fun TorrentRemoveDialog(item: TorrentItem, onDismiss: () -> Unit, onConfirm: (Boolean) -> Unit) {
    val completed = item.record.phase == TorrentPhase.COMPLETED
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Deeper.colors.surface,
        title = { Text(stringResource(R.string.torrent_remove_title)) },
        text = { Text(stringResource(if (completed) R.string.torrent_remove_body_done else R.string.torrent_remove_body_active)) },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                if (completed) {
                    TextButton(onClick = { onConfirm(false) }) { Text(stringResource(R.string.torrent_remove_task_only)) }
                }
                TextButton(onClick = { onConfirm(completed) }) {
                    Text(stringResource(R.string.torrent_remove_with_files), color = Deeper.colors.error)
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.delete_keep)) }
            }
        },
    )
}

/** Everything known about one torrent, in a sheet. */
@Composable
fun TorrentDetailsSheet(item: TorrentItem, onDismiss: () -> Unit) {
    val c = Deeper.colors
    val record = item.record
    DeeperSheet(onDismiss = onDismiss, skipPartial = true) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(record.name, style = MaterialTheme.typography.titleLarge, color = c.textPrimary, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.action_cancel)) }
            }
            TorrentPhaseChip(record.phase)
            DetailLine(stringResource(R.string.torrent_hash), record.infoHash)
            DetailLine(
                stringResource(R.string.torrent_total_size),
                if (record.totalBytes > 0) Format.bytes(record.totalBytes) else stringResource(R.string.details_unknown_size),
            )
            DetailLine(stringResource(R.string.torrent_downloaded), Format.bytes(record.doneBytes))
            item.live?.let { live ->
                DetailLine(stringResource(R.string.torrent_peers), live.peers.toString())
                DetailLine(stringResource(R.string.torrent_seeds), live.seeds.toString())
                DetailLine(stringResource(R.string.torrent_connections), live.connections.toString())
                DetailLine(stringResource(R.string.torrent_down_speed), Format.speed(item.speed))
                DetailLine(stringResource(R.string.torrent_up_speed), Format.speed(live.uploadRate))
                DetailLine(stringResource(R.string.torrent_uploaded), Format.bytes(live.uploadedBytes))
            }
            DetailLine(
                stringResource(R.string.torrent_save_path),
                record.exportedPath ?: ("Download/" + TorrentExportPlan.ROOT + "/" + TorrentExportPlan.folderName(record)),
            )
            if (record.phase == TorrentPhase.ERROR && record.errorMessage != null) {
                Text(record.errorMessage, style = MaterialTheme.typography.bodyMedium, color = c.error)
            }
            if (record.files.isNotEmpty()) {
                Text(stringResource(R.string.torrent_files), style = MaterialTheme.typography.titleSmall, color = c.textPrimary, modifier = Modifier.padding(top = Spacing.sm))
                record.files.forEach { file ->
                    Row(Modifier.fillMaxWidth()) {
                        Text(file.path, style = MaterialTheme.typography.bodyMedium, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text(Format.bytes(file.size), style = MaterialTheme.typography.bodySmall.merge(NumberStyle), color = c.textSecondary)
                    }
                }
            }
            Spacer(Modifier.height(Spacing.lg))
        }
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    val c = Deeper.colors
    Column {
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

    Column(Modifier.fillMaxSize()) {
    AppHeader(stringResource(R.string.nav_torrent))
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = Spacing.lg, end = Spacing.lg, top = Spacing.md, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            item(key = "banners") { TorrentBanners(torrentVm) }
            if (items.isNotEmpty()) {
                item(key = "overview") {
                    val activeCount = items.count { it.record.phase == TorrentPhase.DOWNLOADING || it.record.phase == TorrentPhase.FETCHING_METADATA || it.record.phase == TorrentPhase.CHECKING }
                    val doneCount = items.count { it.record.phase == TorrentPhase.COMPLETED }
                    HeroPanel(Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth()) {
                            SummaryCounter(items.size, stringResource(R.string.nav_torrent), DeeperIcons.Magnet, c.primary, Modifier.weight(1f))
                            SummaryCounter(activeCount, stringResource(R.string.summary_active), Icons.Rounded.Download, c.secondary, Modifier.weight(1f))
                            SummaryCounter(doneCount, stringResource(R.string.summary_completed), Icons.Rounded.CheckCircle, c.success, Modifier.weight(1f))
                        }
                    }
                }
            }
            if (items.isEmpty()) {
                item(key = "empty") {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = Spacing.xxl + Spacing.lg),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        DeeperLogo(size = 120.dp)
                        Spacer(Modifier.height(Spacing.lg))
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
                .padding(Spacing.lg),
            containerColor = c.primary,
            contentColor = Color.White,
            shape = RoundedCornerShape(Radii.lg),
        ) {
            Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.torrent_add))
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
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
