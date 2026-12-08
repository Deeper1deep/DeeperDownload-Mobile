package com.deeper.download.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material3.FilterChip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import android.content.Intent
import android.text.format.DateUtils
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Tab
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material.icons.rounded.CheckCircle
import com.deeper.download.core.isDuplicateDownload
import com.deeper.download.deeperApp
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deeper.download.R
import com.deeper.download.core.RequestContext
import com.deeper.download.core.RequestHeaders
import com.deeper.download.core.SheetRoute
import com.deeper.download.core.SheetRouting
import com.deeper.download.browser.BrowserController
import com.deeper.download.browser.DetectedMedia
import com.deeper.download.browser.ListStatus
import com.deeper.download.browser.MediaDisplay
import com.deeper.download.browser.MediaKind
import com.deeper.download.browser.MediaSource
import com.deeper.download.browser.UrlInput
import com.deeper.download.core.FailReason
import com.deeper.download.core.MediaTab
import com.deeper.download.core.MediaTabKind
import com.deeper.download.core.extensionOf
import com.deeper.download.core.groupMediaByTab
import com.deeper.download.core.mediaGroupFor
import com.deeper.download.core.qualityLabel
import com.deeper.download.core.qualitySizeText
import com.deeper.download.core.streamQualityLabel
import com.deeper.download.core.SiteSecurity
import com.deeper.download.core.siteSecurity
import com.deeper.download.core.Format
import kotlinx.coroutines.launch
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserScreen(
    vm: BrowserViewModel,
    snackbar: SnackbarHostState,
    /** The page asked to download this link. */
    onLinkDownload: (String, Boolean) -> Unit,
    /** Called after something was added to the downloads, to ask for storage access if needed. */
    onAdded: () -> Unit,
    onFullscreen: (Boolean) -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenSettings: () -> Unit,
    onExit: () -> Unit,
) {
    val c = Deeper.colors
    val tabs by vm.tabs.collectAsStateWithLifecycle()
    val activeTabId by vm.activeTabId.collectAsStateWithLifecycle()
    val controller = vm.controller
    val activeTab = tabs.firstOrNull { it.id == activeTabId }
    val incognito = activeTab?.incognito == true
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var showMedia by rememberSaveable { mutableStateOf(false) }
    var showProtection by rememberSaveable { mutableStateOf(false) }
    var showSitePermissions by rememberSaveable { mutableStateOf(false) }
    var library by rememberSaveable { mutableStateOf<LibraryTab?>(null) }
    var showHistoryManager by rememberSaveable { mutableStateOf(false) }
    var showBookmarksManager by rememberSaveable { mutableStateOf(false) }
    var showTabs by rememberSaveable { mutableStateOf(false) }
    var showSecurity by remember { mutableStateOf(false) }
    var showExit by remember { mutableStateOf(false) }
    /** The home screen laid over a loaded page (the Home button). */
    var homeOverPage by rememberSaveable(activeTabId) { mutableStateOf(false) }
    var showZoom by remember { mutableStateOf(false) }
    var findOpen by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var showPageTools by remember { mutableStateOf(false) }
    var addrText by remember { mutableStateOf("") }
    var addrFocused by remember { mutableStateOf(false) }
    val session by vm.protection.session.collectAsStateWithLifecycle()
    val blockedNow = session.ads + session.trackers + session.popups
    val fullscreenView = controller.customView
    val blank = controller.url.isEmpty() && !controller.loading
    val atHome = blank || homeOverPage
    val security = if (atHome) SiteSecurity.NONE else siteSecurity(controller.url, controller.certificateError)
    val adBlockOn by vm.protection.enabled.collectAsStateWithLifecycle()
    val bookmarks by vm.bookmarks.collectAsStateWithLifecycle()
    val bookmarked = controller.url.isNotEmpty() && bookmarks.any { it.url == controller.url }
    fun say(message: Int) {
        scope.launch { snackbar.showSnackbar(context.getString(message)) }
    }
    fun open(address: String) {
        // What was searched for is remembered (never from a private tab), for the address bar's search history.
        if (!incognito && com.deeper.download.core.isSearchInput(address)) {
            com.deeper.download.platform.BrowserExtras.get(context).recordSearch(address.trim())
        }
        addrFocused = false
        homeOverPage = false
        focusManager.clearFocus()
        keyboard?.hide()
        controller.load(address)
    }

    DisposableEffect(activeTabId) {
        controller.setActive(true)
        // A tab shown for the first time loads what it was restored with. A
        // tab with nothing yet stays on the home screen (quick links) until
        // the user types an address or taps a quick link: nothing auto-loads.
        if (controller.url.isEmpty() && !controller.loading) {
            activeTab?.url?.takeIf { it.isNotBlank() }?.let { controller.load(it) }
        }
        onDispose { controller.setActive(false) }
    }
    LaunchedEffect(Unit) { vm.downloadLinks.collect { onLinkDownload(it.url, it.isPrivate) } }
    LaunchedEffect(fullscreenView) { onFullscreen(fullscreenView != null) }

    BackHandler(enabled = fullscreenView != null || controller.canGoBack || (homeOverPage && !blank)) {
        when {
            fullscreenView != null -> controller.exitFullscreen()
            homeOverPage -> homeOverPage = false
            else -> controller.goBack()
        }
    }

    Box(Modifier.fillMaxSize().background(c.background)) {
        Column(Modifier.fillMaxSize()) {
            if (fullscreenView == null && !atHome) {
                AddressBar(
                    controller = controller,
                    security = security,
                    incognito = incognito,
                    blockedNow = blockedNow,
                    onSecurity = { showSecurity = true },
                    onShield = { showProtection = true },
                    onSubmit = { open(it) },
                    onFieldChange = { text, focus -> addrText = text; addrFocused = focus },
                )
                Box(Modifier.fillMaxWidth().height(2.dp)) {
                    if (controller.loading) {
                        LinearProgressIndicator(
                            progress = { controller.progress },
                            modifier = Modifier.fillMaxWidth(),
                            color = c.primary,
                            trackColor = c.surfaceVariant,
                        )
                    }
                }
                if (addrFocused) {
                    // The address as it was loaded counts as "nothing typed yet".
                    val clipText = remember(addrFocused) { if (com.deeper.download.platform.BrowserExtras.get(context).settings.value.clipboardSuggest) clipboard.getText()?.text else null }
                    AddressSuggestionsPanel(
                        vm = vm,
                        text = if (addrText == controller.url) "" else addrText,
                        incognito = incognito,
                        clipboardText = clipText,
                        onPick = { open(it.url ?: it.text) },
                    )
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                // One AndroidView per tab: keyed by the tab id, so switching
                // tabs swaps in that tab's own WebView with its state intact.
                // A tab whose renderer died shows a recovery card instead; the dead WebView is never attached.
                if (!controller.rendererGone) {
                    key(activeTabId, controller.webView) {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = {
                                val view = controller.webView
                                (view.parent as? ViewGroup)?.removeView(view)
                                view
                            },
                        )
                    }
                }
                if (controller.rendererGone) {
                    Box(Modifier.fillMaxSize().background(c.background)) {
                        EmptyState(
                            title = stringResource(R.string.browser_crashed_title),
                            body = stringResource(R.string.browser_crashed_body),
                            action = { Button(onClick = { controller.recoverFromRendererGone() }) { Text(stringResource(R.string.action_retry)) } },
                        )
                    }
                } else if (atHome) {
                    if (incognito) {
                        // A private home has no search box of its own, so it keeps the address bar.
                        Column(Modifier.fillMaxSize().background(c.background)) {
                            AddressBar(
                                controller = controller,
                                security = SiteSecurity.NONE,
                                incognito = true,
                                blockedNow = 0,
                                onSecurity = {},
                                onShield = { showProtection = true },
                                onSubmit = { open(it) },
                            )
                            PrivateHome()
                        }
                    } else {
                        BrowserHome(
                            vm = vm,
                            onOpen = { open(it) },
                            onSeeHistory = { library = LibraryTab.HISTORY },
                            onProtection = { showProtection = true },
                        )
                    }
                } else if (controller.failed) {
                    Box(Modifier.fillMaxSize().background(c.background)) {
                        EmptyState(
                            title = stringResource(R.string.browser_error_title),
                            body = stringResource(R.string.browser_error_body),
                            action = { Button(onClick = { controller.reloadOrStop() }) { Text(stringResource(R.string.action_retry)) } },
                        )
                    }
                }
                if (controller.unresponsive && !controller.rendererGone) {
                    Column(
                        Modifier.align(Alignment.TopCenter).padding(12.dp)
                            .background(c.primaryContainer, MaterialTheme.shapes.medium).padding(12.dp),
                    ) {
                        Text(stringResource(R.string.browser_hung_title), style = MaterialTheme.typography.titleSmall)
                        Text(stringResource(R.string.browser_hung_body), style = MaterialTheme.typography.bodySmall)
                        if (controller.canTerminateRenderer) {
                            Button(onClick = { controller.terminateUnresponsiveRenderer() }) {
                                Text(stringResource(R.string.browser_hung_stop))
                            }
                        }
                    }
                }
                if (fullscreenView != null) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black),
                        factory = {
                            (fullscreenView.parent as? ViewGroup)?.removeView(fullscreenView)
                            fullscreenView
                        },
                    )
                }
                if (controller.media.isNotEmpty() && fullscreenView == null && !atHome) {
                    FloatingActionButton(
                        onClick = {
                            controller.scanNow()
                            showMedia = true
                        },
                        modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
                        containerColor = c.primary,
                        contentColor = c.onPrimary,
                    ) {
                        BadgedBox(badge = { Badge { Text(controller.media.size.toString()) } }) {
                            Icon(Icons.Rounded.Download, contentDescription = stringResource(R.string.media_download_button))
                        }
                    }
                }
            }
            if (fullscreenView == null) {
                if (findOpen) {
                    FindBar(
                        controller = controller,
                        onClose = {
                            findOpen = false
                            controller.clearFind()
                        },
                    )
                }
                BrowserBottomBar(
                    canBack = controller.canGoBack || (homeOverPage && !blank),
                    canForward = controller.canGoForward && !homeOverPage,
                    atHome = atHome,
                    incognito = incognito,
                    tabCount = tabs.size,
                    onBack = { if (homeOverPage) homeOverPage = false else controller.goBack() },
                    onForward = { controller.goForward() },
                    onHome = { findOpen = false; controller.clearFind(); homeOverPage = true },
                    onTabs = { vm.capturePreview(); showTabs = true },
                    onMenu = { menuOpen = true },
                )
            }
        }
        if (fullscreenView == null) {
            library?.let { start ->
                LibraryScreen(
                    vm = vm,
                    start = start,
                    onClose = { library = null },
                    onOpen = { url -> library = null; homeOverPage = false; vm.openEntry(url) },
                    onManageBookmarks = { showBookmarksManager = true },
                    onManageHistory = { showHistoryManager = true },
                )
            }
            if (showTabs) {
                TabsScreen(vm = vm, onClose = { showTabs = false }, onNewPrivate = { openPrivateTab(vm, context); showTabs = false })
            }
        }
    }

    if (menuOpen) {
        BrowserMenuSheet(
            state = BrowserMenuState(
                hasPage = !atHome && controller.url.startsWith("http"),
                desktop = activeTab?.desktop == true,
                adBlock = adBlockOn,
                bookmarked = bookmarked,
            ),
            actions = BrowserMenuActions(
                newTab = { vm.capturePreview(); vm.newTab() },
                newPrivateTab = { vm.capturePreview(); openPrivateTab(vm, context) },
                bookmarks = { library = LibraryTab.BOOKMARKS },
                readingList = { library = LibraryTab.READING },
                history = { library = LibraryTab.HISTORY },
                downloads = onOpenDownloads,
                toggleBookmark = { vm.toggleBookmark() },
                addToReadingList = { if (vm.addCurrentToReadingList()) say(R.string.bx_reading_added) },
                share = {
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, controller.url)
                    }
                    context.startActivity(Intent.createChooser(intent, null))
                },
                copyLink = {
                    clipboard.setText(AnnotatedString(controller.url))
                    say(R.string.browser_link_copied)
                },
                find = { findOpen = true },
                addToHomeScreen = {
                    // A private page must not leave a trace on the launcher without being told.
                    if (incognito) say(R.string.bx_private_no_pin)
                    else if (!pinPageToHomeScreen(context, controller.url, controller.title)) say(R.string.bx_pin_unsupported)
                },
                textZoom = { showZoom = true },
                toggleDesktop = { vm.toggleDesktopMode() },
                toggleAdBlock = { vm.protection.setEnabled(it) },
                protection = { showProtection = true },
                sitePermissions = { showSitePermissions = true },
                pageTools = { showPageTools = true },
                settings = onOpenSettings,
                exit = { showExit = true },
            ),
            onDismiss = { menuOpen = false },
        )
    }
    PageToolsHost(vm = vm, showTools = showPageTools, onDismissTools = { showPageTools = false }, snackbar = snackbar)
    if (showSecurity) {
        SecurityDialog(security = security, url = controller.url, onDismiss = { showSecurity = false })
    }
    if (showExit) {
        AlertDialog(
            onDismissRequest = { showExit = false },
            containerColor = Deeper.colors.surface,
            title = { Text(stringResource(R.string.bx_exit)) },
            text = { Text(stringResource(R.string.bx_exit_body)) },
            confirmButton = { TextButton(onClick = { showExit = false; onExit() }) { Text(stringResource(R.string.bx_exit)) } },
            dismissButton = { TextButton(onClick = { showExit = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }

    if (showMedia) {
        MediaSheet(
            vm = vm,
            onDismiss = { showMedia = false },
            onAdded = {
                showMedia = false
                onAdded()
            },
        )
    }
    PageInteractionHost(controller)
    if (showSitePermissions) {
        SitePermissionsSheet(onDismiss = { showSitePermissions = false })
    }
    if (showProtection) {
        ProtectionSheet(vm = vm, onDismiss = { showProtection = false })
    }
    if (showHistoryManager) {
        HistoryManagerSheet(
            vm = vm,
            onDismiss = { showHistoryManager = false },
            onOpen = { url -> showHistoryManager = false; vm.openEntry(url) },
        )
    }
    if (showBookmarksManager) {
        BookmarksManagerSheet(
            vm = vm,
            onDismiss = { showBookmarksManager = false },
            onOpen = { url -> showBookmarksManager = false; vm.openEntry(url) },
        )
    }
    if (showZoom) {
        ZoomDialog(
            zoom = activeTab?.textZoom ?: 100,
            onZoom = { vm.setTextZoom(it) },
            onDismiss = { showZoom = false },
        )
    }
}

/** The find-in-page bar: query, match count, previous/next, close. */
/** Opens a private tab, or says why it cannot be done: private tabs need a WebView that can isolate their data. */
private fun openPrivateTab(vm: BrowserViewModel, context: android.content.Context) {
    if (!vm.privateSupported) {
        android.widget.Toast.makeText(context, R.string.private_unsupported, android.widget.Toast.LENGTH_LONG).show()
        return
    }
    vm.newTab(incognito = true)
}

@Composable
private fun FindBar(controller: BrowserController, onClose: () -> Unit) {
    val c = Deeper.colors
    var query by remember { mutableStateOf("") }
    LaunchedEffect(query) { controller.findAll(query) }
    Row(
        Modifier.fillMaxWidth().background(c.surface).padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        BasicTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = c.textPrimary, textDirection = TextDirection.Ltr),
            cursorBrush = SolidColor(c.primary),
            modifier = Modifier.weight(1f).clip(CircleShape).background(c.surfaceVariant).padding(horizontal = 14.dp, vertical = 10.dp),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        Text(stringResource(R.string.browser_find_hint), style = MaterialTheme.typography.bodyMedium, color = c.textSecondary, maxLines = 1)
                    }
                    inner()
                }
            },
        )
        if (query.isNotEmpty()) {
            Text(
                "${controller.findCurrent}/${controller.findTotal}",
                style = MaterialTheme.typography.bodySmall.merge(NumberStyle),
                color = c.textSecondary,
            )
        }
        IconButton(onClick = { controller.findNext(false) }, enabled = controller.findTotal > 0) {
            Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = stringResource(R.string.browser_find_previous))
        }
        IconButton(onClick = { controller.findNext(true) }, enabled = controller.findTotal > 0) {
            Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = stringResource(R.string.browser_find_next))
        }
        IconButton(onClick = onClose) {
            Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.action_close))
        }
    }
}

