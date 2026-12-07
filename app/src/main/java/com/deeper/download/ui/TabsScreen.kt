package com.deeper.download.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deeper.download.R
import com.deeper.download.core.*

/** One row of the switcher grid: a site-group header or a tab card. */
private sealed interface TabGridItem {
    data class Header(val site: String) : TabGridItem
    data class Card(val tab: BrowserTabState) : TabGridItem
}

/**
 * All open tabs as cards. Tabs that share a site sit under that site's
 * header, pinned tabs lead, lone tabs follow. Cards reorder by dragging
 * their handle, pin and bulk-close from the long-press and top menus, and
 * recently closed tabs come back from the top menu. Previews live in
 * memory only and are never captured for private tabs.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TabsScreen(vm: BrowserViewModel, onClose: () -> Unit, onNewPrivate: () -> Unit) {
    val c = Deeper.colors
    val tabs by vm.tabs.collectAsStateWithLifecycle()
    val activeId by vm.activeTabId.collectAsStateWithLifecycle()
    val recentlyClosed by vm.recentlyClosed.collectAsStateWithLifecycle()
    val gridState = rememberLazyGridState()
    var menuOpen by remember { mutableStateOf(false) }
    var cardMenuFor by remember { mutableStateOf<String?>(null) }
    var showRecentlyClosed by remember { mutableStateOf(false) }
    var dragId by remember { mutableStateOf<String?>(null) }
    var dragAccum by remember { mutableStateOf(Offset.Zero) }

    // Headers for sites with 2+ tabs; the rest of the cards keep their order.
    val items = remember(tabs) {
        buildList {
            groupedTabs(tabs).forEach { (site, group) ->
                if (site.isNotEmpty()) add(TabGridItem.Header(site))
                group.forEach { add(TabGridItem.Card(it)) }
            }
        }
    }

    BackHandler(onBack = onClose)
    Surface(Modifier.fillMaxSize(), color = c.background, contentColor = c.textPrimary) {
        Column {
            ScreenHeader(stringResource(R.string.tabs_title) + " (" + tabs.size + ")", onBack = onClose) {
                IconButton(onClick = onNewPrivate) { Icon(Icons.Rounded.VisibilityOff, stringResource(R.string.tabs_new_incognito)) }
                Box {
                    IconButton(onClick = { menuOpen = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.tabs_menu)) }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.tabs_recently_closed)) },
                            onClick = { menuOpen = false; showRecentlyClosed = true },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.tabs_close_others)) },
                            onClick = { menuOpen = false; vm.closeOtherTabs(activeId) },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.tabs_close_right)) },
                            onClick = { menuOpen = false; vm.closeTabsToRight(activeId) },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.tabs_close_all)) },
                            onClick = { menuOpen = false; vm.closeAllTabs() },
                        )
                    }
                }
            }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(150.dp),
                state = gridState,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(Spacing.md),
                horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                items(items, key = {
                    when (it) {
                        is TabGridItem.Header -> "header-" + it.site
                        is TabGridItem.Card -> it.tab.id
                    }
                }, span = {
                    when (val item = it) {
                        is TabGridItem.Header -> GridItemSpan(maxLineSpan)
                        is TabGridItem.Card -> GridItemSpan(1)
                    }
                }) { item ->
                    when (item) {
                        is TabGridItem.Header -> Text(
                            item.site,
                            color = c.textMuted,
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(top = 4.dp).animateItem(),
                        )
                        is TabGridItem.Card -> {
                            val tab = item.tab
                            val shape = MaterialTheme.shapes.large
                            val title = tab.title.ifBlank { tab.url.ifBlank { stringResource(R.string.tabs_new) } }
                            Box(Modifier.animateItem()) {
                                Column(
                                    Modifier.clip(shape)
                                        .background(if (tab.incognito) c.primaryContainer else if (tab.id == activeId) c.elevated else c.surface)
                                        .border(if (tab.id == activeId) 2.dp else 1.dp, if (tab.id == activeId) c.primary else c.border, shape)
                                        .combinedClickable(
                                            onClick = { vm.switchTab(tab.id); onClose() },
                                            onLongClick = { cardMenuFor = tab.id },
                                        ),
                                ) {
                                    Row(Modifier.padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        if (tab.incognito) {
                                            Icon(Icons.Rounded.VisibilityOff, stringResource(R.string.tabs_incognito), Modifier.size(20.dp))
                                        } else {
                                            SiteIcon(tab.url, title, Modifier.size(24.dp))
                                        }
                                        Spacer(Modifier.width(8.dp))
                                        if (tab.pinned) {
                                            Icon(Icons.Rounded.PushPin, stringResource(R.string.tabs_pinned), Modifier.size(14.dp), tint = c.primary)
                                            Spacer(Modifier.width(2.dp))
                                        }
                                        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        // Drag handle: reorder by dragging over another card.
                                        Icon(
                                            Icons.Rounded.DragIndicator,
                                            stringResource(R.string.tabs_reorder),
                                            Modifier.size(28.dp)
                                                .pointerInput(tab.id) {
                                                    detectDragGestures(
                                                        onDragStart = { dragId = tab.id; dragAccum = Offset.Zero },
                                                        onDragEnd = { dragId = null; dragAccum = Offset.Zero },
                                                        onDragCancel = { dragId = null; dragAccum = Offset.Zero },
                                                        onDrag = { change, amount ->
                                                            change.consume()
                                                            dragAccum += amount
                                                            val dragged = dragId ?: return@detectDragGestures
                                                            val info = gridState.layoutInfo.visibleItemsInfo
                                                            val self = info.firstOrNull { it.key == dragged } ?: return@detectDragGestures
                                                            val point = Offset(
                                                                self.offset.x + self.size.width / 2f + dragAccum.x,
                                                                self.offset.y + self.size.height / 2f + dragAccum.y,
                                                            )
                                                            val target = info.firstOrNull { other ->
                                                                other.key != dragged && other.key is String &&
                                                                    !(other.key as String).startsWith("header-") &&
                                                                    point.x >= other.offset.x && point.x <= other.offset.x + other.size.width &&
                                                                    point.y >= other.offset.y && point.y <= other.offset.y + other.size.height
                                                            } ?: return@detectDragGestures
                                                            val targetId = target.key as String
                                                            val targetIndex = vm.tabs.value.indexOfFirst { it.id == targetId }
                                                            if (targetIndex >= 0) {
                                                                dragAccum = Offset.Zero
                                                                vm.moveTab(dragged, targetIndex)
                                                            }
                                                        },
                                                    )
                                                },
                                            tint = c.textMuted,
                                        )
                                        IconButton(onClick = { vm.closeTab(tab.id) }) { Icon(Icons.Rounded.Close, stringResource(R.string.tabs_close)) }
                                    }
                                    Box(Modifier.fillMaxWidth().height(160.dp).background(if (tab.incognito) androidx.compose.ui.graphics.Brush.linearGradient(listOf(c.surfaceVariant, c.surfaceVariant)) else heroBrush()), contentAlignment = Alignment.Center) {
                                        val preview = vm.previews[tab.id]
                                        if (preview != null && !tab.incognito) {
                                            Image(preview.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
                                        } else {
                                            Icon(if (tab.incognito) Icons.Rounded.VisibilityOff else Icons.Rounded.Public, null, tint = c.textMuted, modifier = Modifier.size(40.dp))
                                        }
                                    }
                                }
                                DropdownMenu(expanded = cardMenuFor == tab.id, onDismissRequest = { cardMenuFor = null }) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(if (tab.pinned) R.string.tabs_unpin else R.string.tabs_pin)) },
                                        onClick = { cardMenuFor = null; vm.togglePin(tab.id) },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.tabs_close_others)) },
                                        onClick = { cardMenuFor = null; vm.closeOtherTabs(tab.id) },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.tabs_close_right)) },
                                        onClick = { cardMenuFor = null; vm.closeTabsToRight(tab.id) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().background(c.surface).padding(Spacing.md),
                horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                SecondaryButton(
                    stringResource(R.string.tabs_new_incognito),
                    onClick = onNewPrivate,
                    modifier = Modifier.weight(1f),
                    icon = Icons.Rounded.VisibilityOff,
                )
                PrimaryButton(
                    stringResource(R.string.tabs_new),
                    onClick = { vm.newTab(); onClose() },
                    modifier = Modifier.weight(1f),
                    enabled = tabs.size < MAX_TABS,
                    icon = Icons.Rounded.Add,
                )
            }
        }
    }

    if (showRecentlyClosed) {
        AlertDialog(
            onDismissRequest = { showRecentlyClosed = false },
            containerColor = c.elevated,
            confirmButton = { TextButton(onClick = { showRecentlyClosed = false }) { Text(stringResource(R.string.action_back)) } },
            title = { Text(stringResource(R.string.tabs_recently_closed)) },
            text = {
                if (recentlyClosed.isEmpty()) {
                    Text(stringResource(R.string.tabs_recently_empty))
                } else {
                    Column {
                        recentlyClosed.forEach { closed ->
                            Row(
                                Modifier.fillMaxWidth().clickable {
                                    if (vm.restoreRecentlyClosed()) {
                                        showRecentlyClosed = false
                                        onClose()
                                    }
                                }.padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                SiteIcon(closed.snapshot.url, closed.snapshot.title, Modifier.size(24.dp))
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text(
                                        closed.snapshot.title.ifBlank { closed.snapshot.url },
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        closed.snapshot.url,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = c.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            },
        )
    }
}
