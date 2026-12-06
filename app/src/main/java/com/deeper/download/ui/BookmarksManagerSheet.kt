package com.deeper.download.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deeper.download.R
import com.deeper.download.core.BookmarkFolder
import com.deeper.download.core.BookmarkSort
import com.deeper.download.core.FolderBookmark
import com.deeper.download.core.bookmarksIn
import com.deeper.download.core.childFolders
import com.deeper.download.core.descendantFolderIds
import com.deeper.download.core.folderPath
import com.deeper.download.core.searchBookmarks

/**
 * The bookmarks manager: folder navigation with breadcrumbs, folder
 * create/rename/delete/move, bookmark edit/move/delete, search across
 * folders, three sort orders, and Netscape HTML import/export through
 * the system document pickers.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookmarksManagerSheet(vm: BrowserViewModel, onDismiss: () -> Unit, onOpen: (String) -> Unit) {
    val c = Deeper.colors
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val library by vm.bookmarkLibrary.collectAsStateWithLifecycle()

    var currentFolder by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf(BookmarkSort.MANUAL) }
    var sortMenu by remember { mutableStateOf(false) }
    var folderNameDialog by remember { mutableStateOf<FolderNameTarget?>(null) }
    var deleteFolderTarget by remember { mutableStateOf<BookmarkFolder?>(null) }
    var moveFolderTarget by remember { mutableStateOf<BookmarkFolder?>(null) }
    var editBookmarkTarget by remember { mutableStateOf<FolderBookmark?>(null) }
    var moveBookmarkTarget by remember { mutableStateOf<FolderBookmark?>(null) }

    val importResultFormat = stringResource(R.string.bookmarks_import_result)
    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()?.let { text ->
                val stats = vm.importBookmarksText(text)
                Toast.makeText(context, importResultFormat.format(stats.added, stats.skippedDuplicates), Toast.LENGTH_LONG).show()
            }
        }
    }
    val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/html")) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri, "wt")?.bufferedWriter()?.use { it.write(vm.exportBookmarksText()) }
            }
        }
    }

    val searching = query.isNotBlank()
    val path = remember(library, currentFolder) { library.folderPath(currentFolder) }
    val childFolders = remember(library, currentFolder) { library.childFolders(currentFolder) }
    val folderBookmarks = remember(library, currentFolder, sort) { library.bookmarksIn(currentFolder, sort) }
    val searchResults = remember(library, query) { if (searching) library.searchBookmarks(query) else emptyList() }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = c.surface) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = DeeperTokens.Space16)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.browser_bookmarks),
                    style = MaterialTheme.typography.titleLarge,
                    color = c.textPrimary,
                    modifier = Modifier.weight(1f),
                )
                Box {
                    TextButton(onClick = { sortMenu = true }) { Text(stringResource(R.string.bookmarks_sort)) }
                    DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.sort_manual)) }, onClick = { sort = BookmarkSort.MANUAL; sortMenu = false })
                        DropdownMenuItem(text = { Text(stringResource(R.string.sort_name)) }, onClick = { sort = BookmarkSort.NAME; sortMenu = false })
                        DropdownMenuItem(text = { Text(stringResource(R.string.sort_date)) }, onClick = { sort = BookmarkSort.DATE; sortMenu = false })
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.action_close), tint = c.textSecondary)
                }
            }
            DeeperTextField(
                value = query,
                onValueChange = { query = it },
                label = stringResource(R.string.search_hint),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(DeeperTokens.Space4)) {
                TextButton(onClick = { folderNameDialog = FolderNameTarget.Create(currentFolder) }) {
                    Text(stringResource(R.string.folder_new))
                }
                TextButton(onClick = { importPicker.launch(arrayOf("*/*")) }) {
                    Text(stringResource(R.string.bookmarks_import))
                }
                TextButton(onClick = { exportPicker.launch("bookmarks.html") }) {
                    Text(stringResource(R.string.bookmarks_export))
                }
            }

            if (!searching) {
                // Breadcrumbs: Root / … / current.
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { currentFolder = null }) { Text(stringResource(R.string.folder_root)) }
                    path.forEach { segment ->
                        Icon(Icons.AutoMirrored.Rounded.ChevronRight, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(DeeperTokens.IconSmall))
                        TextButton(onClick = { currentFolder = segment.id }) { Text(segment.name) }
                    }
                }
            }

            LazyColumn(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(DeeperTokens.Space2)) {
                if (searching) {
                    items(searchResults, key = { it.url + (it.folderId ?: "") }) { bookmark ->
                        BookmarkRow(
                            bookmark = bookmark,
                            onOpen = { onOpen(bookmark.url) },
                            onEdit = { editBookmarkTarget = bookmark },
                            onMove = { moveBookmarkTarget = bookmark },
                            onDelete = { vm.removeFolderBookmark(bookmark.url, bookmark.folderId) },
                        )
                    }
                } else {
                    items(childFolders, key = { it.id }) { folder ->
                        FolderRow(
                            folder = folder,
                            count = library.bookmarks.count { it.folderId == folder.id },
                            onOpen = { currentFolder = folder.id },
                            onRename = { folderNameDialog = FolderNameTarget.Rename(folder) },
                            onDelete = { deleteFolderTarget = folder },
                            onMove = { moveFolderTarget = folder },
                        )
                    }
                    items(folderBookmarks, key = { it.url + (it.folderId ?: "") }) { bookmark ->
                        BookmarkRow(
                            bookmark = bookmark,
                            onOpen = { onOpen(bookmark.url) },
                            onEdit = { editBookmarkTarget = bookmark },
                            onMove = { moveBookmarkTarget = bookmark },
                            onDelete = { vm.removeFolderBookmark(bookmark.url, bookmark.folderId) },
                        )
                    }
                }
            }
            if (!searching && childFolders.isEmpty() && folderBookmarks.isEmpty()) {
                Text(
                    stringResource(R.string.folder_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = c.textSecondary,
                    modifier = Modifier.padding(vertical = DeeperTokens.Space16),
                )
            }
            Spacer(Modifier.height(DeeperTokens.Space16))
        }
    }

    folderNameDialog?.let { target ->
        FolderNameDialog(
            initial = when (target) {
                is FolderNameTarget.Create -> ""
                is FolderNameTarget.Rename -> target.folder.name
            },
            onDismiss = { folderNameDialog = null },
            onSave = { name ->
                when (target) {
                    is FolderNameTarget.Create -> vm.createBookmarkFolder(name, target.parentId)
                    is FolderNameTarget.Rename -> vm.renameBookmarkFolder(target.folder.id, name)
                }
                folderNameDialog = null
            },
        )
    }
    deleteFolderTarget?.let { folder ->
        AlertDialog(
            onDismissRequest = { deleteFolderTarget = null },
            title = { Text(stringResource(R.string.folder_delete)) },
            text = { Text(folder.name) },
            confirmButton = {
                TextButton(onClick = { vm.deleteBookmarkFolder(folder.id, moveContentsToRoot = false); deleteFolderTarget = null }) {
                    Text(stringResource(R.string.folder_delete_everything), color = c.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { vm.deleteBookmarkFolder(folder.id, moveContentsToRoot = true); deleteFolderTarget = null }) {
                    Text(stringResource(R.string.folder_move_contents))
                }
            },
        )
    }
    moveFolderTarget?.let { folder ->
        val excluded = remember(library, folder) { library.descendantFolderIds(folder.id) }
        FolderPickerDialog(
            title = stringResource(R.string.bookmark_move_to),
            folders = library.folders.filter { it.id !in excluded },
            onDismiss = { moveFolderTarget = null },
            onPick = { targetId -> vm.moveBookmarkFolder(folder.id, targetId); moveFolderTarget = null },
        )
    }
    editBookmarkTarget?.let { bookmark ->
        EditBookmarkDialog(
            bookmark = bookmark,
            onDismiss = { editBookmarkTarget = null },
            onSave = { title, url ->
                vm.editBookmark(bookmark.folderId, bookmark.url, title, url)
                editBookmarkTarget = null
            },
        )
    }
    moveBookmarkTarget?.let { bookmark ->
        FolderPickerDialog(
            title = stringResource(R.string.bookmark_move_to),
            folders = library.folders,
            onDismiss = { moveBookmarkTarget = null },
            onPick = { targetId ->
                vm.moveBookmarkTo(bookmark.url, bookmark.folderId, targetId)
                moveBookmarkTarget = null
            },
        )
    }
}