/** Text zoom for the active tab, 50% to 200%. */
@Composable
private fun ZoomDialog(zoom: Int, onZoom: (Int) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Deeper.colors.surface,
        title = { Text(stringResource(R.string.browser_text_zoom)) },
        text = {
            Column {
                Text("$zoom%", style = MaterialTheme.typography.titleMedium.merge(NumberStyle))
                Slider(
                    value = zoom.toFloat(),
                    onValueChange = { onZoom(it.toInt()) },
                    valueRange = 50f..200f,
                    steps = 14,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
        },
    )
}

/** Security state, the address itself, reload/stop and the blocked counter. */
@Composable
private fun AddressBar(
    controller: BrowserController,
    security: SiteSecurity,
    incognito: Boolean,
    blockedNow: Int,
    onSecurity: () -> Unit,
    onShield: () -> Unit,
    onSubmit: (String) -> Unit,
    onFieldChange: (String, Boolean) -> Unit = { _, _ -> },
) {
    val c = Deeper.colors
    val addressLabel = stringResource(R.string.browser_address_hint)
    var field by remember { mutableStateOf(TextFieldValue("")) }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(field.text, focused) { onFieldChange(field.text, focused) }
    LaunchedEffect(controller.url, focused) {
        if (!focused) field = TextFieldValue(UrlInput.displayHost(controller.url))
    }
    Row(
        Modifier.fillMaxWidth().background(if (incognito) c.primaryContainer else c.surface).padding(start = Spacing.md, end = Spacing.xs, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).height(48.dp).clip(CircleShape).background(c.surfaceVariant)
                .border(BorderWidth.hairline, c.border, CircleShape).semantics { contentDescription = addressLabel },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SecurityIndicator(security, incognito, onSecurity)
            BasicTextField(
                value = field,
                onValueChange = { field = it },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = c.textPrimary, textDirection = TextDirection.Ltr),
                cursorBrush = SolidColor(c.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go, keyboardType = KeyboardType.Uri),
                keyboardActions = KeyboardActions(onGo = { onSubmit(field.text) }),
                modifier = Modifier.weight(1f).onFocusChanged { state ->
                    focused = state.isFocused
                    if (state.isFocused) field = TextFieldValue(controller.url, selection = TextRange(0, controller.url.length))
                },
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (field.text.isEmpty()) {
                            Text(addressLabel, style = MaterialTheme.typography.bodyMedium, color = c.textSecondary, maxLines = 1)
                        }
                        inner()
                    }
                },
            )
            IconButton(onClick = { controller.reloadOrStop() }) {
                if (controller.loading) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.browser_stop))
                } else {
                    Icon(Icons.Rounded.Refresh, contentDescription = stringResource(R.string.browser_reload))
                }
            }
        }
        IconButton(onClick = onShield) {
            BadgedBox(badge = { if (blockedNow > 0) Badge { Text(if (blockedNow > 99) "99+" else blockedNow.toString()) } }) {
                Icon(Icons.Rounded.Shield, contentDescription = stringResource(R.string.protection_title))
            }
        }
    }
}

