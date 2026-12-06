package com.deeper.download.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.deeper.download.R
import com.deeper.download.deeperApp

/**
 * Settings > About > Diagnostics: the local error/event log (last 200
 * entries). It is private and never leaves the device unless the user
 * copies or shares it here, on purpose.
 */
@Composable
fun DiagnosticsSheet(onDismiss: () -> Unit) {
    val c = Deeper.colors
    val context = LocalContext.current
    val diagnostics = remember { context.deeperApp.diagnostics }
    var text by remember { mutableStateOf(diagnostics.text()) }
    var copied by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current

    DeeperSheet(onDismiss = onDismiss, skipPartial = true) {
        SheetHeader(title = stringResource(R.string.diagnostics_title), onClose = onDismiss)
        Text(stringResource(R.string.diagnostics_intro), style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
        if (text.isEmpty()) {
            Text(stringResource(R.string.diagnostics_empty), style = MaterialTheme.typography.bodyMedium, color = c.textMuted)
        } else {
            SelectionContainer {
                Text(
                    text,
                    style = MaterialTheme.typography.bodySmall.merge(NumberStyle),
                    color = c.textPrimary,
                    modifier = Modifier.fillMaxWidth().height(280.dp).verticalScroll(rememberScrollState()),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(DeeperTokens.Space8)) {
                PrimaryButton(
                    text = stringResource(R.string.diagnostics_copy),
                    onClick = { clipboard.setText(AnnotatedString(text)); copied = true },
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(
                    onClick = {
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, text)
                        }
                        runCatching { context.startActivity(Intent.createChooser(intent, null)) }
                    },
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.diagnostics_share)) }
            }
            if (copied) {
                Text(stringResource(R.string.diagnostics_copied), style = MaterialTheme.typography.bodySmall, color = c.success)
            }
            TextButton(
                onClick = { diagnostics.clear(); text = ""; copied = false },
            ) { Text(stringResource(R.string.diagnostics_clear), color = c.error) }
        }
        Spacer(Modifier.height(DeeperTokens.Space12))
        Spacer(Modifier.navigationBarsPadding())
    }
}