/** What the folder-name dialog is doing. */
private sealed interface FolderNameTarget {
    data class Create(val parentId: String?) : FolderNameTarget
    data class Rename(val folder: BookmarkFolder) : FolderNameTarget
}

@Composable
private fun FolderRow(
    folder: BookmarkFolder,
    count: Int,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onMove: () -> Unit,
) {
    val c = Deeper.colors
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clickable { onOpen() }.padding(vertical = DeeperTokens.Space8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Folder, contentDescription = null, tint = c.primary, modifier = Modifier.size(DeeperTokens.IconLarge))
        Column(Modifier.weight(1f).padding(start = DeeperTokens.Space12)) {
            Text(folder.name, style = MaterialTheme.typography.bodyLarge, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(count.toString(), style = MaterialTheme.typography.bodySmall.merge(NumberStyle), color = c.textMuted)
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.action_more)) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text(stringResource(R.string.folder_rename)) }, onClick = { menu = false; onRename() })
                DropdownMenuItem(text = { Text(stringResource(R.string.bookmark_move_to)) }, onClick = { menu = false; onMove() })
                DropdownMenuItem(text = { Text(stringResource(R.string.folder_delete)) }, onClick = { menu = false; onDelete() })
            }
        }
    }
}

@Composable
private fun BookmarkRow(
    bookmark: FolderBookmark,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
) {
    val c = Deeper.colors
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clickable { onOpen() }.padding(vertical = DeeperTokens.Space8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SiteIcon(bookmark.url, bookmark.title, Modifier.size(36.dp))
        Spacer(Modifier.width(DeeperTokens.Space12))
        Column(Modifier.weight(1f)) {
            Text(bookmark.title, style = MaterialTheme.typography.bodyLarge, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(bookmark.url, style = MaterialTheme.typography.bodySmall, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.action_more)) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text(stringResource(R.string.bookmark_edit)) }, onClick = { menu = false; onEdit() })
                DropdownMenuItem(text = { Text(stringResource(R.string.bookmark_move_to)) }, onClick = { menu = false; onMove() })
                DropdownMenuItem(text = { Text(stringResource(R.string.action_delete)) }, onClick = { menu = false; onDelete() })
            }
        }
    }
}

