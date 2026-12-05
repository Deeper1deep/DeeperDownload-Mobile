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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.deeper.download.R
import com.deeper.download.core.WebEngineStatus
import com.deeper.download.platform.WebEngine
import com.deeper.download.platform.WebEngineInfo

/**
 * Settings > Browser > Browser engine: which WebView provider shows pages and what it supports. Read from the
 * device at run time. It shows no addresses, page content or cookies.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserEngineSheet(onDismiss: () -> Unit) {
    val c = Deeper.colors
    val context = LocalContext.current
    val info = remember { WebEngine.detect(context) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = c.surface) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(R.string.engine_title), style = MaterialTheme.typography.titleLarge, color = c.textPrimary)
            Text(stringResource(R.string.engine_intro), style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
            Text(
                stringResource(
                    when (info.status) {
                        WebEngineStatus.FULL -> R.string.engine_status_full
                        WebEngineStatus.LIMITED -> R.string.engine_status_limited
                        WebEngineStatus.UNAVAILABLE -> R.string.engine_status_unavailable
                    },
                ),
                style = MaterialTheme.typography.titleSmall,
                color = if (info.status == WebEngineStatus.FULL) c.primary else c.error,
            )
            Line(stringResource(R.string.engine_provider), info.providerLabel ?: unknown())
            Line(stringResource(R.string.engine_version), listOfNotNull(info.versionName, info.versionCode?.let { "($it)" }).joinToString(" ").ifBlank { unknown() })
            Line(stringResource(R.string.engine_chromium), info.chromiumMajor?.toString() ?: unknown())
            Line(stringResource(R.string.engine_android_api), info.androidApi.toString())
            Line(stringResource(R.string.engine_user_agent), info.userAgent ?: unknown())
            Line(stringResource(R.string.engine_feature_private), yesNo(info.multiProfile))
            Line(stringResource(R.string.engine_feature_safe), yesNo(info.safeBrowsing))
            Line(stringResource(R.string.engine_feature_renderer), yesNo(info.rendererMonitoring))
            Line(stringResource(R.string.engine_feature_messages), yesNo(info.webMessageListener))
            Line(stringResource(R.string.engine_feature_sw), yesNo(info.serviceWorkers))
            if (!info.multiProfile) {
                Text(stringResource(R.string.engine_private_off), style = MaterialTheme.typography.bodyMedium, color = c.error)
            }
            UpdateButton(info)
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun unknown() = stringResource(R.string.engine_unknown)

@Composable
private fun yesNo(value: Boolean) = stringResource(if (value) R.string.engine_yes else R.string.engine_no)

@Composable
private fun Line(label: String, value: String) {
    val c = Deeper.colors
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = c.textSecondary, modifier = Modifier.weight(0.45f))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = c.textPrimary, modifier = Modifier.weight(0.55f))
    }
}

/** Opens the provider's store page when the provider is known to be updated through the store. Never installs anything. */
@Composable
private fun UpdateButton(info: WebEngineInfo) {
    val context = LocalContext.current
    val page = WebEngine.updatePageFor(info.providerPackage) ?: return
    val c = Deeper.colors
    Text(stringResource(R.string.engine_update_hint), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
    OutlinedButton(
        onClick = {
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(page)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                .onFailure {
                    val id = Uri.parse(page).getQueryParameter("id") ?: return@onFailure
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$id")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }
                }
        },
        modifier = Modifier.fillMaxWidth(),
    ) { Text(stringResource(R.string.engine_update)) }
}
