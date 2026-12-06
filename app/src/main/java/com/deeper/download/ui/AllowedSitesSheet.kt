package com.deeper.download.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deeper.download.R
import com.deeper.download.browser.BlockCounts
import com.deeper.download.browser.ProtectionManager

/**
 * Per-site protection (Settings → Privacy): the blocked counters (today and
 * all time) with a reset button, and the allowlist — searchable, with a
 * remove button per site.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AllowedSitesSheet(protection: ProtectionManager, onDismiss: () -> Unit) {
    val c = Deeper.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val totals by protection.totals.collectAsStateWithLifecycle()
    val today by protection.today.collectAsStateWithLifecycle()
    val allowed by protection.allowedSites.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    val shown = allowed.sorted().filter { query.isBlank() || it.contains(query.trim(), ignoreCase = true) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = c.surface) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = DeeperTokens.Space16),
            verticalArrangement = Arrangement.spacedBy(DeeperTokens.Space12),
        ) {
            SheetHeader(stringResource(R.string.protection_allowed_sites), onClose = onDismiss)

            CountsRow(stringResource(R.string.privacy_today), today)
            CountsRow(stringResource(R.string.protection_all_time), totals)
            OutlinedButton(onClick = { protection.resetCounters() }) {
                Text(stringResource(R.string.privacy_reset_counters))
            }

            DeeperTextField(
                value = query,
                onValueChange = { query = it },
                label = stringResource(R.string.privacy_search_sites),
                modifier = Modifier.fillMaxWidth(),
            )
            if (allowed.isEmpty()) {
                Text(stringResource(R.string.protection_allowed_none), style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
            } else if (shown.isEmpty()) {
                Text(stringResource(R.string.privacy_no_match), style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
            } else {
                shown.forEach { site ->
                    Row(Modifier.fillMaxWidth().heightIn(min = MinTouch), verticalAlignment = Alignment.CenterVertically) {
                        Text(site, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = c.textPrimary)
                        TextButton(onClick = { protection.setSiteAllowed(site, false) }) {
                            Text(stringResource(R.string.protection_remove))
                        }
                    }
                }
            }
            Spacer(Modifier.height(DeeperTokens.Space16))
        }
    }
}

@Composable
private fun CountsRow(label: String, counts: BlockCounts) {
    val c = Deeper.colors
    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(DeeperTokens.Space12), verticalArrangement = Arrangement.spacedBy(DeeperTokens.Space8)) {
            Text(label, style = MaterialTheme.typography.titleSmall, color = c.textPrimary)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                ProtectionCounter(counts.ads, stringResource(R.string.protection_ads), Icons.Rounded.Block, Modifier.weight(1f))
                ProtectionCounter(counts.trackers, stringResource(R.string.protection_trackers), Icons.Rounded.VisibilityOff, Modifier.weight(1f))
                ProtectionCounter(counts.popups, stringResource(R.string.protection_popups), Icons.AutoMirrored.Rounded.OpenInNew, Modifier.weight(1f))
            }
        }
    }
}