@Composable
private fun FolderNameDialog(initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.folder_name)) },
        text = {
            DeeperTextField(value = name, onValueChange = { name = it }, modifier = Modifier.fillMaxWidth())
        },
        confirmButton = {
            TextButton(onClick = { onSave(name) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

@Composable
private fun EditBookmarkDialog(bookmark: FolderBookmark, onDismiss: () -> Unit, onSave: (String, String) -> Unit) {
    var title by remember { mutableStateOf(bookmark.title) }
    var url by remember { mutableStateOf(bookmark.url) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.bookmark_edit)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(DeeperTokens.Space8)) {
                DeeperTextField(value = title, onValueChange = { title = it }, modifier = Modifier.fillMaxWidth())
                DeeperTextField(value = url, onValueChange = { url = it }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(title, url) }, enabled = url.isNotBlank()) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

/** A simple folder chooser: the root plus the given folders, shown by name. */
@Composable
private fun FolderPickerDialog(
    title: String,
    folders: List<BookmarkFolder>,
    onDismiss: () -> Unit,
    onPick: (String?) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            LazyColumn(Modifier.fillMaxWidth()) {
                item {
                    Text(
                        stringResource(R.string.folder_root),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.fillMaxWidth().clickable { onPick(null) }.padding(vertical = DeeperTokens.Space12),
                    )
                }
                items(folders, key = { it.id }) { folder ->
                    Text(
                        folder.name,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.fillMaxWidth().clickable { onPick(folder.id) }.padding(vertical = DeeperTokens.Space12),
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}
