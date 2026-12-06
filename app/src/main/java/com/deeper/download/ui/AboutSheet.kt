package com.deeper.download.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.deeper.download.R

private const val REPO_URL = "https://github.com/Deeper1deep/DeeperDownload-Mobile"
private const val PRIVACY_URL = "https://github.com/Deeper1deep/DeeperDownload-Mobile/blob/main/docs/PRIVACY.md"
private const val NOTICES_URL = "https://github.com/Deeper1deep/DeeperDownload-Mobile/blob/main/THIRD_PARTY_NOTICES.md"
private const val TELEGRAM_URL = "https://t.me/llil7y"

/** The About sheet: what the app is, its license, and where its pages live. Opened from Settings. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutSheet(onDismiss: () -> Unit) {
    val c = Deeper.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    var showDiagnostics by remember { mutableStateOf(false) }
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
    }
    val open: (String) -> Unit = { url ->
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    var showWhatsNew by remember { mutableStateOf(false) }
    val changelog = remember { loadChangelog(context) }

    if (showWhatsNew) {
        WhatsNewHistoryDialog(entries = changelog, onDismiss = { showWhatsNew = false })
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = c.surface) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = DeeperTokens.Space20),
            verticalArrangement = Arrangement.spacedBy(DeeperTokens.Space12),
        ) {
            SheetHeader(title = stringResource(R.string.about_title), onClose = onDismiss)
            Row(verticalAlignment = Alignment.CenterVertically) {
                DeeperLogo(44.dp)
                Column(Modifier.padding(start = DeeperTokens.Space12)) {
                    Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge, color = c.textPrimary)
                    Text(
                        stringResource(R.string.settings_version) + " " + version,
                        style = MaterialTheme.typography.bodySmall.merge(NumberStyle),
                        color = c.textSecondary,
                    )
                }
            }
            Text(stringResource(R.string.about_license), style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
            PrimaryButton(
                text = stringResource(R.string.about_github),
                onClick = { open(REPO_URL) },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.about_credits), style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
                TextButton(onClick = { open(TELEGRAM_URL) }) { Text("@Deeper") }
            }
            OutlinedButton(onClick = { open(PRIVACY_URL) }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.about_privacy))
            }
            OutlinedButton(onClick = { showDiagnostics = true }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.diagnostics_title))
            }

            HorizontalDivider(color = c.border)
            Text(stringResource(R.string.about_notices_title), style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
            Text(stringResource(R.string.about_notices_summary), style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
            TextButton(onClick = { open(NOTICES_URL) }) { Text(stringResource(R.string.about_notices_open)) }
            OutlinedButton(onClick = { showWhatsNew = true }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.whats_new_title))
            }
            Spacer(Modifier.height(DeeperTokens.Space16))
        }
    }

    if (showDiagnostics) {
        DiagnosticsSheet(onDismiss = { showDiagnostics = false })
    }
}
