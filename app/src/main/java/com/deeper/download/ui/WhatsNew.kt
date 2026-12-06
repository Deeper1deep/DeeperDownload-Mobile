package com.deeper.download.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.deeper.download.R
import com.deeper.download.core.ChangelogEntry
import com.deeper.download.core.parseChangelog
import java.util.Locale

/** Loads the bundled changelog; any failure simply means "no changelog". */
fun loadChangelog(context: Context): List<ChangelogEntry> = runCatching {
    val text = context.assets.open("changelog.json").bufferedReader().use { it.readText() }
    parseChangelog(text)
}.getOrDefault(emptyList())

private fun isArabic(): Boolean = Locale.getDefault().language == "ar"

@Composable
private fun EntryBlock(entry: ChangelogEntry, showHeader: Boolean) {
    val c = Deeper.colors
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (showHeader) {
            Text(
                entry.versionName + if (entry.date.isNotEmpty()) " — " + entry.date else "",
                style = MaterialTheme.typography.titleMedium,
                color = c.textPrimary,
            )
        }
        for (bullet in entry.bullets(isArabic())) {
            Row {
                Text("•", style = MaterialTheme.typography.bodyMedium, color = c.primary, modifier = Modifier.padding(end = 8.dp))
                Text(bullet, style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
            }
        }
    }
}

/** The post-update dialog: the bullets of a single (current) version. */
@Composable
fun WhatsNewDialog(entry: ChangelogEntry, onDismiss: () -> Unit) {
    AlertDialog(
        containerColor = Deeper.colors.surface,
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.whats_new_title) + " — " + entry.versionName) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                EntryBlock(entry, showHeader = false)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.whats_new_dismiss)) }
        },
    )
}

/** The Settings → About history dialog: every version, newest first. */
@Composable
fun WhatsNewHistoryDialog(entries: List<ChangelogEntry>, onDismiss: () -> Unit) {
    val c = Deeper.colors
    AlertDialog(
        containerColor = Deeper.colors.surface,
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.whats_new_title)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (entries.isEmpty()) {
                    Text(stringResource(R.string.whats_new_empty), style = MaterialTheme.typography.bodyMedium, color = c.textMuted)
                } else {
                    entries.forEach { EntryBlock(it, showHeader = true) }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.whats_new_dismiss)) }
        },
    )
}
