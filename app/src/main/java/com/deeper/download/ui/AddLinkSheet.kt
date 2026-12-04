package com.deeper.download.ui

import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deeper.download.R
import com.deeper.download.core.Format
import com.deeper.download.core.extractFirstUrl
import com.deeper.download.engine.AnalysisException
import com.deeper.download.torrent.TorrentParser
import kotlinx.coroutines.delay

@Composable
private fun analysisErrorText(failed: AddState.Failed): String = when (failed.kind) {
    AnalysisException.Kind.INVALID_LINK -> stringResource(R.string.analysis_invalid)
    AnalysisException.Kind.NETWORK -> stringResource(R.string.analysis_network)
    AnalysisException.Kind.HTTP -> stringResource(R.string.analysis_http, failed.httpCode)
    AnalysisException.Kind.NO_MEDIA -> stringResource(R.string.analysis_no_media)
    AnalysisException.Kind.STREAM_ONLY -> stringResource(R.string.analysis_stream_only)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddLinkSheet(
    vm: DownloadsViewModel,
    initialUrl: String,
    onDismiss: () -> Unit,
    onStarted: () -> Unit,
    onMagnet: (String) -> Unit,
) {
    val c = Deeper.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var url by rememberSaveable { mutableStateOf(initialUrl) }
    var clipboardEmpty by remember { mutableStateOf(false) }
    val state by vm.addState.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current

    LaunchedEffect(url) {
        if (url.isBlank()) {
            vm.analyze("")
        } else {
            delay(500)
            vm.analyze(url)
        }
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
            Text(stringResource(R.string.add_title), style = MaterialTheme.typography.titleLarge, color = c.textPrimary)

            OutlinedTextField(
                value = url,
                onValueChange = { url = it; clipboardEmpty = false },
                label = { Text(stringResource(R.string.add_url_label)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                trailingIcon = {
                    TextButton(onClick = {
                        val link = clipboard.getText()?.text?.let { t -> if (TorrentParser.isMagnet(t)) t.trim() else extractFirstUrl(t) }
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

            val isMagnet = TorrentParser.isMagnet(url)
            if (isMagnet) {
                Text(stringResource(R.string.add_type_magnet), style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
                Button(
                    onClick = { vm.resetAdd(); onMagnet(url.trim()) },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) { Text(stringResource(R.string.add_open_in_torrent)) }
            }
            when (val s = if (isMagnet) AddState.Idle else state) {
                AddState.Idle -> Unit
                AddState.Checking -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = c.primary)
                    Spacer(Modifier.size(12.dp))
                    Text(stringResource(R.string.add_analyzing), style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
                }
                is AddState.Failed -> Text(analysisErrorText(s), style = MaterialTheme.typography.bodyMedium, color = c.error)
                is AddState.Ready -> {
                    val candidates = s.analysis.candidates
                    var picked by remember(s) { mutableStateOf(setOf(0)) }
                    var nameText by remember(s) { mutableStateOf(candidates.firstOrNull()?.fileName.orEmpty()) }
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
                    if (candidates.size == 1) {
                        OutlinedTextField(
                            value = nameText,
                            onValueChange = { nameText = it },
                            label = { Text(stringResource(R.string.add_file_name)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    val first = candidates.getOrNull(picked.minOrNull() ?: 0)
                    val folder = "Download/Deeper" + if (settings.folderPerType && first != null) "/${first.category.folderName}" else ""
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(stringResource(R.string.add_destination), style = MaterialTheme.typography.labelMedium, color = c.textSecondary)
                        Text(folder, style = MaterialTheme.typography.bodyMedium.merge(NumberStyle), color = c.textPrimary)
                    }
                    Button(
                        onClick = {
                            val chosen = picked.sorted().mapNotNull { candidates.getOrNull(it) }
                            vm.start(chosen, if (candidates.size == 1) nameText.trim() else null)
                            onStarted()
                        },
                        enabled = picked.isNotEmpty() && (candidates.size != 1 || nameText.isNotBlank()),
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                    ) {
                        Text(
                            if (picked.size > 1) stringResource(R.string.add_start_n, picked.size) else stringResource(R.string.add_start),
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
