package com.deeper.download.ui

import android.content.ActivityNotFoundException
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deeper.download.R
import com.deeper.download.core.FileCategory
import com.deeper.download.core.Format
import com.deeper.download.engine.DownloadItem
import com.deeper.download.engine.DownloadStatus
import com.deeper.download.platform.FileActions
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

/** Finished downloads grouped by file type. Everything here comes from the real download list. */
@Composable
fun FilesScreen(vm: DownloadsViewModel, onBack: () -> Unit) {
    val c = Deeper.colors
    val all by vm.items.collectAsStateWithLifecycle()
    val done = remember(all) { all.filter { it.status == DownloadStatus.COMPLETED } }
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf<DownloadItem?>(null) }
    val category = chosen?.let { name -> FileCategory.entries.firstOrNull { it.name == name } }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    BackHandler { if (category != null) chosen = null else onBack() }

    fun say(text: String) {
        scope.launch { snackbar.showSnackbar(text) }
    }

    fun open(item: DownloadItem) {
        scope.launch {
            if (!vm.fileStillExists(item)) {
                say(context.getString(R.string.snack_file_missing))
                return@launch
            }
            val intent = FileActions.openIntent(context, item) ?: return@launch
            try {
                context.startActivity(intent)
            } catch (e: ActivityNotFoundException) {
                say(context.getString(R.string.snack_no_app))
            }
        }
    }

    fun share(item: DownloadItem) {
        scope.launch {
            if (!vm.fileStillExists(item)) {
                say(context.getString(R.string.snack_file_missing))
                return@launch
            }
            FileActions.shareIntent(context, item)?.let { context.startActivity(it) }
        }
    }

    Scaffold(containerColor = c.background, snackbarHost = { SnackbarHost(snackbar) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { if (category != null) chosen = null else onBack() }) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.action_back), tint = c.textPrimary)
                }
                Text(
                    stringResource(if (category == null) R.string.files_title else categoryLabel(category)),
                    style = MaterialTheme.typography.titleLarge,
                    color = c.textPrimary,
                )
            }
            if (category == null) {
                Text(
                    stringResource(R.string.files_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textSecondary,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(FileCategory.entries.toList(), key = { it.name }) { cat ->
                        val inCat = done.filter { it.category == cat }
                        CategoryCard(cat, inCat.size, inCat.sumOf { it.totalBytes.coerceAtLeast(it.downloadedBytes) }) { chosen = cat.name }
                    }
                }
            } else {
                val list = done.filter { it.category == category }.sortedByDescending { it.createdAt }
                if (list.isEmpty()) {
                    EmptyState(stringResource(R.string.files_empty_title), stringResource(R.string.files_empty_body))
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(list, key = { it.id }) { item ->
                            FileRow(item, onOpen = { open(item) }, onShare = { share(item) }, onDelete = { confirmDelete = item })
                        }
                    }
                }
            }
        }
    }

    confirmDelete?.let { item ->
        DeleteDialog(
            items = listOf(item),
            onDismiss = { confirmDelete = null },
            onConfirm = { withFile ->
                vm.remove(setOf(item.id), withFile)
                confirmDelete = null
            },
        )
    }
}

@Composable
private fun CategoryCard(category: FileCategory, count: Int, bytes: Long, onClick: () -> Unit) {
    val c = Deeper.colors
    val shape = MaterialTheme.shapes.large
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(c.surface)
            .border(1.dp, c.border, shape)
            .clickable(onClick = onClick)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        FileTypeBadge(category)
        Text(stringResource(categoryLabel(category)), style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
        Text(
            if (count == 0) stringResource(R.string.files_none) else "$count · ${Format.bytes(bytes)}",
            style = MaterialTheme.typography.bodySmall.merge(NumberStyle),
            color = c.textSecondary,
        )
    }
}

@Composable
private fun FileRow(item: DownloadItem, onOpen: () -> Unit, onShare: () -> Unit, onDelete: () -> Unit) {
    val c = Deeper.colors
    val shape = MaterialTheme.shapes.large
    val date = remember(item.createdAt) { DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(item.createdAt)) }
    Row(
        Modifier.fillMaxWidth().clip(shape).background(c.surface).border(1.dp, c.border, shape).clickable(onClick = onOpen).padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FileTypeBadge(item.category)
        Spacer(Modifier.size(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(item.fileName, style = MaterialTheme.typography.titleSmall, color = c.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(Format.bytes(item.totalBytes.coerceAtLeast(item.downloadedBytes)).takeIf { item.downloadedBytes > 0 || item.totalBytes > 0 }, date).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall.merge(NumberStyle),
                color = c.textSecondary,
            )
        }
        IconButton(onClick = onOpen) { Icon(Icons.AutoMirrored.Rounded.OpenInNew, stringResource(R.string.action_open), tint = c.primary) }
        IconButton(onClick = onShare) { Icon(Icons.Rounded.Share, stringResource(R.string.action_share), tint = c.textSecondary) }
        IconButton(onClick = onDelete) { Icon(Icons.Rounded.Delete, stringResource(R.string.action_delete), tint = c.textSecondary) }
    }
}
