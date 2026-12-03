package com.deeper.download.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deeper.download.R

/**
 * Paste many links at once: the sheet reads the text with the core batch
 * parser, shows the valid unique links it found and how many are already in
 * the downloads list (those are skipped), and adds the rest in one go.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BatchImportSheet(
    vm: DownloadsViewModel,
    onDismiss: () -> Unit,
    onStarted: () -> Unit,
) {
    val c = Deeper.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var text by rememberSaveable { mutableStateOf("") }
    val clipboard = LocalClipboardManager.current
    val items by vm.items.collectAsStateWithLifecycle()
    val preview = remember(text, items) { vm.batchPreview(text) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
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
            Text(stringResource(R.string.batch_title), style = MaterialTheme.typography.titleLarge, color = c.textPrimary)
            Text(stringResource(R.string.batch_hint), style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)

            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                minLines = 4,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedButton(
                onClick = { clipboard.getText()?.text?.let { text = it } },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.batch_paste))
            }

            when {
                text.isBlank() -> Unit
                preview.total == 0 -> Text(
                    stringResource(R.string.batch_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = c.error,
                )
                else -> {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            stringResource(R.string.batch_found, preview.total),
                            style = MaterialTheme.typography.titleSmall,
                            color = c.textPrimary,
                        )
                        if (preview.duplicates.isNotEmpty()) {
                            Text(
                                stringResource(R.string.batch_duplicates, preview.duplicates.size),
                                style = MaterialTheme.typography.bodySmall,
                                color = c.warning,
                            )
                        }
                    }
                    preview.fresh.forEach { link ->
                        Text(
                            link,
                            style = MaterialTheme.typography.bodySmall.merge(NumberStyle),
                            color = c.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Button(
                        onClick = {
                            vm.startBatch(preview.fresh)
                            onStarted()
                        },
                        enabled = preview.fresh.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                    ) {
                        Text(stringResource(R.string.batch_add_all))
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
