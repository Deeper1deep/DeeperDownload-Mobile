package com.deeper.download.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.deeper.download.R
import kotlinx.coroutines.launch

private enum class Tab(val label: Int, val icon: ImageVector) {
    Downloads(R.string.nav_downloads, Icons.Rounded.Download),
    Browser(R.string.nav_browser, Icons.Rounded.Public),
    Torrent(R.string.nav_torrent, Icons.Rounded.SwapVert),
    Settings(R.string.nav_settings, Icons.Rounded.Settings),
}

@Composable
fun AppRoot(
    incomingLink: String?,
    onIncomingConsumed: () -> Unit,
    /** Called when a download was started. Returns true when files will go to the app folder because storage access was refused. */
    onDownloadStarted: () -> Boolean,
) {
    val vm: DownloadsViewModel = viewModel()
    val c = Deeper.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var tab by rememberSaveable { mutableStateOf(Tab.Downloads.ordinal) }
    var detailsId by rememberSaveable { mutableStateOf<Long?>(null) }
    var showAdd by rememberSaveable { mutableStateOf(false) }
    var prefill by rememberSaveable { mutableStateOf("") }
    var browserFullscreen by remember { mutableStateOf(false) }
    val browserVm: BrowserViewModel = viewModel()
    val view = LocalView.current
    val downloadsList = rememberLazyListState()
    val selection by vm.selection.collectAsStateWithLifecycle()

    LaunchedEffect(incomingLink) {
        if (incomingLink != null) {
            prefill = incomingLink
            showAdd = true
            tab = Tab.Downloads.ordinal
            detailsId = null
            onIncomingConsumed()
        }
    }

    LaunchedEffect(browserFullscreen) {
        val window = (view.context as? android.app.Activity)?.window ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(window, view)
        if (browserFullscreen) controller.hide(WindowInsetsCompat.Type.systemBars()) else controller.show(WindowInsetsCompat.Type.systemBars())
    }

    val opened = detailsId
    if (opened != null) {
        DetailsScreen(vm, opened, onBack = { detailsId = null })
        return
    }

    Scaffold(
        containerColor = if (tab == Tab.Browser.ordinal && !browserFullscreen) c.surface else c.background,
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            if (tab == Tab.Downloads.ordinal && selection.isEmpty()) {
                FloatingActionButton(
                    onClick = { prefill = ""; showAdd = true },
                    containerColor = c.primary,
                    contentColor = c.onPrimary,
                ) { Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.action_add_link)) }
            }
        },
        bottomBar = {
            if (!browserFullscreen) NavigationBar(containerColor = c.surface) {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t.ordinal,
                        onClick = { tab = t.ordinal },
                        icon = { Icon(t.icon, contentDescription = null) },
                        label = { Text(stringResource(t.label)) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = c.onPrimaryContainer,
                            selectedTextColor = c.primary,
                            indicatorColor = c.primaryContainer,
                            unselectedIconColor = c.textSecondary,
                            unselectedTextColor = c.textSecondary,
                        ),
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (Tab.entries[tab]) {
                Tab.Downloads -> DownloadsScreen(
                    vm = vm,
                    listState = downloadsList,
                    snackbar = snackbar,
                    onAddLink = { prefill = ""; showAdd = true },
                    onOpenDetails = { detailsId = it },
                )
                Tab.Browser -> BrowserScreen(
                    vm = browserVm,
                    snackbar = snackbar,
                    onLinkDownload = { link -> prefill = link; showAdd = true },
                    onAdded = {
                        val fallback = onDownloadStarted()
                        scope.launch {
                            snackbar.showSnackbar(context.getString(R.string.snack_added))
                            if (fallback) snackbar.showSnackbar(context.getString(R.string.snack_storage_fallback))
                        }
                    },
                    onFullscreen = { browserFullscreen = it },
                )
                Tab.Torrent -> ComingSoonScreen(stringResource(R.string.torrent_soon_title), stringResource(R.string.torrent_soon_body))
                Tab.Settings -> SettingsScreen()
            }
        }
    }

    if (showAdd) {
        AddLinkSheet(
            vm = vm,
            initialUrl = prefill,
            onDismiss = { showAdd = false },
            onStarted = {
                showAdd = false
                val fallback = onDownloadStarted()
                scope.launch {
                    snackbar.showSnackbar(context.getString(R.string.snack_added))
                    if (fallback) snackbar.showSnackbar(context.getString(R.string.snack_storage_fallback))
                }
            },
        )
    }
}