private fun kindIcon(kind: MediaKind): ImageVector = when (kind) {
    MediaKind.VIDEO -> Icons.Rounded.Videocam
    MediaKind.AUDIO -> Icons.Rounded.MusicNote
    MediaKind.IMAGE -> Icons.Rounded.Image
    MediaKind.STREAM -> Icons.Rounded.LiveTv
    MediaKind.FILE -> Icons.AutoMirrored.Rounded.InsertDriveFile
}

@Composable
private fun kindLabel(kind: MediaKind): String = stringResource(
    when (kind) {
        MediaKind.VIDEO -> R.string.media_kind_video
        MediaKind.AUDIO -> R.string.media_kind_audio
        MediaKind.IMAGE -> R.string.media_kind_image
        MediaKind.STREAM -> R.string.media_kind_stream
        MediaKind.FILE -> R.string.media_kind_file
    },
)

/** The media sheet's filter chips: every item falls into exactly one. */
private enum class MediaChip { ALL, VIDEO, AUDIO, IMAGE, OTHER }

private fun DetectedMedia.chipKind(info: MediaInfo? = null): MediaChip = when {
    // A resolved stream whose every variant is sound-only is Audio,
    // even when the entry arrived as VIDEO (a YouTube page entry).
    info is MediaInfo.Stream && info.audioOnly -> MediaChip.AUDIO
    else -> when (kind) {
        MediaKind.VIDEO, MediaKind.STREAM -> MediaChip.VIDEO
        MediaKind.AUDIO -> MediaChip.AUDIO
        MediaKind.IMAGE -> MediaChip.IMAGE
        MediaKind.FILE -> MediaChip.OTHER
    }
}

