package com.deeper.download.ui

import android.app.Activity
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Settings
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.deeper.download.R
import com.deeper.download.deeperApp
import com.deeper.download.platform.BrowserController
import kotlinx.coroutines.launch

private enum class Tab(val label: Int, val icon: ImageVector) {
    Downloads(R.string.nav_downloads, Icons.Rounded.Download),
    Browser(R.string.nav_browser, Icons.Rounded.Public),
    Torrent(R.string.nav_torrent, DeeperIcons.Magnet),
    Settings(R.string.nav_settings, Icons.Rounded.Settings),
}

@Composable
fun AppRoot(
    incomingLink: String?,
    incomingMagnet: String?,
    incomingTorrent: Uri?,
    onIncomingConsumed: () -> Unit,
    /** Called when a download was started. Returns true when files will go to the app folder because storage access was refused. */
    onDownloadStarted: () -> Boolean,
) {
    val vm: DownloadsViewModel = viewModel()
    val torrentVm: TorrentViewModel = viewModel()
    val c = Deeper.colors
    val context = LocalContext.current
    val app = context.deeperApp
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var tab by rememberSaveable { mutableStateOf(Tab.Downloads.ordinal) }
    var detailsId by rememberSaveable { mutableStateOf<Long?>(null) }
    var torrentDetailsId by rememberSaveable { mutableStateOf<Long?>(null) }
    var showFiles by rememberSaveable { mutableStateOf(false) }
    var showAdd by rememberSaveable { mutableStateOf(false) }
    var prefill by rememberSaveable { mutableStateOf("") }
    var showTorrentAdd by rememberSaveable { mutableStateOf(false) }
    var torrentPrefill by rememberSaveable { mutableStateOf("") }
    val downloadsList = rememberLazyListState()
    val selection by vm.selection.collectAsStateWithLifecycle()
    val online by app.network.online.collectAsStateWithLifecycle()

    // The one browser. It lives as long as the screen, so switching tabs keeps the page.
    val controller = remember { BrowserController(context, app.protection) { app.settings.settings.value.mediaDetection } }
    DisposableEffect(controller) { onDispose { controller.destroy() } }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, controller) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) controller.onPause()
            if (event == Lifecycle.Event.ON_RESUME) controller.onResume()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    SideEffect {
        controller.onMagnet = { magnet ->
            torrentPrefill = magnet
            showTorrentAdd = true
            tab = Tab.Torrent.ordinal
        }
        // A download offered by a web page always goes through the confirmation sheet first.
        controller.onDownloadRequest = { url ->
            prefill = url
            showAdd = true
        }
    }
    val fullscreen by controller.customView.collectAsStateWithLifecycle()

    val torrentFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch { torrentVm.onTorrentFile(uri) }
            torrentPrefill = ""
            showTorrentAdd = true
        }
    }

    LaunchedEffect(incomingLink) {
        if (incomingLink != null) {
            prefill = incomingLink
            showAdd = true
            tab = Tab.Downloads.ordinal
            detailsId = null
            onIncomingConsumed()
        }
    }
    LaunchedEffect(incomingMagnet) {
        if (incomingMagnet != null) {
            torrentPrefill = incomingMagnet
            showTorrentAdd = true
            tab = Tab.Torrent.ordinal
            detailsId = null
            torrentDetailsId = null
            onIncomingConsumed()
        }
    }
    LaunchedEffect(incomingTorrent) {
        if (incomingTorrent != null) {
            torrentPrefill = ""
            torrentVm.onTorrentFile(incomingTorrent)
            showTorrentAdd = true
            tab = Tab.Torrent.ordinal
            detailsId = null
            torrentDetailsId = null
            onIncomingConsumed()
        }
    }

    fun afterDownloadStarted() {
        val fallback = onDownloadStarted()
        scope.launch {
            snackbar.showSnackbar(context.getString(R.string.snack_added))
            if (fallback) snackbar.showSnackbar(context.getString(R.string.snack_storage_fallback))
        }
    }

    val openedDownload = detailsId
    val openedTorrent = torrentDetailsId
    Box(Modifier.fillMaxSize()) {
        when {
            openedDownload != null -> DetailsScreen(vm, openedDownload, onBack = { detailsId = null })
            openedTorrent != null -> TorrentDetailsScreen(torrentVm, openedTorrent, onBack = { torrentDetailsId = null })
            showFiles -> FilesScreen(vm, onBack = { showFiles = false })
            else -> {
                Scaffold(
                    containerColor = c.background,
                    snackbarHost = { SnackbarHost(snackbar) },
                    floatingActionButton = {
                        if (tab == Tab.Downloads.ordinal && selection.isEmpty()) {
                            FloatingActionButton(
                                onClick = { prefill = ""; showAdd = true },
                                containerColor = c.primary,
                                contentColor = c.onPrimary,
                            ) { Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.action_add_link)) }
                        } else if (tab == Tab.Torrent.ordinal) {
                            FloatingActionButton(
                                onClick = { torrentPrefill = ""; torrentVm.reset(); showTorrentAdd = true },
                                containerColor = c.primary,
                                contentColor = c.onPrimary,
                            ) { Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.torrent_add_magnet)) }
                        }
                    },
                    bottomBar = {
                        NavigationBar(containerColor = c.surface) {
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
                                onOpenFiles = { showFiles = true },
                                online = online,
                            )
                            Tab.Browser -> BrowserScreen(
                                controller = controller,
                                vm = vm,
                                online = online,
                                snackbar = snackbar,
                                onOpenDownloads = { tab = Tab.Downloads.ordinal },
                                onAddLink = { prefill = it; showAdd = true },
                                onMediaDownloadStarted = ::afterDownloadStarted,
                            )
                            Tab.Torrent -> TorrentScreen(
                                vm = torrentVm,
                                online = online,
                                onOpenDetails = { torrentDetailsId = it },
                                onAdd = { torrentPrefill = ""; torrentVm.reset(); showTorrentAdd = true },
                                onImportFile = { torrentFilePicker.launch(arrayOf("*/*")) },
                            )
                            Tab.Settings -> SettingsScreen(onClearBrowsingData = controller::clearBrowsingData)
                        }
                    }
                }
            }
        }

        if (showAdd) {
            AddLinkSheet(
                vm = vm,
                initialUrl = prefill,
                onDismiss = { showAdd = false },
                onStarted = { showAdd = false; afterDownloadStarted() },
                onMagnet = { magnet ->
                    showAdd = false
                    torrentPrefill = magnet
                    showTorrentAdd = true
                    tab = Tab.Torrent.ordinal
                },
            )
        }
        if (showTorrentAdd) {
            TorrentAddSheet(
                vm = torrentVm,
                initialMagnet = torrentPrefill,
                snackbar = snackbar,
                onDismiss = { showTorrentAdd = false },
                onPickFile = { torrentFilePicker.launch(arrayOf("*/*")) },
            )
        }
        fullscreen?.let { FullscreenVideo(it, onExit = controller::hideCustomView) }
    }
}

/** The page's own video player, shown over everything with the system bars hidden. */
@Composable
private fun FullscreenVideo(view: View, onExit: () -> Unit) {
    val host = LocalView.current
    val activity = LocalContext.current as? Activity
    BackHandler(onBack = onExit)
    DisposableEffect(Unit) {
        val controller = activity?.window?.let { WindowCompat.getInsetsController(it, host) }
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { controller?.show(WindowInsetsCompat.Type.systemBars()) }
    }
    AndroidView(
        factory = {
            (view.parent as? ViewGroup)?.removeView(view)
            view
        },
        modifier = Modifier.fillMaxSize().background(Color.Black),
    )
}
