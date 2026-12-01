package com.deeper.download.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.deeper.download.R

/** Accepts only well-formed http(s) links. */
internal fun isValidLink(raw: String): Boolean {
    val text = raw.trim()
    if (text.contains(' ')) return false
    val lower = text.lowercase()
    if (!(lower.startsWith("http://") || lower.startsWith("https://"))) return false
    val host = text.substringAfter("://").substringBefore('/').substringBefore('?')
    return host.contains('.') && host.length > 3
}

@Composable
fun HomeScreen() {
    val clipboard = LocalClipboardManager.current
    var link by rememberSaveable { mutableStateOf("") }
    var analyzed by rememberSaveable { mutableStateOf(false) }
    val showError = link.isNotBlank() && !isValidLink(link)

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(stringResource(R.string.home_title), style = MaterialTheme.typography.headlineMedium)
        Text(
            stringResource(R.string.home_subtitle),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        OutlinedTextField(
            value = link,
            onValueChange = {
                link = it
                analyzed = false
            },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.home_link_label)) },
            placeholder = { Text(stringResource(R.string.home_link_hint)) },
            singleLine = true,
            isError = showError,
            supportingText = if (showError) {
                { Text(stringResource(R.string.home_invalid_link)) }
            } else null,
            // URLs are always left-to-right, even inside an RTL screen.
            textStyle = TextStyle(textDirection = TextDirection.Ltr),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            trailingIcon = {
                if (link.isNotEmpty()) {
                    IconButton(onClick = { link = ""; analyzed = false }) {
                        Icon(Icons.Filled.Clear, contentDescription = stringResource(R.string.home_clear))
                    }
                }
            },
        )

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(onClick = {
                clipboard.getText()?.text?.let { link = it.trim(); analyzed = false }
            }) {
                Icon(Icons.Filled.ContentPaste, contentDescription = null)
                Text(stringResource(R.string.home_paste), modifier = Modifier.padding(start = 8.dp))
            }
        }

        Button(
            onClick = { analyzed = true },
            enabled = isValidLink(link),
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) {
            Text(stringResource(R.string.home_analyze), style = MaterialTheme.typography.labelLarge)
        }

        if (analyzed) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            ) {
                Text(
                    stringResource(R.string.home_engine_pending),
                    modifier = Modifier.padding(16.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}