private val mediaChipOptions = listOf(
    MediaChip.ALL to R.string.filter_all,
    MediaChip.VIDEO to R.string.media_tab_video,
    MediaChip.AUDIO to R.string.media_tab_audio,
    MediaChip.IMAGE to R.string.cat_image,
    MediaChip.OTHER to R.string.media_tab_other,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MediaSheet(vm: BrowserViewModel, onDismiss: () -> Unit, onAdded: () -> Unit) {
    val c = Deeper.colors
    val infos by vm.info.collectAsStateWithLifecycle()
    val items = vm.controller.media
    val downloads by LocalContext.current.deeperApp.engine.items.collectAsStateWithLifecycle()
    val existingUrls = remember(downloads) { downloads.map { it.url } }
    val tabs by vm.tabs.collectAsStateWithLifecycle()
    val activeTabId by vm.activeTabId.collectAsStateWithLifecycle()
    val activeIncognito = tabs.firstOrNull { it.id == activeTabId }?.incognito == true
    var chip by remember { mutableStateOf(MediaChip.ALL) }
    var preview by remember { mutableStateOf<DetectedMedia?>(null) }
    // A chip whose items vanished (after a refresh or a clear) falls back to All.
    val effectiveChip = if (chip != MediaChip.ALL && items.none { it.chipKind(infos[it.url]) == chip }) MediaChip.ALL else chip
    val visible = if (effectiveChip == MediaChip.ALL) items else items.filter { it.chipKind(infos[it.url]) == effectiveChip }

    DeeperSheet(onDismiss = onDismiss, skipPartial = true) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.media_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = c.textPrimary,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { vm.controller.scanNow(); vm.refreshInfo(items) }) {
                    Icon(Icons.Rounded.Refresh, contentDescription = stringResource(R.string.media_refresh), tint = c.textSecondary)
                }
                TextButton(onClick = { vm.controller.clearMedia() }) {
                    Text(stringResource(R.string.media_clear_all))
                }
            }
            Spacer(Modifier.height(8.dp))
            if (items.isEmpty()) {
                // D10: the video plays in the page player with no direct address to offer —
                // say that distinctly instead of the generic "nothing found yet" text.
                Text(
                    stringResource(
                        if (vm.controller.unresolvedPlayer) R.string.media_empty_player else R.string.media_empty,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = c.textSecondary,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            } else {
                // A lone YouTube video brings its own Video/Audio tabs.
                val loneYouTube = (items.singleOrNull()?.let { infos[it.url] } as? MediaInfo.Stream)?.youTube == true
                if (!loneYouTube) LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(vertical = 2.dp),
                ) {
                    items(mediaChipOptions, key = { it.first.name }) { (chipKind, label) ->
                        val count = if (chipKind == MediaChip.ALL) items.size else items.count { it.chipKind(infos[it.url]) == chipKind }
                        val on = effectiveChip == chipKind
                        Text(
                            stringResource(label) + " (" + count + ")",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (on) Color.White else c.textSecondary,
                            modifier = Modifier
                                .heightIn(min = 36.dp)
                                .clip(CircleShape)
                                .background(if (on) brandBrush() else androidx.compose.ui.graphics.Brush.linearGradient(listOf(c.surfaceVariant, c.surfaceVariant)))
                                .clickable(role = androidx.compose.ui.semantics.Role.Tab, onClick = { chip = chipKind })
                                .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    items(visible, key = { it.url }) { media ->
                        LaunchedEffect(media.url) { vm.ensureInfo(media) }
                        MediaRow(media, infos[media.url], vm, onAdded, onPreview = { preview = it }, alreadyDownloaded = isDuplicateDownload(media.url, existingUrls))
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    preview?.let { media ->
        MediaPreviewDialog(
            media = media,
            info = infos[media.url],
            vm = vm,
            onDismiss = { preview = null },
            onAdded = { preview = null; onAdded() },
        )
    }
}

/** The message plus a short reason in brackets: HTTP 403, not a playlist, network error. An unavailable video replaces the message with the unavailable explanation instead. */
@Composable
private fun withReason(message: String, reason: FailReason?): String {
    if (reason?.kind == FailReason.Kind.UNAVAILABLE) return stringResource(R.string.analysis_unavailable)
    val text = when (reason?.kind) {
        FailReason.Kind.HTTP -> "HTTP ${reason?.code ?: 0}" + (reason?.detail?.let { "\n$it" } ?: "")
        FailReason.Kind.NOT_PLAYLIST -> stringResource(R.string.media_reason_not_playlist)
        FailReason.Kind.NETWORK -> stringResource(R.string.media_reason_network)
        FailReason.Kind.PLAYLIST_TOO_LARGE -> stringResource(R.string.media_reason_playlist_too_large)
        else -> return message
    }
    return "$message ($text)"
}

@Composable
private fun MediaRow(media: DetectedMedia, info: MediaInfo?, vm: BrowserViewModel, onAdded: () -> Unit, onPreview: (DetectedMedia) -> Unit, alreadyDownloaded: Boolean = false) {
    val c = Deeper.colors
    if (info is MediaInfo.Stream && info.youTube) {
        YouTubeMediaEntry(media, info, vm, onAdded, onPreview = { onPreview(media) }) { MediaThumbnail(media, vm) }
        return
    }
    Column(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(c.surface).border(BorderWidth.hairline, c.border, MaterialTheme.shapes.large).padding(Spacing.md),
    ) {
        Row(
            Modifier.fillMaxWidth().clickable(enabled = media.kind != MediaKind.FILE) { onPreview(media) },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MediaThumbnail(media, vm)
            Column(Modifier.weight(1f)) {
                // The row name is the filename the download would get,
                // from the one shared function (defaultFileName): the
                // extractor title for a YouTube video, never the host
                // or a thumbnail filename. While unresolved, the
                // collector label is shown instead.
                val name = when (info) {
                    is MediaInfo.Stream, is MediaInfo.File -> vm.defaultFileName(media)
                        ?: (info as? MediaInfo.File)?.candidate?.fileName
                        ?: media.label
                    else -> media.label
                }
                Text(name, style = MaterialTheme.typography.bodyLarge, color = c.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (alreadyDownloaded) {
                    StatusPill(stringResource(R.string.media_already_downloaded), c.warning, Icons.Rounded.CheckCircle)
                }
                val parts = ArrayList<String>()
                // A stream whose every variant is sound-only is an
                // Audio entry, not a Video one — even when the page
                // entry arrived as VIDEO.
                val displayKind = if (info is MediaInfo.Stream && info.audioOnly) MediaKind.AUDIO else media.kind
                parts += kindLabel(displayKind)
                val container = extensionOf(media.url)
                if (container.isNotEmpty()) parts += container.uppercase()
                if (media.height > 0) parts += "${media.height}p"
                val mimeShown = media.mime?.substringBefore(';')?.trim().orEmpty()
                if (mimeShown.isNotEmpty() && !mimeShown.equals("application/octet-stream", true)) parts += mimeShown
                if (info !is MediaInfo.Stream && media.durationSeconds > 0) parts += Format.eta(media.durationSeconds.toLong())
                if (info is MediaInfo.File && info.candidate.sizeBytes > 0) parts += Format.bytes(info.candidate.sizeBytes)
                if (info is MediaInfo.Stream && info.durationSeconds > 0) parts += Format.eta(info.durationSeconds.toLong())
                Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodySmall.merge(NumberStyle), color = c.textSecondary)
                val via = stringResource(
                    when (media.source) {
                        MediaSource.PLAYER -> R.string.media_via_player
                        MediaSource.REQUEST -> R.string.media_via_request
                        MediaSource.PERFORMANCE -> R.string.media_via_log
                        MediaSource.LINK -> R.string.media_via_link
                        MediaSource.META -> R.string.media_via_meta
                    },
                )
                val site = UrlInput.hostOf(media.url).orEmpty()
                Text(
                    listOf(site, via, MediaDisplay.format(media.url, media.kind, media.mime)).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(MediaDisplay.safeUrl(media.url), style = MaterialTheme.typography.bodySmall, color = c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            when (info) {
                null, MediaInfo.Loading -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp, color = c.primary)
                is MediaInfo.File -> PrimaryButton(stringResource(R.string.media_download), onClick = { if (vm.download(media, nameOverride = vm.nameDraft(fileNameDraftKey(media.url, null)))) onAdded() }, icon = Icons.Rounded.Download)
                is MediaInfo.Failed, is MediaInfo.StreamFailed -> TextButton(onClick = { vm.retry(media) }) { Text(stringResource(R.string.action_retry)) }
                else -> Unit
            }
        }
        when (info) {
            is MediaInfo.Failed -> Note(withReason(stringResource(R.string.media_probe_failed), info.reason), error = true)
            is MediaInfo.StreamFailed -> Note(withReason(stringResource(R.string.media_stream_failed), info.reason), error = true)
            is MediaInfo.File -> {
                var showEditor by remember(media.url) { mutableStateOf(false) }
                if (showEditor) {
                    FilenameEditor(media, null, vm, onAdded)
                } else {
                    TextButton(onClick = { showEditor = true }) { Text(stringResource(R.string.media_filename_edit)) }
                }
            }
            MediaInfo.StreamUnsupported -> Note(stringResource(R.string.media_stream_unsupported), error = true)
            MediaInfo.DashUnsupported -> Note(stringResource(R.string.media_dash_unsupported), error = true)
            is MediaInfo.Stream -> {
                // D08: a master whose every variant needs separate audio, and subtitle sidecars,
                // are said distinctly at the top of the row — not as a generic stream failure,
                // and not silently dropped.
                if (info.needsSeparateAudio) Note(stringResource(R.string.media_needs_separate_audio), error = false)
                if (info.subtitleCount > 0) Note(stringResource(R.string.media_subtitles_unsupported), error = false)
                if (info.variants.size > 1) {
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.media_choose_quality), style = MaterialTheme.typography.labelLarge, color = c.textSecondary)
                }
                info.variants.forEach { v ->
                    VariantRow(media, v, vm, onAdded)
                }
                // Direct files (YouTube) are saved as one file, not joined
                // segments, so the TS note below does not apply to them.
                if (!info.directFiles) Note(stringResource(R.string.media_stream_note), error = false)
            }
            else -> Unit
        }
    }
}

/** One quality row of a stream, with its own expandable filename editor (P3). The editor's draft lives in the ViewModel, keyed by media + variant URL. */
@Composable
private fun VariantRow(media: DetectedMedia, variant: StreamVariant, vm: BrowserViewModel, onAdded: () -> Unit) {
    val c = Deeper.colors
    var showEditor by remember(media.url, variant.url) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(top = 6.dp)
                .clickable(enabled = !variant.separateAudio) {
                    if (vm.download(media, variant, vm.nameDraft(fileNameDraftKey(media.url, variant.url)))) onAdded()
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                // Honest quality labels: genuine resolution + frame rate
                // for video, genuine bitrate + format for audio. A
                // sound-only variant is marked Audio, never shown as a
                // video quality. Unreliable bitrates/sizes are omitted
                // by the shared label/size rules, never fabricated.
                val qualityText = streamQualityLabel(
                    variant.height, variant.fps, variant.bandwidth,
                    variant.mimeType, variant.extension, variant.isAudioOnly,
                ).ifBlank { variant.label }
                val titleText = when {
                    variant.isAudioOnly && qualityText.isNotBlank() -> "${kindLabel(MediaKind.AUDIO)} · $qualityText"
                    variant.isAudioOnly -> kindLabel(MediaKind.AUDIO)
                    qualityText.isNotBlank() -> qualityText
                    else -> kindLabel(media.kind)
                }
                Text(
                    titleText,
                    style = MaterialTheme.typography.titleMedium.merge(NumberStyle),
                    color = c.textPrimary,
                )
                qualitySizeText(variant.estimatedBytes)?.let { size ->
                    Text("≈ $size", style = MaterialTheme.typography.bodySmall.merge(NumberStyle), color = c.textSecondary)
                }
                if (variant.separateAudio) Note(stringResource(R.string.media_separate_audio), error = false)
            }
            OutlinedButton(
                onClick = {
                    if (vm.download(media, variant, vm.nameDraft(fileNameDraftKey(media.url, variant.url)))) onAdded()
                },
                enabled = !variant.separateAudio,
            ) {
                Text(stringResource(R.string.media_download))
            }
        }
        if (!variant.separateAudio) {
            if (showEditor) {
                FilenameEditor(media, variant, vm, onAdded)
            } else {
                TextButton(onClick = { showEditor = true }) { Text(stringResource(R.string.media_filename_edit)) }
            }
        }
    }
}

/**
 * The pre-download filename editor (P3): pre-filled with the name the
 * download would use, editable, with the corrected name shown back when
 * sanitization or the extension rule changes it. The draft is stored in
 * the ViewModel keyed by media + variant URL, so closing the sheet or a
 * re-resolution never discards a typed name; the download buttons pass
 * the draft into `vm.download`, and only then is the download queued.
 * The extension is preserved/corrected by the shared naming rule, never
 * by this UI. Light and dark use the same design-system colors as the
 * rest of the sheet.
 */
@Composable
private fun FilenameEditor(
    media: DetectedMedia,
    variant: StreamVariant?,
    vm: BrowserViewModel,
    onAdded: () -> Unit,
    showDownloadButton: Boolean = true,
) {
    val c = Deeper.colors
    val drafts by vm.nameDrafts.collectAsStateWithLifecycle()
    val key = fileNameDraftKey(media.url, variant?.url)
    val defaultName = vm.defaultFileName(media, variant) ?: return
    val text = drafts[key] ?: defaultName
    Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedTextField(
            value = text,
            onValueChange = { vm.setNameDraft(key, it) },
            label = { Text(stringResource(R.string.media_filename_hint)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        val corrected = if (text.isNotBlank()) vm.correctedNameFor(media, variant, text) else null
        // The name the file would actually be saved as, including the
        // destination folder's duplicate numbering when it applies, so
        // a `(1)` is shown before the download starts — computed with
        // the same saver rule the download path uses.
        var savedPreview by remember(media.url, variant?.url) { mutableStateOf<String?>(null) }
        LaunchedEffect(media.url, variant?.url, text) {
            savedPreview = vm.previewSavedName(media, variant, text.takeIf { it.isNotBlank() })
        }
        val shownName = savedPreview?.takeIf { it != text.trim() }
            ?: corrected?.takeIf { it != text.trim() }
        if (shownName != null) {
            Text(
                stringResource(R.string.filename_corrected, shownName),
                style = MaterialTheme.typography.bodySmall,
                color = c.textSecondary,
            )
        }
        if (showDownloadButton) {
            Button(onClick = { if (vm.download(media, variant, vm.nameDraft(key))) onAdded() }) {
                Text(stringResource(R.string.media_download))
            }
        }
    }
}

/** The row's picture: a real thumbnail when one can be loaded, the kind icon otherwise. */
@Composable
private fun MediaThumbnail(media: DetectedMedia, vm: BrowserViewModel) {
    val c = Deeper.colors
    var bitmap by remember(media.url) { mutableStateOf<Bitmap?>(null) }
    // WebView settings may only be read on the main thread, so read them before switching to IO.
    val userAgent = vm.controller.userAgent
    val referer = vm.controller.url.takeIf { it.startsWith("http") }
    LaunchedEffect(media.url) {
        bitmap = withContext(Dispatchers.IO) {
            loadMediaBitmap(media.url, media.kind, userAgent, referer, 240, vm::cookiesFor)
        }
    }
    Box(
        Modifier.size(width = 56.dp, height = 44.dp).clip(MaterialTheme.shapes.medium).background(c.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(bmp.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Icon(kindIcon(media.kind), contentDescription = null, tint = c.primary)
        }
    }
}


/**
 * A bitmap for a media item: the image itself for pictures, a frame grabbed
 * at one second for videos and streams. Null when none can be made (audio,
 * plain files, unreachable hosts, streams the retriever cannot read), so
 * callers fall back to the kind icon.
 */
private fun loadMediaBitmap(url: String, kind: MediaKind, userAgent: String, referer: String?, maxDim: Int, cookiesFor: (String) -> String?): Bitmap? {
    return try {
        when (kind) {
            MediaKind.IMAGE -> {
                val bytes = fetchThumbnailBytes(url, userAgent, referer, MAX_THUMBNAIL_BYTES, cookiesFor) ?: return null
                if (bytes.isEmpty()) {
                    null
                } else {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    val opts = BitmapFactory.Options().apply { inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight, maxDim) }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                }
            }
            MediaKind.VIDEO, MediaKind.STREAM -> {
                val retriever = MediaMetadataRetriever()
                try {
                    // The retriever cannot carry cookies (a documented platform limit); its
                    // Referer/Origin follow the same per-hop policy as the preview player (D22):
                    // full Referer same-origin, origin-only cross-origin, no Cookie ever.
                    val headers = HashMap(RequestHeaders.previewHeaders(referer, userAgent, url))
                    retriever.setDataSource(url, headers)
                    retriever.getFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST)?.let { scaleDown(it, maxDim) }
                } finally {
                    retriever.release()
                }
            }
            MediaKind.AUDIO, MediaKind.FILE -> null
        }
    } catch (e: Exception) {
        null
    }
}

/** The largest thumbnail body read: anything larger aborts at the cap (D21), never after allocating it all. */
private const val MAX_THUMBNAIL_BYTES = 8_000_000

/** At most this many redirect follow-ups for a thumbnail fetch (D21). */
private const val MAX_THUMBNAIL_REDIRECTS = 4

/**
 * Fetches one thumbnail image without auto-redirects (D21): each hop recomputes Referer
 * (origin-only cross-origin) and Cookie (HTTPS-only, for that hop's own URL) through the same
 * per-hop policy OkHttp uses, so a redirect to another host never carries the first host's
 * cookies or the page Referer. The body is read with a cap while reading, so an oversized
 * image aborts at [MAX_THUMBNAIL_BYTES] instead of being read whole first. Null on any
 * failure, redirect loop, non-success status, or oversized body. No cookie value is logged.
 */
private fun fetchThumbnailBytes(url: String, userAgent: String, pageUrl: String?, maxBytes: Int, cookiesFor: (String) -> String?): ByteArray? {
    var current = url
    repeat(MAX_THUMBNAIL_REDIRECTS + 1) {
        val conn = (URL(current).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 8000
            instanceFollowRedirects = false
            val headers = RequestHeaders.previewHeaders(pageUrl, userAgent, current)
            headers.forEach { (name, value) -> setRequestProperty(name, value) }
            // Cookies only over HTTPS, for this hop's own URL (the interceptor's rule, per hop).
            if (current.startsWith("https://", ignoreCase = true)) {
                runCatching { cookiesFor(current) }.getOrNull()
                    ?.takeIf { it.isNotBlank() }?.let { setRequestProperty("Cookie", it) }
            }
        }
        try {
            val code = conn.responseCode
            if (code in 301..308 && code != 304) {
                val location = conn.getHeaderField("Location") ?: return null
                val next = URL(URL(current), location).toString()
                // An unsafe redirect (downgrade, non-web scheme, public host to a local address) ends the load.
                if (com.deeper.download.core.RequestSecurity.checkRedirect(current, next) !=
                    com.deeper.download.core.RequestSecurity.RedirectVerdict.ALLOW
                ) {
                    return null
                }
                current = next
                return@repeat
            }
            if (code !in 200..299) return null
            return conn.inputStream.use { RequestHeaders.readAtMost(it, maxBytes) }
        } finally {
            conn.disconnect()
        }
    }
    return null
}

private fun sampleSizeFor(width: Int, height: Int, maxDim: Int): Int {
    var size = 1
    var w = width
    var h = height
    while (w > maxDim * 2 && h > maxDim * 2) {
        w /= 2
        h /= 2
        size *= 2
    }
    return size
}

private fun scaleDown(bitmap: Bitmap, maxDim: Int): Bitmap {
    val largest = maxOf(bitmap.width, bitmap.height)
    if (largest <= maxDim) return bitmap
    val scale = maxDim.toFloat() / largest
    return Bitmap.createScaledBitmap(
        bitmap,
        (bitmap.width * scale).toInt().coerceAtLeast(1),
        (bitmap.height * scale).toInt().coerceAtLeast(1),
        true,
    )
}

/** A tap-to-preview overlay for one media item: the picture itself, or a simple player. */
@Composable
private fun MediaPreviewDialog(media: DetectedMedia, info: MediaInfo?, vm: BrowserViewModel, onDismiss: () -> Unit, onAdded: () -> Unit) {
    val c = Deeper.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Deeper.colors.surface,
        title = { Text(((if (info is MediaInfo.Stream || info is MediaInfo.File) vm.defaultFileName(media) else null) ?: media.label), maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (media.kind) {
                MediaKind.IMAGE -> {
                    var bitmap by remember(media.url) { mutableStateOf<Bitmap?>(null) }
                    // WebView settings may only be read on the main thread, so read them before switching to IO.
                    val agent = vm.controller.userAgent
                    val pageUrl = vm.controller.url.takeIf { it.startsWith("http") }
                    LaunchedEffect(media.url) {
                        bitmap = withContext(Dispatchers.IO) {
                            loadMediaBitmap(media.url, media.kind, agent, pageUrl, 1200, vm::cookiesFor)
                        }
                    }
                    val bmp = bitmap
                    if (bmp != null) {
                        Image(bmp.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth)
                    } else {
                        Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                            Icon(kindIcon(media.kind), contentDescription = null, tint = c.primary, modifier = Modifier.size(48.dp))
                        }
                    }
                }
                MediaKind.VIDEO, MediaKind.STREAM, MediaKind.AUDIO -> {
                    // Same page context the app uses to fetch it, read here on the main thread.
                    // The preview player cannot use OkHttp tags, so it gets the per-hop policy
                    // headers for this one hop (D22): Referer downgraded cross-origin, Origin
                    // only cross-origin, never a Cookie. The old blanket toHeaders() map is
                    // not used here any more.
                    val pageUrl = vm.controller.url.takeIf { it.startsWith("http") }
                    val playContext = RequestContext(pageUrl = pageUrl, userAgent = vm.controller.userAgent)
                    // D22: a captured googlevideo address on a YouTube page is ciphered and
                    // short-lived — previewing it directly always fails. Preview the resolved
                    // variant instead (the extractor's address from the sheet's resolution),
                    // or show the unavailable note when there is no resolved variant.
                    val route = SheetRouting.route(pageUrl, media.url, media.kind == MediaKind.STREAM)
                    val previewUrl = if (route == SheetRoute.YOUTUBE_PAGE) {
                        val downloadable = (info as? MediaInfo.Stream)?.variants?.filterNot { it.separateAudio }.orEmpty()
                        (downloadable.firstOrNull { !it.isAudioOnly } ?: downloadable.firstOrNull())?.url
                    } else {
                        media.url
                    }
                    var playError by remember(media.url) { mutableStateOf<Pair<Int, Int>?>(null) }
                    val error = playError
                    if (previewUrl == null || error != null) {
                        Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                            Text(
                                if (error != null) {
                                    stringResource(R.string.media_preview_error, error.first, error.second)
                                } else {
                                    stringResource(R.string.media_preview_unavailable)
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = c.textSecondary,
                            )
                        }
                    } else {
                        val playHeaders = playContext.previewHeaders(previewUrl)
                        AndroidView(
                            modifier = Modifier.fillMaxWidth().height(240.dp).background(androidx.compose.ui.graphics.Color.Black),
                            factory = { ctx ->
                                VideoView(ctx).apply {
                                    // A player error is shown as a note with its reason instead of
                                    // the system dialog, and never closes the app.
                                    setOnErrorListener { _, what, extra -> playError = what to extra; true }
                                    setOnPreparedListener { it.start() }
                                    runCatching { setVideoURI(Uri.parse(previewUrl), playHeaders) }
                                        .onFailure { playError = -1 to -1 }
                                }
                            },
                            onRelease = { runCatching { it.stopPlayback() } },
                        )
                    }
                }
                MediaKind.FILE -> {
                    Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                        Icon(kindIcon(media.kind), contentDescription = null, tint = c.primary, modifier = Modifier.size(48.dp))
                    }
                }
            }
                // P3: the confirm path edits the filename too, with the same
                // draft the sheet rows use; the confirm button passes it in.
                // The dialog's variant is the default video variant (first
                // combined), falling back to the first downloadable
                // variant for a sound-only entry — never an audio-only
                // stream as the default of a video download.
                val dialogVariants = (info as? MediaInfo.Stream)?.variants?.filterNot { it.separateAudio }.orEmpty()
                val dialogVariant = dialogVariants.firstOrNull { !it.isAudioOnly } ?: dialogVariants.firstOrNull()
                if (info is MediaInfo.Stream && info.youTube) {
                    YouTubeNameEditor(media, vm)
                } else if (info is MediaInfo.File || dialogVariant != null) {
                    FilenameEditor(media, dialogVariant, vm, onAdded, showDownloadButton = false)
                }
            }
        },
        confirmButton = {
            when (info) {
                is MediaInfo.File -> Button(onClick = { if (vm.download(media, nameOverride = vm.nameDraft(fileNameDraftKey(media.url, null)))) onAdded() }) { Text(stringResource(R.string.media_download)) }
                is MediaInfo.Stream -> {
                    val downloadable = info.variants.filterNot { it.separateAudio }
                    val best = downloadable.firstOrNull { !it.isAudioOnly } ?: downloadable.firstOrNull()
                    if (best != null) {
                        Button(onClick = { if (vm.download(media, best, vm.nameDraft(fileNameDraftKey(media.url, best.url)))) onAdded() }) { Text(stringResource(R.string.media_download)) }
                    }
                }
                else -> Unit
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) } },
    )
}

