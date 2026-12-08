package com.deeper.download.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Settings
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
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.background
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deeper.download.core.NotificationPermissionAction
import com.deeper.download.core.notificationPermissionAction
import com.deeper.download.core.shouldShowOnboarding
import com.deeper.download.deeperApp
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.deeper.download.R
import com.deeper.download.core.ChangelogEntry
import com.deeper.download.core.clipboardOfferLink
import com.deeper.download.core.entryForVersion
import com.deeper.download.core.shouldShowWhatsNew
import kotlinx.coroutines.launch

private enum class Tab(val label: Int, val icon: ImageVector, val selectedIcon: ImageVector) {
    Downloads(R.string.nav_downloads, Icons.Outlined.FileDownload, Icons.Rounded.Download),
    Browser(R.string.nav_browser, Icons.Outlined.Public, Icons.Rounded.Public),
    Torrent(R.string.nav_torrent, Icons.Rounded.SwapVert, Icons.Rounded.SwapVert),
    Settings(R.string.nav_settings, Icons.Outlined.Settings, Icons.Rounded.Settings),
}

@Composable
fun AppRoot(
    incomingLink: String?,
    onIncomingConsumed: () -> Unit,
    /** A web page to show in the browser (from a home-screen shortcut). */
    incomingPage: String?,
    onPageConsumed: () -> Unit,
    /** Called when a download was started. Returns true when files will go to the app folder because storage access was refused. */
    onDownloadStarted: () -> Boolean,
) {
    val vm: DownloadsViewModel = viewModel()
    val torrentVm: TorrentViewModel = viewModel()
    val c = Deeper.colors
    val context = LocalContext.current
    val repo = context.deeperApp.settings
    val appSettings by repo.settings.collectAsStateWithLifecycle()
    var showNotifExplain by remember { mutableStateOf(false) }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        repo.update { it.copy(notificationAsked = true) }
    }

    // A download just started: the existing permission/storage flow runs,
    // and the notification permission is asked for here — the first
    // sensible moment — with a short explanation first (never at launch).
    fun handleDownloadStarted(): Boolean {
        val fallback = onDownloadStarted()
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (notificationPermissionAction(Build.VERSION.SDK_INT, granted, appSettings.notificationAsked, canAskAgain = false) ==
            NotificationPermissionAction.ASK_WITH_EXPLANATION
        ) {
            showNotifExplain = true
        }
        return fallback
    }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var tab by rememberSaveable { mutableStateOf(Tab.Downloads.ordinal) }
    var detailsId by rememberSaveable { mutableStateOf<Long?>(null) }
    var showFiles by rememberSaveable { mutableStateOf(false) }
    var showAdd by rememberSaveable { mutableStateOf(false) }
    var prefill by rememberSaveable { mutableStateOf("") }
    var privatePrefill by rememberSaveable { mutableStateOf<String?>(null) }
    var browserFullscreen by remember { mutableStateOf(false) }
    val browserVm: BrowserViewModel = viewModel()
    val updateVm: AppUpdateViewModel = viewModel()
    val updateState by updateVm.state.collectAsStateWithLifecycle()
    val updateLinkState by updateVm.linkState.collectAsStateWithLifecycle()
    val view = LocalView.current
    val downloadsList = rememberLazyListState()
    val selection by vm.selection.collectAsStateWithLifecycle()

    // What's New: after an update, show the current version's changelog
    // entry once. A first install only records the version (no dialog).
    val settingsRepo = context.deeperApp.settings
    val currentVersionCode = remember {
        runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode.toInt() else @Suppress("DEPRECATION") info.versionCode
        }.getOrDefault(0)
    }
    val changelog = remember { loadChangelog(context) }
    var whatsNewEntry by remember { mutableStateOf<ChangelogEntry?>(null) }
    LaunchedEffect(currentVersionCode) {
        if (currentVersionCode > 0) {
            val lastSeen = settingsRepo.settings.value.lastSeenVersionCode
            when {
                shouldShowWhatsNew(lastSeen, currentVersionCode) ->
                    whatsNewEntry = entryForVersion(changelog, currentVersionCode)
                lastSeen == 0 ->
                    settingsRepo.update { it.copy(lastSeenVersionCode = currentVersionCode) }
            }
        }
    }

    // Update check: once per app start, throttled to once per 12 hours
    // inside the view model. Never downloads anything on its own; it
    // only learns whether a newer version exists.
    LaunchedEffect(Unit) {
        updateVm.check(manual = false)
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

    // Clipboard watch: every time the app comes to the front (and at first open), if the
    // clipboard holds a link that was never offered before, offer it once (the offered link is
    // remembered in a small preferences file, so the same link never gets offered twice).
    // Android only lets the foreground app read the clipboard, so "resume" is the earliest moment.
    LaunchedEffect(incomingPage) {
        if (incomingPage != null) {
            browserVm.openInNewTab(incomingPage)
            tab = Tab.Browser.ordinal
            detailsId = null
            showFiles = false
            onPageConsumed()
        }
    }

    // Clipboard offer: once per app open, if the clipboard holds a link that
    // was never offered before, offer it once (the offered link is remembered
    // in a small preferences file, so the same link never gets offered twice).
    var clipboardOffer by remember { mutableStateOf<String?>(null) }
    val clipboardLifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(clipboardLifecycleOwner) {
        val check = {
            val prefs = context.getSharedPreferences("clipboard_offer", android.content.Context.MODE_PRIVATE)
            val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
            val text = runCatching {
                clipboard?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
            }.getOrNull()
            val offer = clipboardOfferLink(text, prefs.getString("last_offered_url", null))
            if (offer != null) {
                prefs.edit().putString("last_offered_url", offer).apply()
                clipboardOffer = offer
            }
        }
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) check()
        }
        clipboardLifecycleOwner.lifecycle.addObserver(observer)
        onDispose { clipboardLifecycleOwner.lifecycle.removeObserver(observer) }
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
    if (showFiles) {
        FilesScreen(vm, onBack = { showFiles = false })
        return
    }

    if (shouldShowOnboarding(appSettings.onboardingDone)) {
        OnboardingScreen(onDone = { repo.update { it.copy(onboardingDone = true) } })
        return
    }

    Scaffold(
        containerColor = if (tab == Tab.Browser.ordinal && !browserFullscreen) c.surface else c.background,
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            if (tab == Tab.Downloads.ordinal && selection.isEmpty()) {
                FloatingActionButton(
                    onClick = { prefill = ""; privatePrefill = null; showAdd = true },
                    containerColor = c.primary,
                    contentColor = androidx.compose.ui.graphics.Color.White,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(Radii.lg),
                ) { Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.action_add_link)) }
            }
        },
        bottomBar = {
            if (!browserFullscreen) androidx.compose.foundation.layout.Column {
                // Clipboard offer: a slim bar directly above the navigation bar. It lives in the bottom bar slot so the
                // Scaffold reserves its height: it never covers content and the + button sits above it.
                val offer = clipboardOffer
                if (offer != null && tab == Tab.Downloads.ordinal) {
                    ClipboardOfferBanner(
                        link = offer,
                        onDownload = {
                            clipboardOffer = null
                            prefill = offer
                            showAdd = true
                        },
                        onDismiss = { clipboardOffer = null },
                    )
                }
                DeeperBottomBar(
                    items = Tab.entries.map { t -> BottomBarItem(stringResource(t.label), t.icon, t.selectedIcon) },
                    selected = tab,
                    onSelect = { tab = it },
                )
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (Tab.entries[tab]) {
                Tab.Downloads -> DownloadsScreen(
                    vm = vm,
                    listState = downloadsList,
                    snackbar = snackbar,
                    onAddLink = { prefill = ""; privatePrefill = null; showAdd = true },
                    onOpenDetails = { detailsId = it },
                    onOpenFiles = { showFiles = true },
                )
                Tab.Browser -> BrowserScreen(
                    vm = browserVm,
                    snackbar = snackbar,
                    onLinkDownload = { link, isPrivate -> prefill = link; privatePrefill = link.takeIf { isPrivate }; showAdd = true },
                    onAdded = {
                        val fallback = handleDownloadStarted()
                        scope.launch {
                            snackbar.showSnackbar(context.getString(R.string.snack_added))
                            if (fallback) snackbar.showSnackbar(context.getString(R.string.snack_storage_fallback))
                        }
                    },
                    onFullscreen = { browserFullscreen = it },
                    onOpenDownloads = { tab = Tab.Downloads.ordinal },
                    onOpenSettings = { tab = Tab.Settings.ordinal },
                    onExit = {
                        // Private data goes first. Running downloads keep their foreground service.
                        browserVm.closePrivateTabs()
                        (view.context as? android.app.Activity)?.finishAndRemoveTask()
                    },
                )
                Tab.Torrent -> TorrentListScreen(torrentVm)
                Tab.Settings -> SettingsScreen()
            }
            if (tab == Tab.Downloads.ordinal) {
                Column(
                    Modifier.align(Alignment.TopCenter).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (updateState.bannerVisible) {
                        val updateManifest = updateState.manifest
                        if (updateManifest != null) {
                            UpdateBanner(
                                manifest = updateManifest,
                                onUpdate = { updateVm.onUpdateTapped() },
                                onDismiss = { updateVm.dismissBanner() },
                            )
                        }
                    }
                }
            }
        }
    }

    // Update dialogs (confirmation, download progress, forced update,
    // unknown-sources): rendered once here, for every tab.
    UpdateDialogs(vm = updateVm, state = updateState, linkState = updateLinkState)

    if (showNotifExplain) {
        AlertDialog(
            onDismissRequest = { showNotifExplain = false },
            title = { Text(stringResource(R.string.notif_explain_title)) },
            text = { Text(stringResource(R.string.notif_explain_body)) },
            confirmButton = {
                TextButton(onClick = {
                    showNotifExplain = false
                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }) { Text(stringResource(R.string.notif_allow)) }
            },
            dismissButton = {
                TextButton(onClick = { showNotifExplain = false }) { Text(stringResource(R.string.notif_not_now)) }
            },
        )
    }

    if (showAdd) {
        // Set before the sheet probes the link (its effects run after this composition).
        vm.privateLink = privatePrefill?.takeIf { it == prefill }
        AddLinkSheet(
            vm = vm,
            initialUrl = prefill,
            onDismiss = { showAdd = false },
            onStarted = {
                showAdd = false
                val fallback = handleDownloadStarted()
                scope.launch {
                    snackbar.showSnackbar(context.getString(R.string.snack_added))
                    if (fallback) snackbar.showSnackbar(context.getString(R.string.snack_storage_fallback))
                }
            },
        )
    }
    whatsNewEntry?.let { entry ->
        WhatsNewDialog(entry = entry, onDismiss = {
            whatsNewEntry = null
            settingsRepo.update { it.copy(lastSeenVersionCode = currentVersionCode) }
        })
    }

}

/** Slim "Download this link?" bar shown once when the clipboard holds a new link; sits above the bottom navigation. */
@Composable
private fun ClipboardOfferBanner(
    link: String,
    onDownload: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Deeper.colors
    androidx.compose.foundation.layout.Row(
        modifier
            .fillMaxWidth()
            .background(c.elevated)
            .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(4.dp),
    ) {
        androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.clipboard_title), style = androidx.compose.material3.MaterialTheme.typography.labelLarge, color = c.textPrimary, maxLines = 1)
            Text(
                link,
                style = androidx.compose.material3.MaterialTheme.typography.bodySmall.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Ltr),
                color = c.textSecondary,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
        }
        androidx.compose.material3.TextButton(onClick = onDismiss) {
            Text(stringResource(R.string.clipboard_dismiss), color = c.textSecondary)
        }
        androidx.compose.material3.TextButton(onClick = onDownload) {
            Text(stringResource(R.string.clipboard_download), color = c.primary)
        }
    }
}
