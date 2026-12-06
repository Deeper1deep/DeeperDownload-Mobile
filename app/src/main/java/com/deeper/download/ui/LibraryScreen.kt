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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deeper.download.R
import com.deeper.download.browser.FaviconStore
import com.deeper.download.core.*
import androidx.compose.material3.Tab
import java.text.DateFormat
import java.util.Date
import java.util.TimeZone

enum class LibraryTab(val label: Int) {
    BOOKMARKS(R.string.browser_bookmarks),
    READING(R.string.bx_reading_list),
    HISTORY(R.string.browser_history),
}

/** Bookmarks, reading list and history in one searchable screen. Folders and bulk actions stay in the managers. */
@Composable
fun LibraryScreen(
    vm: BrowserViewModel,
    start: LibraryTab,
    onClose: () -> Unit,
    onOpen: (String) -> Unit,
    onManageBookmarks: () -> Unit,
    onManageHistory: () -> Unit,
) {
    val c = Deeper.colors
    var tab by remember { mutableStateOf(start) }
    var query by remember { mutableStateOf("") }
    val bookmarks by vm.bookmarks.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()
    val home by vm.home.collectAsStateWithLifecycle()
    fun matches(title: String, url: String) = query.isBlank() || title.contains(query, true) || url.contains(query, true)
    androidx.activity.compose.BackHandler(onBack = onClose)

    Surface(Modifier.fillMaxSize(), color = c.background, contentColor = c.textPrimary) {
        Column {
            DeeperHeader(title = stringResource(tab.label), onBack = onClose) {
                if (tab != LibraryTab.READING) {
                    TextButton(onClick = if (tab == LibraryTab.BOOKMARKS) onManageBookmarks else onManageHistory) {
                        Text(stringResource(R.string.data_manage))
                    }
                }
            }
            TabRow(selectedTabIndex = tab.ordinal, containerColor = c.background, contentColor = c.primary) {
                LibraryTab.entries.forEach {
                    Tab(
                        selected = tab == it,
                        onClick = { tab = it },
                        unselectedContentColor = c.textSecondary,
                        text = { Text(stringResource(it.label), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }
            OutlinedTextField(
                query, { query = it },
                singleLine = true,
                placeholder = { Text(stringResource(R.string.search_hint)) },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                shape = CircleShape,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = c.surfaceVariant,
                    unfocusedContainerColor = c.surfaceVariant,
                    focusedBorderColor = c.primary,
                    unfocusedBorderColor = c.border,
                ),
                modifier = Modifier.fillMaxWidth().padding(horizontal = DeeperTokens.Space16, vertical = DeeperTokens.Space8),
            )
            when (tab) {
                LibraryTab.BOOKMARKS -> {
                    val shown = bookmarks.filter { matches(it.title, it.url) }
                    if (shown.isEmpty()) {
                        EmptyStateCompact(stringResource(tab.label), stringResource(R.string.browser_bookmarks_empty))
                    } else {
                        LazyColumn(Modifier.weight(1f)) {
                            items(shown) { b ->
                                PageRow(b.url, b.title, onClick = { onOpen(b.url) }) {
                                    IconButton(onClick = { vm.removeBookmark(b.url) }) { Icon(Icons.Rounded.Close, stringResource(R.string.browser_remove_bookmark)) }
                                }
                            }
                        }
                    }
                }
                LibraryTab.READING -> {
                    val shown = home.reading.filter { matches(it.title, it.url) }
                    if (shown.isEmpty()) {
                        EmptyStateCompact(stringResource(tab.label), stringResource(R.string.bx_reading_empty))
                    } else {
                        LazyColumn(Modifier.weight(1f)) {
                            items(shown, key = { it.url }) { item ->
                                PageRow(item.url, item.title, onClick = { vm.markRead(item.url, true); onOpen(item.url) }) {
                                    IconButton(onClick = { vm.markRead(item.url, !item.read) }) {
                                        Icon(
                                            if (item.read) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                            stringResource(if (item.read) R.string.bx_mark_unread else R.string.bx_mark_read),
                                            tint = if (item.read) c.secondary else c.textSecondary,
                                        )
                                    }
                                    IconButton(onClick = { vm.deleteReadingItem(item.url) }) { Icon(Icons.Rounded.Close, stringResource(R.string.action_delete)) }
                                }
                            }
                        }
                    }
                }
                LibraryTab.HISTORY -> {
                    val offset = remember { TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60_000 }
                    val groups = remember(history, query) { groupHistoryByDay(searchHistory(history, query), System.currentTimeMillis(), offset) }
                    if (groups.isEmpty()) {
                        EmptyStateCompact(stringResource(tab.label), stringResource(R.string.browser_history_empty))
                    } else {
                        LazyColumn(Modifier.weight(1f)) {
                            groups.forEach { group ->
                                item {
                                    Text(
                                        when (group.label) {
                                            HistoryDayLabel.TODAY -> stringResource(R.string.history_today)
                                            HistoryDayLabel.YESTERDAY -> stringResource(R.string.history_yesterday)
                                            HistoryDayLabel.EARLIER -> DateFormat.getDateInstance().format(Date(dayStartMs(group.dayIndex, offset)))
                                        },
                                        style = MaterialTheme.typography.titleSmall,
                                        color = c.primary,
                                        modifier = Modifier.padding(horizontal = DeeperTokens.Space16, vertical = DeeperTokens.Space8),
                                    )
                                }
                                items(group.entries) { e ->
                                    PageRow(e.url, e.title, onClick = { onOpen(e.url) }) {
                                        Text(
                                            DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(e.visitedAt)),
                                            style = MaterialTheme.typography.labelSmall.merge(NumberStyle),
                                            color = c.textMuted,
                                        )
                                        IconButton(onClick = { vm.deleteHistoryEntries(setOf(e.url)) }) { Icon(Icons.Rounded.Close, stringResource(R.string.action_delete)) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