@Composable
private fun Note(text: String, error: Boolean) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = if (error) Deeper.colors.error else Deeper.colors.textMuted,
        modifier = Modifier.padding(top = Spacing.xs),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProtectionSheet(vm: BrowserViewModel, onDismiss: () -> Unit) {
    val c = Deeper.colors
    val protection = vm.protection
    val enabled by protection.enabled.collectAsStateWithLifecycle()
    val session by protection.session.collectAsStateWithLifecycle()
    val totals by protection.totals.collectAsStateWithLifecycle()
    val lists by protection.lists.collectAsStateWithLifecycle()
    val allowed by protection.allowedSites.collectAsStateWithLifecycle()
    val host = vm.controller.pageHost

    DeeperSheet(onDismiss = onDismiss, skipPartial = true) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Shield, contentDescription = null, tint = if (enabled) c.secondary else c.textMuted, modifier = Modifier.size(28.dp))
                Spacer(Modifier.size(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.protection_title), style = MaterialTheme.typography.titleLarge, color = c.textPrimary)
                    Text(
                        stringResource(if (enabled) R.string.protection_on else R.string.protection_off),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (enabled) c.secondary else c.textSecondary,
                    )
                }
                DeeperSwitch(enabled) { protection.setEnabled(it) }
            }
            if (host != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.protection_site_allowed), style = MaterialTheme.typography.bodyLarge, color = c.textPrimary)
                        Text(host, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                    }
                    DeeperSwitch(protection.isSiteAllowed(host)) { protection.setSiteAllowed(host, it) }
                }
                if (protection.isSiteAllowed(host)) {
                    Text(stringResource(R.string.protection_site_bypassed), style = MaterialTheme.typography.bodySmall, color = c.warning)
                }
            }

            if (host != null) {
                val jsOff by protection.jsDisabledSites.collectAsStateWithLifecycle()
                val jsAllowed = remember(jsOff, host) { protection.isJavaScriptAllowed(host) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.protection_js_site), style = MaterialTheme.typography.bodyLarge, color = c.textPrimary)
                        Text(stringResource(R.string.protection_js_note), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                    }
                    DeeperSwitch(jsAllowed) { protection.setJavaScriptAllowed(host, it) }
                }
            }

            CounterRow(stringResource(R.string.protection_this_page), session.ads, session.trackers, session.popups)
            CounterRow(stringResource(R.string.protection_all_time), totals.ads, totals.trackers, totals.popups)
            Text(stringResource(R.string.protection_cosmetic_note), style = MaterialTheme.typography.bodySmall, color = c.textMuted)

            HorizontalDivider(color = c.border)
            Text(stringResource(R.string.protection_stats_title), style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
            val stats = remember(session, totals, host) { protection.stats(host) }
            val diag = remember(lists) { protection.engine.diagnostics }
            Text(stringResource(R.string.protection_stats_checked, stats.checked), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            if (host != null) {
                Text(
                    stringResource(R.string.protection_stats_site, stats.thisSite.ads, stats.thisSite.trackers, stats.thisSite.popups),
                    style = MaterialTheme.typography.bodySmall, color = c.textSecondary,
                )
            }
            Text(stringResource(R.string.protection_stats_sw, stats.serviceWorkerBlocked), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            Text(
                stringResource(if (com.deeper.download.browser.ServiceWorkerGuard.available()) R.string.protection_sw_on else R.string.protection_sw_off),
                style = MaterialTheme.typography.bodySmall, color = c.textMuted,
            )
            Text(
                stringResource(R.string.protection_rules_loaded, diag.networkRules, diag.cosmeticRules, diag.unsupportedTotal),
                style = MaterialTheme.typography.bodySmall, color = c.textMuted,
            )

            HorizontalDivider(color = c.border)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.protection_lists), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                val updating = lists.any { it.updating }
                OutlinedButton(onClick = { protection.updateNow() }, enabled = !updating) {
                    Text(stringResource(if (updating) R.string.protection_updating else R.string.protection_update_now))
                }
            }
            lists.forEach { ListRow(it) }
            Text(stringResource(R.string.protection_lists_note), style = MaterialTheme.typography.bodySmall, color = c.textMuted)

            HorizontalDivider(color = c.border)
            Text(stringResource(R.string.protection_allowed_sites), style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
            if (allowed.isEmpty()) {
                Text(stringResource(R.string.protection_allowed_none), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            } else {
                allowed.sorted().forEach { site ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(site, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = c.textPrimary)
                        TextButton(onClick = { protection.setSiteAllowed(site, false) }) { Text(stringResource(R.string.protection_remove)) }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun CounterRow(title: String, ads: Int, trackers: Int, popups: Int) {
    val c = Deeper.colors
    DeeperCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Text(title, style = MaterialTheme.typography.labelLarge, color = c.textSecondary)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Counter(R.string.protection_ads, ads)
                Counter(R.string.protection_trackers, trackers)
                Counter(R.string.protection_popups, popups)
            }
        }
    }
}

@Composable
private fun Counter(label: Int, value: Int) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value.toString(), style = MaterialTheme.typography.headlineSmall.merge(NumberStyle), color = Deeper.colors.primary)
        Text(stringResource(label), style = MaterialTheme.typography.bodySmall, color = Deeper.colors.textSecondary)
    }
}

@Composable
private fun ListRow(status: ListStatus) {
    val c = Deeper.colors
    Column(Modifier.fillMaxWidth()) {
        Text(status.list.name, style = MaterialTheme.typography.bodyLarge, color = c.textPrimary)
        val line = when {
            status.updating -> stringResource(R.string.protection_updating)
            status.failed -> stringResource(R.string.protection_update_failed)
            status.updatedAt == 0L -> stringResource(R.string.protection_never_updated)
            else -> stringResource(
                R.string.protection_updated_at,
                DateUtils.getRelativeTimeSpanString(status.updatedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString(),
            ) + " · " + stringResource(R.string.protection_rules, status.ruleLines)
        }
        Text(line, style = MaterialTheme.typography.bodySmall, color = if (status.failed) c.error else c.textSecondary)
    }
}
