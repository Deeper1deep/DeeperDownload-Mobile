package com.deeper.download.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deeper.download.R
import com.deeper.download.core.Format
import com.deeper.download.engine.DownloadEvent
import com.deeper.download.engine.DownloadItem
import com.deeper.download.engine.DownloadStatus
import com.deeper.download.platform.FileActions
import com.deeper.download.platform.SettingsRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@Composable
private fun eventText(e: DownloadEvent): String = when (e.code) {
    DownloadEvent.ADDED -> stringResource(R.string.event_added)
    DownloadEvent.STARTED -> stringResource(R.string.event_started)
    DownloadEvent.PAUSED -> stringResource(R.string.event_paused)
    DownloadEvent.RESUMED -> stringResource(R.string.event_resumed)
    DownloadEvent.RETRY -> stringResource(R.string.event_retry) + (e.arg?.let { " ($it)" } ?: "")
    DownloadEvent.NETWORK_LOST -> stringResource(R.string.event_network_lost)
    DownloadEvent.WIFI_HOLD -> stringResource(R.string.event_wifi_hold)
    DownloadEvent.SAVE_FOLDER_FALLBACK -> stringResource(R.string.event_save_folder_fallback)
    DownloadEvent.FAILED -> stringResource(R.string.event_failed)
    DownloadEvent.COMPLETED -> stringResource(R.string.event_completed)
    else -> e.code
}

