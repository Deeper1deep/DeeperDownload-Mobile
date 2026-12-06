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
    // Local UI filtering over the existing tab state only: All, or private
    // tabs only. No new state, no persistence, no ViewModel change.
    var privateOnly by remember { mutableStateOf(false) }
    val shown = if (privateOnly) tabs.filter { it.incognito } else tabs
    val privateCount = tabs.count { it.incognito }
    val canCloseAll = tabs.size > 1 || tabs.firstOrNull()?.let { it.url.isNotBlank() || it.title.isNotBlank() } == true
    androidx.activity.compose.BackHandler(onBack = onClose)
    Surface(Modifier.fillMaxSize(), color = c.background, contentColor = c.textPrimary) {
        Column {
            DeeperHeader(
                title = stringResource(R.string.tabs_title) + " (" + tabs.size + ")",
                onBack = onClose,
            ) {
                IconButton(onClick = onNewPrivate) { Icon(Icons.Rounded.VisibilityOff, stringResource(R.string.tabs_new_incognito)) }
            }
            DeeperSegmentedRow(
                options = listOf(
                    stringResource(R.string.filter_all) to tabs.size.toString(),
                    stringResource(R.string.tabs_incognito) to privateCount.toString(),
                ),
                selected = if (privateOnly) 1 else 0,
                onSelect = { privateOnly = it == 1 },
                modifier = Modifier.padding(horizontal = DeeperTokens.Space16, vertical = DeeperTokens.Space8),
            )
            if (shown.isEmpty()) {
                // Only reachable in the private filter: the full list always
                // holds at least the one blank tab. The body reuses the
                // private-tabs explanation; no tab is claimed to exist.
                EmptyStateCompact(stringResource(R.string.tabs_incognito), stringResource(R.string.bx_private_saved), Modifier.weight(1f))
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(150.dp),
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(DeeperTokens.Space12),
                    horizontalArrangement = Arrangement.spacedBy(DeeperTokens.Space12),
                    verticalArrangement = Arrangement.spacedBy(DeeperTokens.Space12),
                ) {
                    items(shown, key = { it.id }) { tab ->
                        val shape = MaterialTheme.shapes.large
                        val title = tab.title.ifBlank { tab.url.ifBlank { stringResource(R.string.tabs_new) } }
                        Column(
                            Modifier.clip(shape)
                                .background(if (tab.incognito) c.primaryContainer else c.surface)
                                .border(if (tab.id == activeId) 2.dp else DeeperTokens.Hairline, if (tab.id == activeId) c.primary else c.border, shape)
                                .clickable { vm.switchTab(tab.id); onClose() },
                        ) {
                            Row(Modifier.padding(start = DeeperTokens.Space8), verticalAlignment = Alignment.CenterVertically) {
                                if (tab.incognito) {
                                    Icon(Icons.Rounded.VisibilityOff, stringResource(R.string.tabs_incognito), Modifier.size(DeeperTokens.IconMedium))
                                } else {
                                    SiteIcon(tab.url, title, Modifier.size(DeeperTokens.IconLarge))
                                }
                                Spacer(Modifier.width(DeeperTokens.Space8))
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
            }
            Row(
                Modifier.fillMaxWidth().padding(DeeperTokens.Space12),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PrimaryButton(
                    stringResource(R.string.tabs_new),
                    onClick = { vm.newTab(); onClose() },
                    enabled = tabs.size < MAX_TABS,
                    icon = Icons.Rounded.Add,
                )
                TextButton(
                    // Reuses the existing closeTab primitive for every open
                    // tab, exactly as closePrivateTabs does for private
                    // tabs. Closing the last tab opens one fresh blank tab
                    // (the closeBrowserTab rule), so the browser is never
                    // left with no tab. Controllers, previews and the
                    // private profile are cleaned up by closeTab itself.
                    onClick = {
                        val ids = tabs.map { it.id }
                        privateOnly = false
                        ids.forEach { vm.closeTab(it) }
                    },
                    enabled = canCloseAll,
                ) { Text(stringResource(R.string.tabs_close_all)) }
            }
        }
    }
}
