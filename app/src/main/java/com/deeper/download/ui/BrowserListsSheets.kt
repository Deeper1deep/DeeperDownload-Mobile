package com.deeper.download.ui

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deeper.download.R

/** The browsing history, newest first; tapping an entry opens it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistorySheet(vm: BrowserViewModel, onDismiss: () -> Unit, onOpen: (String) -> Unit, onManage: () -> Unit = {}) {
    val c = Deeper.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val history by vm.history.collectAsStateWithLifecycle()

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = c.surface) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.browser_history),
                    style = MaterialTheme.typography.titleLarge,
                    color = c.textPrimary,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onManage) { Text(stringResource(R.string.data_manage)) }
                if (history.isNotEmpty()) {
                    TextButton(onClick = { vm.clearHistory() }) { Text(stringResource(R.string.browser_clear_history)) }
                }
            }
            Spacer(Modifier.height(8.dp))
            if (history.isEmpty()) {
                Text(
                    stringResource(R.string.browser_history_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = c.textSecondary,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            } else {
                LazyColumn(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(history, key = { it.url + it.visitedAt }) { entry ->
                        Column(
                            Modifier.fillMaxWidth().clickable { onOpen(entry.url) }.padding(vertical = 8.dp),
                        ) {
                            Text(entry.title, style = MaterialTheme.typography.bodyLarge, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                entry.url,
                                style = MaterialTheme.typography.bodySmall,
                                color = c.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                DateUtils.getRelativeTimeSpanString(entry.visitedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString(),
                                style = MaterialTheme.typography.bodySmall,
                                color = c.textMuted,
                            )
                        }
                        HorizontalDivider(color = c.border)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/** The bookmarks, newest first; tapping an entry opens it, the cross removes it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookmarksSheet(vm: BrowserViewModel, onDismiss: () -> Unit, onOpen: (String) -> Unit, onManage: () -> Unit = {}) {
    val c = Deeper.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val bookmarks by vm.bookmarks.collectAsStateWithLifecycle()

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = c.surface) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.browser_bookmarks),
                    style = MaterialTheme.typography.titleLarge,
                    color = c.textPrimary,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onManage) { Text(stringResource(R.string.data_manage)) }
            }
            Spacer(Modifier.height(8.dp))
            if (bookmarks.isEmpty()) {
                Text(
                    stringResource(R.string.browser_bookmarks_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = c.textSecondary,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            } else {
                LazyColumn(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(bookmarks, key = { it.url }) { bookmark ->
                        Row(
                            Modifier.fillMaxWidth().clickable { onOpen(bookmark.url) }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(bookmark.title, style = MaterialTheme.typography.bodyLarge, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    bookmark.url,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = c.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(onClick = { vm.removeBookmark(bookmark.url) }) {
                                Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.browser_remove_bookmark))
                            }
                        }
                        HorizontalDivider(color = c.border)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