@Composable
fun DetailsScreen(
    vm: DownloadsViewModel,
    id: Long,
    onBack: () -> Unit,
) {
    val items by vm.items.collectAsStateWithLifecycle()
    val item = items.firstOrNull { it.id == id }
    BackHandler(onBack = onBack)
    // The item can disappear (removed elsewhere); leave quietly.
    LaunchedEffect(item == null) { if (item == null) onBack() }
    if (item == null) return

    val c = Deeper.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var confirmDelete by remember { mutableStateOf(false) }
    var showRename by remember { mutableStateOf(false) }

    // Speed samples collected while this page is open.
    val samples = remember { mutableStateListOf<Long>() }
    val currentSpeed by rememberUpdatedState(item.speedBps)
    val currentStatus by rememberUpdatedState(item.status)
    LaunchedEffect(Unit) {
        while (true) {
            if (currentStatus == DownloadStatus.DOWNLOADING) {
                samples.add(currentSpeed)
                if (samples.size > 60) samples.removeAt(0)
            }
            delay(1000)
        }
    }

    Scaffold(
        containerColor = c.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            DeeperHeader(title = stringResource(R.string.details_title), onBack = onBack)
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = DeeperTokens.Space16, vertical = DeeperTokens.Space8),
            verticalArrangement = Arrangement.spacedBy(DeeperTokens.Space12),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FileTypeBadge(item.category)
                Spacer(Modifier.size(DeeperTokens.Space12))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(DeeperTokens.Space4)) {
                    Text(item.fileName, style = MaterialTheme.typography.titleLarge, color = c.textPrimary, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    DeeperStatusChip(
                        text = stringResource(statusLabel(item.status)),
                        tone = when (item.status) {
                            DownloadStatus.COMPLETED -> DeeperStatusTone.Success
                            DownloadStatus.FAILED -> DeeperStatusTone.Error
                            DownloadStatus.WAITING_NETWORK -> DeeperStatusTone.Warning
                            DownloadStatus.PAUSED, DownloadStatus.QUEUED -> DeeperStatusTone.Neutral
                            else -> DeeperStatusTone.Info
                        },
                    )
                    holdReasonLabel(item.holdReason)?.let { res ->
                        DeeperInfoBanner(text = stringResource(res), tone = DeeperStatusTone.Warning)
                    }
                }
            }
            if (item.status == DownloadStatus.FAILED) {
                DeeperInfoBanner(text = errorText(item.errorCode), tone = DeeperStatusTone.Error)
            }

            Panel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(DeeperTokens.Space16), verticalArrangement = Arrangement.spacedBy(DeeperTokens.Space12)) {
                    val pct = if (item.status == DownloadStatus.COMPLETED) 100 else (item.progress * 100).toInt()
                    // Unknown totals omit the percentage entirely instead of
                    // showing a placeholder: the bar and the size line below
                    // already say what is known.
                    if (item.totalBytes > 0 || item.status == DownloadStatus.COMPLETED) {
                        Text(
                            "$pct%",
                            style = MaterialTheme.typography.headlineLarge.merge(NumberStyle),
                            color = c.textPrimary,
                        )
                    }
                    DeeperProgressBar(
                        progress = if (item.status == DownloadStatus.DOWNLOADING && item.totalBytes <= 0) {
                            null
                        } else if (item.status == DownloadStatus.COMPLETED) {
                            1f
                        } else {
                            item.progress
                        },
                        height = DeeperTokens.Space8,
                    )
                    val sizeText = if (item.totalBytes > 0) {
                        "${Format.bytes(item.downloadedBytes)} / ${Format.bytes(item.totalBytes)}"
                    } else {
                        Format.bytes(item.downloadedBytes) + " / " + stringResource(R.string.details_unknown_size)
                    }
                    Text(sizeText, style = MaterialTheme.typography.bodyMedium.merge(NumberStyle), color = c.textSecondary)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(DeeperTokens.Space12)) {
                        val eta = Format.etaSeconds(item.downloadedBytes, item.totalBytes, item.speedBps)
                        if (item.isRunning) {
                            LabeledValue(stringResource(R.string.details_speed), Format.speed(item.speedBps), Modifier.weight(1f))
                        }
                        if (item.status == DownloadStatus.DOWNLOADING && eta >= 0) {
                            LabeledValue(stringResource(R.string.details_eta), Format.eta(eta), Modifier.weight(1f))
                        }
                        LabeledValue(
                            stringResource(R.string.details_connections),
                            stringResource(R.string.details_connections_value, item.activeConnections, item.connections),
                            Modifier.weight(1f),
                        )
                    }
                }
            }

            if (item.status != DownloadStatus.COMPLETED) {
                Panel(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(DeeperTokens.Space16), verticalArrangement = Arrangement.spacedBy(DeeperTokens.Space8)) {
                        SectionTitle(stringResource(R.string.details_chart_title))
                        Sparkline(samples.toList(), height = DeeperTokens.Space40 + DeeperTokens.Space32)
                    }
                }
            }

            Panel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(DeeperTokens.Space16), verticalArrangement = Arrangement.spacedBy(DeeperTokens.Space12)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LabeledValue(stringResource(R.string.details_source), item.url, Modifier.weight(1f), numeric = false)
                        IconButton(onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("link", item.url))
                            scope.launch { snackbar.showSnackbar(context.getString(R.string.snack_link_copied)) }
                        }) { Icon(Icons.Rounded.ContentCopy, stringResource(R.string.action_copy), tint = c.textSecondary) }
                    }
                    LabeledValue(
                        stringResource(R.string.details_destination),
                        item.savedPath ?: stringResource(R.string.details_not_saved_yet),
                        numeric = false,
                    )
                    LabeledValue(
                        stringResource(R.string.details_resume_support),
                        stringResource(
                            when (item.resumable) {
                                true -> R.string.details_resume_yes
                                false -> R.string.details_resume_no
                                null -> R.string.details_resume_unknown
                            },
                        ),
                        numeric = false,
                    )
                    if (item.status != DownloadStatus.COMPLETED) {
                        Column(verticalArrangement = Arrangement.spacedBy(DeeperTokens.Space6)) {
                            SectionTitle(stringResource(R.string.details_speed_limit))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(DeeperTokens.Space8)) {
                                items(SettingsRepository.SPEED_LIMIT_OPTIONS, key = { it }) { limit ->
                                    FilterChip(
                                        selected = item.speedLimitBps == limit,
                                        onClick = { vm.setSpeedLimit(item.id, limit) },
                                        label = {
                                            Text(if (limit == 0L) stringResource(R.string.speed_unlimited) else Format.speed(limit))
                                        },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = c.primaryContainer,
                                            selectedLabelColor = c.onPrimaryContainer,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            ActionRow(vm, item, snackbar, onDelete = { confirmDelete = true }, onRename = { showRename = true })

            Panel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(DeeperTokens.Space16), verticalArrangement = Arrangement.spacedBy(DeeperTokens.Space8)) {
                    SectionTitle(stringResource(R.string.details_history))
                    val fmt = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
                    item.events.asReversed().forEach { e ->
                        Row(horizontalArrangement = Arrangement.spacedBy(DeeperTokens.Space8)) {
                            Text(fmt.format(Date(e.time)), style = MaterialTheme.typography.bodySmall.merge(NumberStyle), color = c.textMuted)
                            Text(eventText(e), style = MaterialTheme.typography.bodySmall, color = c.textPrimary)
                        }
                    }
                }
            }
            Spacer(Modifier.height(DeeperTokens.Space24))
        }
    }

    if (showRename && item.status == DownloadStatus.COMPLETED) {
        RenameDialog(
            currentName = item.fileName,
            onDismiss = { showRename = false },
            onConfirm = { newName ->
                showRename = false
                scope.launch {
                    when (vm.rename(item.id, newName)) {
                        null -> snackbar.showSnackbar(context.getString(R.string.snack_renamed))
                        "no_change" -> Unit
                        else -> snackbar.showSnackbar(context.getString(R.string.snack_rename_failed))
                    }
                }
            },
        )
    }

    if (confirmDelete) {
        val done = item.status == DownloadStatus.COMPLETED
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(if (done) R.string.delete_title_done else R.string.delete_title_active)) },
            text = { Text(stringResource(if (done) R.string.delete_body_done else R.string.delete_body_active)) },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    if (done) {
                        androidx.compose.material3.TextButton(onClick = { vm.remove(setOf(item.id), true) }) {
                            Text(stringResource(R.string.delete_with_file), color = c.error)
                        }
                        androidx.compose.material3.TextButton(onClick = { vm.remove(setOf(item.id), false) }) {
                            Text(stringResource(R.string.delete_remove_only))
                        }
                    } else {
                        androidx.compose.material3.TextButton(onClick = { vm.remove(setOf(item.id), false) }) {
                            Text(stringResource(R.string.action_cancel), color = c.error)
                        }
                    }
                    androidx.compose.material3.TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.delete_keep)) }
                }
            },
        )
    }
}

