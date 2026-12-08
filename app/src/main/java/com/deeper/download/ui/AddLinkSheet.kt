package com.deeper.download.ui

import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import com.deeper.download.core.readAtMost
import com.deeper.download.torrent.TorrentMeta
import com.deeper.download.R
import com.deeper.download.core.FileCategory
import com.deeper.download.core.TrimInput
import com.deeper.download.core.checkTrimInput
import com.deeper.download.core.saveFolderDisplayName
import com.deeper.download.deeperApp
import com.deeper.download.core.Format
import com.deeper.download.core.extractFirstUrl
import com.deeper.download.core.prepareEditedName
import com.deeper.download.core.isValidMagnetLink
import com.deeper.download.core.looksLikeMagnetLink
import com.deeper.download.engine.AnalysisException
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
private fun analysisErrorText(failed: AddState.Failed): String = when (failed.kind) {
    AnalysisException.Kind.INVALID_LINK -> stringResource(R.string.analysis_invalid)
    AnalysisException.Kind.NETWORK -> stringResource(R.string.analysis_network)
    AnalysisException.Kind.HTTP -> stringResource(R.string.analysis_http, failed.httpCode)
    AnalysisException.Kind.NO_MEDIA -> stringResource(R.string.analysis_no_media)
    AnalysisException.Kind.STREAM_ONLY -> stringResource(R.string.analysis_stream_only)
    AnalysisException.Kind.UNAVAILABLE -> stringResource(R.string.analysis_unavailable)
    AnalysisException.Kind.PLAYLIST -> stringResource(R.string.analysis_playlist)
    AnalysisException.Kind.PROTECTED -> stringResource(R.string.analysis_protected)
    AnalysisException.Kind.LIVE -> stringResource(R.string.analysis_live)
    AnalysisException.Kind.MULTI_PERIOD -> stringResource(R.string.media_dash_unsupported)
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
                // Read off the main thread and bounded: the picker accepts any file, however large.
                val bytes = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { readAtMost(it, TorrentMeta.MAX_BYTES) }
                    }.getOrNull()
                }
                if (bytes == null) {
                    torrentNote = R.string.torrent_invalid_file
                } else {
                    onTorrentOutcome(torrentVm.addTorrentFile(bytes), R.string.torrent_invalid_file)
                }
            }
        }
    }

    val folderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            context.deeperApp.settings.update { it.copy(saveFolderUri = uri.toString()) }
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
                .padding(horizontal = 20.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                Box(Modifier.size(40.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(Radii.md)).background(brandBrush()), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Download, contentDescription = null, tint = androidx.compose.ui.graphics.Color.White)
                }
                Text(stringResource(R.string.add_title), style = MaterialTheme.typography.titleLarge, color = c.textPrimary)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton(
                    stringResource(R.string.torrent_pick_file),
                    onClick = { torrentPicker.launch(arrayOf("application/x-bittorrent", "*/*")) },
                    icon = Icons.Rounded.FolderOpen,
                )
                TextButton(onClick = { showBatch = true }) {
                    Text(stringResource(R.string.add_import_many))
                }
            }

            OutlinedTextField(
                value = url,
                onValueChange = { url = it; clipboardEmpty = false },
                label = { Text(stringResource(R.string.add_url_label)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(Radii.lg),
                colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = c.surfaceVariant,
                    unfocusedContainerColor = c.surfaceVariant,
                    focusedBorderColor = c.primary,
                    unfocusedBorderColor = c.border,
                    cursorColor = c.primary,
                ),
                textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Ltr),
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
                Text(stringResource(R.string.add_clipboard_empty), style = MaterialTheme.typography.bodySmall, color = c.warning)
            }
            if (duplicate) {
                Text(stringResource(R.string.add_duplicate_warning), style = MaterialTheme.typography.bodySmall, color = c.warning)
            }

            if (looksLikeMagnetLink(url)) {
                Text(stringResource(R.string.add_type_magnet), style = MaterialTheme.typography.labelMedium, color = c.secondary)
                if (isValidMagnetLink(url)) {
                    PrimaryButton(
                        stringResource(R.string.torrent_add),
                        onClick = { scope.launch { onTorrentOutcome(torrentVm.addMagnet(url), R.string.torrent_invalid_magnet) } },
                        modifier = Modifier.fillMaxWidth(),
                        icon = DeeperIcons.Magnet,
                    )
                } else {
                    Text(stringResource(R.string.torrent_invalid_magnet), style = MaterialTheme.typography.bodyMedium, color = c.error)
                }
            }
            torrentNote?.let { note ->
                Text(stringResource(note), style = MaterialTheme.typography.bodyMedium, color = c.warning)
            }

            when (val s = state) {
                AddState.Idle -> Unit
                AddState.Checking -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = c.primary)
                    Spacer(Modifier.size(12.dp))
                    Text(stringResource(R.string.add_analyzing), style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
                }
                is AddState.Failed -> {
                    Text(analysisErrorText(s), style = MaterialTheme.typography.bodyMedium, color = c.error)
                    // The page could not be read here: offer to open it in Chrome instead.
                    if (s.kind != AnalysisException.Kind.INVALID_LINK && url.trim().startsWith("http", ignoreCase = true)) {
                        val ctx = LocalContext.current
                        OutlinedButton(onClick = { com.deeper.download.platform.openInChrome(ctx, url.trim()) }) {
                            Text(stringResource(R.string.open_in_chrome))
                        }
                    }
                }
                is AddState.Ready -> {
                    val candidates = s.analysis.candidates
                    // One video offered in several qualities: pick one (a card list). Anything else
                    // (a page with many different files) keeps the tick boxes of before.
                    val qualityMode = s.analysis.isPage && candidates.size > 1 &&
                        candidates.any { it.category == FileCategory.VIDEO || it.category == FileCategory.AUDIO }
                    var picked by remember(s) { mutableStateOf(setOf(0)) }
                    val chosenIndex = picked.minOrNull() ?: 0
                    val single = if (qualityMode || candidates.size == 1) candidates.getOrNull(chosenIndex) else null
                    var nameText by remember(s, chosenIndex) { mutableStateOf(single?.fileName.orEmpty()) }
                    var trimOn by remember(s) { mutableStateOf(false) }
                    var trimStart by remember(s) { mutableStateOf("") }
                    var trimEnd by remember(s) { mutableStateOf("") }
                    // P3: the typed name goes through the same shared
                    // naming rule as the media sheet (sanitize + correct
                    // extension + uniqueness); the corrected name is
                    // shown back, and the engine re-applies the same
                    // rule defensively. Single-candidate only, as before.
                    val correctedName = if (single != null) {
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
                    val trimInput = if (trimOn) checkTrimInput(trimStart, trimEnd) else TrimInput.None
                    val canTrim = single != null && !single.isStream && !single.resolveLater &&
                        (single.category == FileCategory.VIDEO || single.category == FileCategory.AUDIO)

                    // The found-video card.
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(c.surfaceVariant)
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FileTypeBadge(candidates.firstOrNull()?.category ?: FileCategory.VIDEO, 48.dp)
                        Spacer(Modifier.size(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                s.analysis.title?.takeIf { it.isNotBlank() } ?: candidates.firstOrNull()?.fileName.orEmpty(),
                                style = MaterialTheme.typography.titleSmall,
                                color = c.textPrimary,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                stringResource(
                                    when {
                                        qualityMode -> R.string.add_video_found
                                        s.analysis.isPage -> R.string.add_type_page
                                        candidates.firstOrNull()?.fileName.orEmpty().endsWith(".torrent", ignoreCase = true) -> R.string.add_type_torrent_file
                                        else -> R.string.add_type_direct
                                    },
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = c.textSecondary,
                            )
                        }
                    }
                    if (!qualityMode && candidates.size > 1) {
                        Text(
                            stringResource(R.string.add_found_page, candidates.size),
                            style = MaterialTheme.typography.titleSmall,
                            color = c.textSecondary,
                        )
                    }
                    candidates.forEachIndexed { index, cand ->
                        if (qualityMode) {
                            val on = index == chosenIndex
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .border(if (on) 2.dp else 1.dp, if (on) c.primary else c.border, RoundedCornerShape(16.dp))
                                    .background(if (on) c.primaryContainer else c.surface)
                                    .clickable { picked = setOf(index) }
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(qualityTitle(cand), style = MaterialTheme.typography.titleSmall, color = c.textPrimary)
                                    Text(
                                        if (cand.sizeBytes > 0) Format.bytes(cand.sizeBytes) else stringResource(R.string.details_unknown_size),
                                        style = MaterialTheme.typography.bodySmall.merge(NumberStyle),
                                        color = c.textSecondary,
                                    )
                                }
                                Text(
                                    cand.fileName.substringAfterLast('.', "").uppercase(),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = c.textSecondary,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(c.surfaceVariant)
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                )
                            }
                        } else {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = candidates.size > 1) {
                                        picked = if (index in picked) picked - index else picked + index
                                    },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (candidates.size > 1) {
                                    Checkbox(checked = index in picked, onCheckedChange = {
                                        picked = if (index in picked) picked - index else picked + index
                                    })
                                }
                                FileTypeBadge(cand.category, 40.dp)
                                Spacer(Modifier.size(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        cand.fileName,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = c.textPrimary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        stringResource(categoryLabel(cand.category)) + " · " +
                                            if (cand.sizeBytes > 0) Format.bytes(cand.sizeBytes) else stringResource(R.string.details_unknown_size),
                                        style = MaterialTheme.typography.bodySmall.merge(NumberStyle),
                                        color = c.textSecondary,
                                    )
                                }
                            }
                        }
                    }

                    if (canTrim) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .border(1.dp, c.border, RoundedCornerShape(16.dp))
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(stringResource(R.string.add_trim_title), style = MaterialTheme.typography.titleSmall, color = c.textPrimary)
                                    Text(stringResource(R.string.add_trim_hint), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                                }
                                DeeperSwitch(trimOn) { trimOn = it }
                            }
                            if (trimOn) {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    OutlinedTextField(
                                        value = trimStart,
                                        onValueChange = { trimStart = it },
                                        label = { Text(stringResource(R.string.add_trim_start)) },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier.weight(1f),
                                    )
                                    OutlinedTextField(
                                        value = trimEnd,
                                        onValueChange = { trimEnd = it },
                                        label = { Text(stringResource(R.string.add_trim_end)) },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                if (trimInput == TrimInput.Invalid) {
                                    Text(stringResource(R.string.add_trim_invalid), style = MaterialTheme.typography.bodySmall, color = c.error)
                                } else {
                                    Text(stringResource(R.string.add_trim_note), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                                }
                            }
                        }
                    }

                    if (single != null) {
                        OutlinedTextField(
                            value = nameText,
                            onValueChange = { nameText = it },
                            label = { Text(stringResource(R.string.add_file_name)) },
                            singleLine = true,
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
                    val first = candidates.getOrNull(chosenIndex)
                    val folder = when {
                        settings.saveFolderUri.isNotBlank() -> saveFolderDisplayName(settings.saveFolderUri) ?: settings.saveFolderUri
                        else -> "Download/Deeper" + if (settings.folderPerType && first != null) "/${first.category.folderName}" else ""
                    }
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .border(1.dp, c.border, RoundedCornerShape(16.dp))
                            .clickable { folderLauncher.launch(null) }
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(stringResource(R.string.add_save_to), style = MaterialTheme.typography.labelMedium, color = c.textSecondary)
                        Text(folder, style = MaterialTheme.typography.bodyMedium.merge(NumberStyle), color = c.textPrimary)
                    }
                    val canStart = picked.isNotEmpty() && (single == null || nameText.isNotBlank()) && trimInput != TrimInput.Invalid
                    fun begin(later: Boolean) {
                        var chosen = picked.sorted().mapNotNull { candidates.getOrNull(it) }
                        val range = trimInput as? TrimInput.Range
                        if (range != null && canTrim) {
                            chosen = chosen.map { it.copy(trimStartMs = range.startMs, trimEndMs = range.endMs) }
                        }
                        vm.start(chosen, if (single != null) nameText.trim() else null, later)
                        onStarted()
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                        PrimaryButton(
                            if (picked.size > 1) stringResource(R.string.add_start_n, picked.size) else stringResource(R.string.add_start),
                            onClick = { begin(false) },
                            enabled = canStart,
                            modifier = Modifier.weight(2f),
                            icon = Icons.Rounded.Download,
                        )
                        SecondaryButton(
                            stringResource(R.string.add_later),
                            onClick = { begin(true) },
                            enabled = canStart,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/** The title of a quality card: the picture height (or "Audio only") taken from the file name. */
@Composable
private fun qualityTitle(cand: com.deeper.download.engine.Candidate): String {
    val base = cand.fileName.substringBeforeLast('.')
    if (cand.category == FileCategory.AUDIO) {
        val kbps = Regex("(\\d+) kbps").find(base)?.groupValues?.get(1)
        return stringResource(R.string.add_audio_only) + (kbps?.let { " · $it kbps" } ?: "")
    }
    val height = Regex("(\\d{3,4}p\\d*)\\b").find(base)?.groupValues?.get(1)
    return height ?: base
}
