package com.deeper.download.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deeper.download.R
import com.deeper.download.browser.FaviconStore
import com.deeper.download.core.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.ui.layout.ContentScale

/** All open tabs as cards. Previews live in memory only. */
@Composable
fun TabsScreen(vm: BrowserViewModel, onClose: () -> Unit, onNewPrivate: () -> Unit) {
    val c = Deeper.colors
    val tabs by vm.tabs.collectAsStateWithLifecycle()
    val activeId by vm.activeTabId.collectAsStateWithLifecycle()
    var confirmCloseAll by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(onBack = onClose)
    Surface(Modifier.fillMaxSize(), color = c.background, contentColor = c.textPrimary) {
        Column {
            Row(Modifier.padding(start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back)) }
                Text(stringResource(R.string.tabs_title) + " (" + tabs.size + ")", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                IconButton(onClick = onNewPrivate) { Icon(Icons.Rounded.VisibilityOff, stringResource(R.string.tabs_new_incognito)) }
                IconButton(onClick = { confirmCloseAll = true }) { Icon(Icons.Rounded.DeleteSweep, stringResource(R.string.tabs_close_all)) }
            }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(150.dp),
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(tabs, key = { it.id }) { tab ->
                    val shape = MaterialTheme.shapes.large
                    val title = tab.title.ifBlank { tab.url.ifBlank { stringResource(R.string.tabs_new) } }
                    Column(
                        Modifier.clip(shape)
                            .background(if (tab.incognito) c.primaryContainer else c.surface)
                            .border(if (tab.id == activeId) 2.dp else 1.dp, if (tab.id == activeId) c.primary else c.border, shape)
                            .clickable { vm.switchTab(tab.id); onClose() },
                    ) {
                        Row(Modifier.padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (tab.incognito) {
                                Icon(Icons.Rounded.VisibilityOff, stringResource(R.string.tabs_incognito), Modifier.size(20.dp))
                            } else {
                                SiteIcon(tab.url, title, Modifier.size(24.dp))
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            IconButton(onClick = { vm.closeTab(tab.id) }) { Icon(Icons.Rounded.Close, stringResource(R.string.tabs_close)) }
                        }
                        Box(Modifier.fillMaxWidth().height(160.dp).background(c.surfaceVariant), contentAlignment = Alignment.Center) {
                            val preview = vm.previews[tab.id]
                            if (preview != null) {
                                Image(preview.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
                            } else {
                                Icon(if (tab.incognito) Icons.Rounded.VisibilityOff else Icons.Rounded.Public, null, tint = c.textMuted, modifier = Modifier.size(40.dp))
                            }
                        }
                    }
                }
            }
            PrimaryButton(
                stringResource(R.string.tabs_new),
                onClick = { vm.newTab(); onClose() },
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(12.dp),
                enabled = tabs.size < MAX_TABS,
                icon = Icons.Rounded.Add,
            )
        }
    }
    if (confirmCloseAll) {
        AlertDialog(
            onDismissRequest = { confirmCloseAll = false },
            containerColor = c.surface,
            title = { Text(stringResource(R.string.tabs_close_all), color = c.textPrimary) },
            text = { Text(stringResource(R.string.tabs_close_all_body), color = c.textSecondary) },
            confirmButton = {
                TextButton(onClick = {
                    confirmCloseAll = false
                    vm.closeAllTabs()
                    onClose()
                }) { Text(stringResource(R.string.tabs_close_all), color = c.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmCloseAll = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}
