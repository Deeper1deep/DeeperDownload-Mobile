package com.deeper.download.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.deeper.download.R
import com.deeper.download.core.splitNameExtension
import com.deeper.download.engine.DownloadItem

/** Localized label for a rename reason code from the engine, or null for an unknown code. */
fun renameErrorLabel(code: String?): Int? = when (code) {
    "not_finished" -> R.string.rename_error_not_finished
    "no_change" -> R.string.rename_error_no_change
    "missing" -> R.string.rename_error_missing
    "storage" -> R.string.rename_error_storage
    else -> null
}

/**
 * Rename prompt for a finished download. The field holds the name without its
 * extension — the extension is shown as a fixed suffix and always kept by the
 * engine. A failed rename keeps the dialog open with the reason underneath.
 */
@Composable
fun RenameDialog(
    item: DownloadItem,
    onDismiss: () -> Unit,
    onRename: (id: Long, newName: String, onResult: (String?) -> Unit) -> Unit,
) {
    val (base, extension) = splitNameExtension(item.fileName)
    var text by remember(item.id) { mutableStateOf(base) }
    var errorCode by remember(item.id) { mutableStateOf<String?>(null) }
    val c = Deeper.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rename_title)) },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it; errorCode = null },
                    singleLine = true,
                    isError = errorCode != null,
                    trailingIcon = { if (extension.isNotEmpty()) Text(extension, color = c.textSecondary) },
                    modifier = Modifier.fillMaxWidth(),
                )
                errorCode?.let { code ->
                    Text(
                        stringResource(renameErrorLabel(code) ?: R.string.rename_error_storage),
                        style = MaterialTheme.typography.bodySmall,
                        color = c.error,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onRename(item.id, text) { code ->
                        if (code == null) onDismiss() else errorCode = code
                    }
                },
            ) { Text(stringResource(R.string.rename_action)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}
