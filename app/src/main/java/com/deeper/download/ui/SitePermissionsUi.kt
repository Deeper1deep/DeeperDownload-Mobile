package com.deeper.download.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.deeper.download.R
import com.deeper.download.browser.BrowserController
import com.deeper.download.browser.BrowserHostBridge
import com.deeper.download.browser.SiteDecision
import com.deeper.download.browser.SitePermissionStore
import com.deeper.download.browser.SiteResource

@Composable
private fun resourceName(r: SiteResource): String = stringResource(
    when (r) {
        SiteResource.CAMERA -> R.string.perm_camera
        SiteResource.MICROPHONE -> R.string.perm_microphone
        SiteResource.LOCATION -> R.string.perm_location
    },
)

/**
 * Connects the page's file picker and permission questions to this screen: it owns the Activity launchers
 * and shows the question a page is waiting on. Place once inside the browser screen.
 */
@Composable
fun PageInteractionHost(controller: BrowserController) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        BrowserHostBridge.deliverPickerResult(r.resultCode, r.data)
    }
    val perms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        BrowserHostBridge.deliverPermissionResult(r)
    }
    DisposableEffect(picker, perms) {
        BrowserHostBridge.launchPicker = { intent: Intent ->
            runCatching { picker.launch(intent) }.isSuccess
        }
        BrowserHostBridge.requestAndroidPermissions = { list, _ -> perms.launch(list) }
        onDispose {
            BrowserHostBridge.launchPicker = null
            BrowserHostBridge.requestAndroidPermissions = null
        }
    }

    val prompt = controller.interactions.prompt ?: return
    var remember by remember(prompt) { mutableStateOf(false) }
    val names = prompt.resources.map { resourceName(it) }.joinToString(" + ")
    AlertDialog(
        onDismissRequest = { prompt.respond(false, false) },
        title = { Text(stringResource(R.string.perm_prompt_title, prompt.host)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.perm_prompt_body, names))
                if (prompt.canRemember) {
                    Row(
                        Modifier.fillMaxWidth().clickable { remember = !remember },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = remember, onCheckedChange = { remember = it })
                        Text(stringResource(R.string.perm_remember))
                    }
                } else {
                    Text(stringResource(R.string.perm_private_once), style = MaterialTheme.typography.bodySmall, color = Deeper.colors.textMuted)
                }
            }
        },
        confirmButton = { TextButton(onClick = { prompt.respond(true, remember) }) { Text(stringResource(R.string.perm_allow)) } },
        dismissButton = { TextButton(onClick = { prompt.respond(false, remember) }) { Text(stringResource(R.string.perm_deny)) } },
    )
}

/** Every remembered decision, per site: revoke one, clear a site, or clear all. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SitePermissionsSheet(onDismiss: () -> Unit) {
    val c = Deeper.colors
    val context = androidx.compose.ui.platform.LocalContext.current
    val store = remember { SitePermissionStore.get(context) }
    var version by remember { mutableIntStateOf(0) }
    val sites = remember(version) { store.sites() }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.surface,
    ) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.perm_manager_title), style = MaterialTheme.typography.titleLarge, color = c.textPrimary)
            Text(stringResource(R.string.perm_manager_note), style = MaterialTheme.typography.bodySmall, color = c.textMuted)
            if (sites.isEmpty()) {
                Text(stringResource(R.string.perm_manager_empty), style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
            }
            sites.forEach { (host, decisions) ->
                HorizontalDivider(color = c.border)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(host, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                    TextButton(onClick = { store.clearSite(host); version++ }) { Text(stringResource(R.string.perm_clear_site)) }
                }
                decisions.forEach { (res, d) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(resourceName(res), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = c.textPrimary)
                        Text(
                            stringResource(if (d == SiteDecision.ALLOW) R.string.perm_state_allowed else R.string.perm_state_blocked),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (d == SiteDecision.ALLOW) c.secondary else c.error,
                        )
                        TextButton(onClick = { store.clear(host, res); version++ }) { Text(stringResource(R.string.perm_revoke)) }
                    }
                }
            }
            if (sites.isNotEmpty()) {
                OutlinedButton(onClick = { store.clearAll(); version++ }, Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.perm_clear_all))
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