/** The rename dialog (D31): the user edits the stem; the extension is kept by the shared rename rules and is shown, not edited. */
@Composable
private fun RenameDialog(currentName: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    val c = Deeper.colors
    val dot = currentName.lastIndexOf('.')
    val stem = if (dot > 0) currentName.substring(0, dot) else currentName
    val ext = if (dot > 0) currentName.substring(dot + 1) else ""
    var text by remember(currentName) { mutableStateOf(stem) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rename_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(DeeperTokens.Space8)) {
                DeeperTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = stringResource(R.string.add_file_name),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (ext.isNotEmpty()) {
                    Text(
                        stringResource(R.string.rename_keeps_extension, ext),
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textSecondary,
                    )
                }
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(
                onClick = { onConfirm(text) },
                enabled = text.isNotBlank(),
            ) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

/** Only the actions that make sense for the current state are shown. */
@Composable
private fun ActionRow(vm: DownloadsViewModel, item: DownloadItem, snackbar: SnackbarHostState, onDelete: () -> Unit, onRename: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(DeeperTokens.Space8)) {
        when (item.status) {
            DownloadStatus.DOWNLOADING, DownloadStatus.QUEUED, DownloadStatus.WAITING_NETWORK ->
                Button(onClick = { vm.pause(listOf(item.id)) }, Modifier.weight(1f).heightIn(min = MinTouch)) { Text(stringResource(R.string.action_pause)) }
            DownloadStatus.PAUSED ->
                Button(onClick = { vm.resume(listOf(item.id)) }, Modifier.weight(1f).heightIn(min = MinTouch)) { Text(stringResource(R.string.action_resume)) }
            DownloadStatus.FAILED ->
                Button(onClick = { vm.retry(listOf(item.id)) }, Modifier.weight(1f).heightIn(min = MinTouch)) { Text(stringResource(R.string.action_retry)) }
            DownloadStatus.COMPLETED -> {
                Button(
                    onClick = {
                        scope.launch {
                            if (!vm.fileStillExists(item)) {
                                snackbar.showSnackbar(context.getString(R.string.snack_file_missing))
                                return@launch
                            }
                            val intent = FileActions.openIntent(context, item) ?: return@launch
                            try {
                                context.startActivity(intent)
                            } catch (e: android.content.ActivityNotFoundException) {
                                snackbar.showSnackbar(context.getString(R.string.snack_no_app))
                            }
                        }
                    },
                    Modifier.weight(1f).heightIn(min = MinTouch),
                ) { Text(stringResource(R.string.action_open)) }
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            if (vm.fileStillExists(item)) {
                                FileActions.shareIntent(context, item)?.let { context.startActivity(it) }
                            } else {
                                snackbar.showSnackbar(context.getString(R.string.snack_file_missing))
                            }
                        }
                    },
                    Modifier.weight(1f).heightIn(min = MinTouch),
                ) { Text(stringResource(R.string.action_share)) }
                OutlinedButton(
                    onClick = onRename,
                    Modifier.weight(1f).heightIn(min = MinTouch),
                ) { Text(stringResource(R.string.folder_rename)) }
            }
            DownloadStatus.SAVING -> Unit
        }
        OutlinedButton(onClick = onDelete, Modifier.heightIn(min = MinTouch)) {
            Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.action_delete), tint = Deeper.colors.error)
        }
    }
}
