package com.deeper.download.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.deeper.download.R
import com.deeper.download.core.Format
import com.deeper.download.core.extractFirstUrl
import com.deeper.download.core.prepareEditedName
import com.deeper.download.core.isValidMagnetLink
import com.deeper.download.core.looksLikeMagnetLink
import com.deeper.download.engine.AnalysisException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
private fun analysisErrorText(failed: AddState.Failed): String = when (failed.kind) {
    AnalysisException.Kind.INVALID_LINK -> stringResource(R.string.analysis_invalid)
    AnalysisException.Kind.NETWORK -> stringResource(R.string.analysis_network)
    AnalysisException.Kind.HTTP -> stringResource(R.string.analysis_http, failed.httpCode)
    AnalysisException.Kind.NO_MEDIA -> stringResource(R.string.analysis_no_media)
    AnalysisException.Kind.STREAM_ONLY -> stringResource(R.string.analysis_stream_only)
    AnalysisException.Kind.UNAVAILABLE -> stringResource(R.string.analysis_unavailable)
    AnalysisException.Kind.PLAYLIST -> stringResource(R.string.analysis_playlist)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddLinkSheet(
    vm: DownloadsViewModel,
    initialUrl: String,
    onDismiss: () -> Unit,
    onStarted: () -> Unit,
    torrentVm: TorrentViewModel = viewModel(),
) {
    val c = Deeper.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var url by rememberSaveable { mutableStateOf(initialUrl) }
    var clipboardEmpty by remember { mutableStateOf(false) }
    var showBatch by rememberSaveable { mutableStateOf(false) }
    val state by vm.addState.collectAsStateWithLifecycle()
    val items by vm.items.collectAsStateWithLifecycle()
    val duplicate = remember(url, items) { vm.isDuplicate(url) }
    val settings by vm.settings.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var torrentNote by remember { mutableStateOf<Int?>(null) }

    fun onTorrentOutcome(outcome: TorrentAddOutcome, invalidRes: Int) {
        when (outcome) {
            TorrentAddOutcome.ADDED -> onStarted()
            TorrentAddOutcome.DUPLICATE -> torrentNote = R.string.torrent_duplicate
            TorrentAddOutcome.INVALID -> torrentNote = invalidRes
            TorrentAddOutcome.WIFI_BLOCKED -> torrentNote = R.string.torrent_wifi_blocked
        }
    }

    val torrentPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val bytes = runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
                if (bytes == null) {
                    torrentNote = R.string.torrent_invalid_file
                } else {
                    onTorrentOutcome(torrentVm.addTorrentFile(bytes), R.string.torrent_invalid_file)
                }
            }
        }
    }

    LaunchedEffect(url) {
        torrentNote = null
        if (url.isBlank()) {
            vm.analyze("")
        } else if (looksLikeMagnetLink(url)) {
            vm.resetAdd() // magnets go to the torrent engine, not the link analyzer
        } else {
            delay(500)
            vm.analyze(url)
        }
    }

    if (showBatch) {
        BatchImportSheet(
            vm = vm,
            onDismiss = { showBatch = false },
            onStarted = { showBatch = false; onStarted() },
        )
        return
    }

    ModalBottomSheet(
        onDismissRequest = { vm.resetAdd(); onDismiss() },
        sheetState = sheetState,
        containerColor = c.surface,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = DeeperTokens.Space20, vertical = DeeperTokens.Space4),
            verticalArrangement = Arrangement.spacedBy(DeeperTokens.Space12),
        ) {
            SheetHeader(title = stringResource(R.string.add_title), onClose = { vm.resetAdd(); onDismiss() })

            Row {
                TextButton(onClick = { showBatch = true }) {
                    Text(stringResource(R.string.add_import_many))
                }
                TextButton(onClick = { torrentPicker.launch(arrayOf("application/x-bittorrent", "*/*")) }) {
                    Text(stringResource(R.string.torrent_pick_file))
                }
            }

            DeeperTextField(
                value = url,
                onValueChange = { url = it; clipboardEmpty = false },
                label = stringResource(R.string.add_url_label),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                trailingIcon = {
                    TextButton(onClick = {
                        val link = clipboard.getText()?.text?.let { extractFirstUrl(it) }
                        if (link != null) {
                            url = link
                            clipboardEmpty = false
                        } else {
                            clipboardEmpty = true
                        }
                    }) { Text(stringResource(R.string.add_paste)) }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            if (clipboardEmpty) {
                DeeperInfoBanner(text = stringResource(R.string.add_clipboard_empty), tone = DeeperStatusTone.Warning)
            }
            if (duplicate) {
                DeeperInfoBanner(text = stringResource(R.string.add_duplicate_warning), tone = DeeperStatusTone.Warning)
            }

            if (looksLikeMagnetLink(url)) {
                Text(stringResource(R.string.add_type_magnet), style = MaterialTheme.typography.labelMedium, color = c.secondary)
                if (isValidMagnetLink(url)) {
                    PrimaryButton(
                        text = stringResource(R.string.torrent_add),
                        onClick = { scope.launch { onTorrentOutcome(torrentVm.addMagnet(url), R.string.torrent_invalid_magnet) } },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Text(stringResource(R.string.torrent_invalid_magnet), style = MaterialTheme.typography.bodyMedium, color = c.error)
                }
            }
            torrentNote?.let { note ->
                DeeperInfoBanner(text = stringResource(note), tone = DeeperStatusTone.Warning)
            }

            when (val s = state) {
                AddState.Idle -> Unit
                AddState.Checking -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(DeeperTokens.IconMedium), strokeWidth = DeeperTokens.Space2, color = c.primary)
                    Spacer(Modifier.size(DeeperTokens.Space12))
                    Text(stringResource(R.string.add_analyzing), style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
                }
                is AddState.Failed -> DeeperInfoBanner(text = analysisErrorText(s), tone = DeeperStatusTone.Error)
                is AddState.Ready -> {
                    val candidates = s.analysis.candidates
                    var picked by remember(s) { mutableStateOf(setOf(0)) }
                    var nameText by remember(s) { mutableStateOf(candidates.firstOrNull()?.fileName.orEmpty()) }
                    // P3: the typed name goes through the same shared
                    // naming rule as the media sheet (sanitize + correct
                    // extension + uniqueness); the corrected name is
                    // shown back, and the engine re-applies the same
                    // rule defensively. Single-candidate only, as before.
                    val correctedName = if (candidates.size == 1) {
                        val single = candidates.first()
                        val dot = single.fileName.lastIndexOf('.')
                        val ext = if (dot > 0) single.fileName.substring(dot + 1) else ""
                        val correctExt = if (ext.length in 1..5 && ext.all { it.isLetterOrDigit() }) ext else ""
                        prepareEditedName(
                            nameText,
                            correctExt,
                            items.map { it.fileName }.toSet(),
                            fallbackName = single.fileName,
                        )
                    } else {
                        null
                    }
                    Text(
                        stringResource(
                            when {
                                s.analysis.isPage -> R.string.add_type_page
                                candidates.firstOrNull()?.fileName.orEmpty().endsWith(".torrent", ignoreCase = true) -> R.string.add_type_torrent_file
                                else -> R.string.add_type_direct
                            },
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = c.secondary,
                    )
                    if (candidates.size > 1) {
                        Text(
                            stringResource(R.string.add_found_page, candidates.size),
                            style = MaterialTheme.typography.titleSmall,
                            color = c.textSecondary,
                        )
                    }
                    candidates.forEachIndexed { index, cand ->
                        val subtitle = stringResource(categoryLabel(cand.category)) + " · " +
                            if (cand.sizeBytes > 0) Format.bytes(cand.sizeBytes) else stringResource(R.string.details_unknown_size)
                        if (candidates.size > 1) {
                            MediaOptionRow(
                                title = cand.fileName,
                                subtitle = subtitle,
                                selected = index in picked,
                                onClick = { picked = if (index in picked) picked - index else picked + index },
                            )
                        } else {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                FileTypeBadge(cand.category)
                                Spacer(Modifier.size(DeeperTokens.Space12))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        cand.fileName,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = c.textPrimary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        subtitle,
                                        style = MaterialTheme.typography.bodySmall.merge(NumberStyle),
                                        color = c.textSecondary,
                                    )
                                }
                            }
                        }
                    }
                    if (candidates.size == 1) {
                        DeeperTextField(
                            value = nameText,
                            onValueChange = { nameText = it },
                            label = stringResource(R.string.add_file_name),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (correctedName != null && nameText.isNotBlank() && correctedName != nameText.trim()) {
                            Text(
                                stringResource(R.string.filename_corrected, correctedName),
                                style = MaterialTheme.typography.bodySmall,
                                color = c.textSecondary,
                            )
                        }
                    }
                    val first = candidates.getOrNull(picked.minOrNull() ?: 0)
                    val folder = "Download/Deeper" + if (settings.folderPerType && first != null) "/${first.category.folderName}" else ""
                    Column(verticalArrangement = Arrangement.spacedBy(DeeperTokens.Space2)) {
                        Text(stringResource(R.string.add_destination), style = MaterialTheme.typography.labelMedium, color = c.textSecondary)
                        Text(folder, style = MaterialTheme.typography.bodyMedium.merge(NumberStyle), color = c.textPrimary)
                    }
                    PrimaryButton(
                        text = if (picked.size > 1) stringResource(R.string.add_start_n, picked.size) else stringResource(R.string.add_start),
                        onClick = {
                            val chosen = picked.sorted().mapNotNull { candidates.getOrNull(it) }
                            vm.start(chosen, if (candidates.size == 1) nameText.trim() else null)
                            onStarted()
                        },
                        enabled = picked.isNotEmpty() && (candidates.size != 1 || nameText.isNotBlank()),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            Spacer(Modifier.height(DeeperTokens.Space16))
        }
    }
}
