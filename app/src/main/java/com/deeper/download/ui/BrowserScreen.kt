package com.deeper.download.ui

import android.content.Intent
import android.net.Uri
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deeper.download.R
import com.deeper.download.core.Format
import com.deeper.download.core.HostRules
import com.deeper.download.core.MediaKind
import com.deeper.download.core.MediaSniffer
import com.deeper.download.deeperApp
import com.deeper.download.platform.BrowserController
import com.deeper.download.platform.DetectedMedia
import com.deeper.download.platform.PageInfo
import com.deeper.download.platform.PageMediaInfo
import kotlinx.coroutines.launch

private val QUICK_LINKS = listOf(
    "YouTube" to "https://m.youtube.com",
    "TikTok" to "https://www.tiktok.com",
    "Instagram" to "https://www.instagram.com",
    "Facebook" to "https://m.facebook.com",
    "X" to "https://x.com",
    "Reddit" to "https://www.reddit.com",
)

@Composable
fun BrowserScreen(
    controller: BrowserController,
    vm: DownloadsViewModel,
    online: Boolean,
    snackbar: SnackbarHostState,
    onOpenDownloads: () -> Unit,
    onAddLink: (String) -> Unit,
    onMediaDownloadStarted: () -> Unit,
) {
    val c = Deeper.colors
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val protection = context.deeperApp.protection
    val page by controller.page.collectAsStateWithLifecycle()
    val media by controller.media.collectAsStateWithLifecycle()
    val protectionOn by protection.enabled.collectAsStateWithLifecycle()
    val allowed by protection.allowedSites.collectAsStateWithLifecycle()
    var showMedia by remember { mutableStateOf(false) }
    var showProtection by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val siteAllowed = page.host?.let { HostRules.matches(it, allowed) } == true

    BackHandler(enabled = !page.isHome) { controller.goBack() }

    fun say(text: String) {
        scope.launch { snackbar.showSnackbar(text) }
    }

    Column(Modifier.fillMaxSize()) {
        // Row 1: address, protection, menu.
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            AddressBar(page, onGo = controller::open, modifier = Modifier.weight(1f))
            IconButton(onClick = { showProtection = true }) {
                val label = stringResource(
                    when {
                        !protectionOn -> R.string.protection_off
                        siteAllowed -> R.string.protection_site_off
                        else -> R.string.protection_on
                    },
                )
                Icon(
                    Icons.Rounded.Shield,
                    contentDescription = stringResource(R.string.protection_title) + ": " + label,
                    tint = when {
                        !protectionOn -> c.textMuted
                        siteAllowed -> c.warning
                        else -> c.secondary
                    },
                )
            }
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.action_more), tint = c.textSecondary)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.nav_downloads)) },
                        leadingIcon = { Icon(Icons.Rounded.Download, null) },
                        onClick = { menu = false; onOpenDownloads() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.browser_share_page)) },
                        leadingIcon = { Icon(Icons.Rounded.Share, null) },
                        enabled = !page.isHome,
                        onClick = {
                            menu = false
                            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, page.url)
                            context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.browser_copy_link)) },
                        leadingIcon = { Icon(Icons.Rounded.ContentCopy, null) },
                        enabled = !page.isHome,
                        onClick = {
                            menu = false
                            clipboard.setText(AnnotatedString(page.url))
                            say(context.getString(R.string.snack_link_copied))
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.browser_open_external)) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null) },
                        enabled = !page.isHome,
                        onClick = {
                            menu = false
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(page.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }.onFailure { say(context.getString(R.string.snack_no_app)) }
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.browser_protection_settings)) },
                        leadingIcon = { Icon(Icons.Rounded.Tune, null) },
                        onClick = { menu = false; showProtection = true },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.browser_clear_data)) },
                        leadingIcon = { Icon(Icons.Rounded.Delete, null) },
                        onClick = { menu = false; confirmClear = true },
                    )
                }
            }
        }
        // Row 2: navigation and the media action.
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = controller::goBack, enabled = !page.isHome) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back), tint = if (page.isHome) c.textMuted else c.textPrimary)
            }
            IconButton(onClick = controller::goForward, enabled = page.canGoForward && !page.isHome) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowForward, stringResource(R.string.browser_forward),
                    tint = if (page.canGoForward && !page.isHome) c.textPrimary else c.textMuted,
                )
            }
            IconButton(onClick = { if (page.loading) controller.stop() else controller.reload() }, enabled = !page.isHome) {
                Icon(
                    if (page.loading) Icons.Rounded.Close else Icons.Rounded.Refresh,
                    stringResource(if (page.loading) R.string.browser_stop else R.string.browser_reload),
                    tint = if (page.isHome) c.textMuted else c.textPrimary,
                )
            }
            IconButton(onClick = controller::goHome, enabled = !page.isHome) {
                Icon(Icons.Rounded.Home, stringResource(R.string.browser_home), tint = if (page.isHome) c.textMuted else c.textPrimary)
            }
            Spacer(Modifier.weight(1f))
            MediaAction(count = media.items.size, enabled = !page.isHome, onClick = { showMedia = true })
        }
        if (page.loading && !page.isHome) {
            LinearProgressIndicator(
                progress = { page.progress / 100f },
                modifier = Modifier.fillMaxWidth().height(2.dp),
                color = c.primary,
                trackColor = c.surfaceVariant,
                drawStopIndicator = {},
            )
        } else {
            Spacer(Modifier.height(2.dp))
        }
        if (!online) OfflineBanner(stringResource(R.string.offline_banner))

        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (page.isHome) {
                BrowserHome(
                    onOpen = controller::open,
                    onProtection = { showProtection = true },
                    onClear = { confirmClear = true },
                )
            } else {
                AndroidView(
                    factory = {
                        (controller.webView.parent as? ViewGroup)?.removeView(controller.webView)
                        controller.webView
                    },
                    modifier = Modifier.fillMaxSize(),
                )
                page.error?.let {
                    Box(Modifier.fillMaxSize().background(c.background)) {
                        ErrorState(
                            title = stringResource(if (online) R.string.browser_error_title else R.string.browser_offline_title),
                            body = stringResource(if (online) R.string.browser_error_body else R.string.browser_offline_body),
                            icon = if (online) Icons.Rounded.Public else Icons.Rounded.WifiOff,
                            actionLabel = stringResource(R.string.action_retry),
                            onAction = controller::retry,
                        )
                    }
                }
            }
        }
    }

    if (showMedia) {
        MediaSheet(
            info = media,
            host = page.host,
            vm = vm,
            onDismiss = { showMedia = false },
            onStarted = { showMedia = false; onMediaDownloadStarted() },
        )
    }
    if (showProtection) ProtectionSheet(currentHost = page.host, onDismiss = { showProtection = false })
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.clear_data_title)) },
            text = { Text(stringResource(R.string.clear_data_body)) },
            confirmButton = {
                TextButton(onClick = { confirmClear = false; controller.clearBrowsingData() }) {
                    Text(stringResource(R.string.clear_data_confirm), color = c.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
private fun AddressBar(page: PageInfo, onGo: (String) -> Unit, modifier: Modifier = Modifier) {
    val c = Deeper.colors
    var text by remember(page.url) { mutableStateOf(page.url) }
    var focused by remember { mutableStateOf(false) }
    // Web addresses are always shown left-to-right, whatever the app language.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            modifier.height(44.dp).clip(RoundedCornerShape(22.dp)).background(c.surfaceVariant).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                if (page.isSecure) Icons.Rounded.Lock else Icons.Rounded.Public,
                contentDescription = stringResource(if (page.isSecure) R.string.browser_secure else R.string.browser_not_secure),
                tint = if (page.isSecure) c.secondary else c.textSecondary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(10.dp))
            BasicTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.merge(NumberStyle).copy(color = c.textPrimary),
                cursorBrush = SolidColor(c.primary),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { onGo(text) }),
                modifier = Modifier.weight(1f).onFocusChanged { focused = it.isFocused },
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (text.isEmpty()) {
                            Text(stringResource(R.string.browser_address_hint), style = MaterialTheme.typography.bodyMedium, color = c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        inner()
                    }
                },
            )
            if (focused && text.isNotEmpty()) {
                IconButton(onClick = { text = "" }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.Close, stringResource(R.string.action_clear_text), tint = c.textSecondary, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

/** The download button: loud when media was found, quiet when nothing was, never hiding the page. */
@Composable
private fun MediaAction(count: Int, enabled: Boolean, onClick: () -> Unit) {
    val c = Deeper.colors
    if (count > 0) {
        Row(
            Modifier
                .heightIn(min = 40.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(c.primary)
                .clickable(onClick = onClick)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(Icons.Rounded.Download, contentDescription = null, tint = c.onPrimary, modifier = Modifier.size(18.dp))
            Text(stringResource(R.string.browser_download_n, count), style = MaterialTheme.typography.labelLarge.merge(NumberStyle), color = c.onPrimary)
        }
    } else {
        IconButton(onClick = onClick, enabled = enabled) {
            Icon(Icons.Rounded.Download, stringResource(R.string.browser_media), tint = if (enabled) c.textSecondary else c.textMuted)
        }
    }
}

@Composable
private fun BrowserHome(onOpen: (String) -> Unit, onProtection: () -> Unit, onClear: () -> Unit) {
    val c = Deeper.colors
    val protection = LocalContext.current.deeperApp.protection
    val enabled by protection.enabled.collectAsStateWithLifecycle()
    val stats by protection.stats.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        AppHeader(title = stringResource(R.string.nav_browser))
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Panel(Modifier.fillMaxWidth().clickable(onClick = onProtection)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Shield, null, tint = if (enabled) c.secondary else c.textMuted, modifier = Modifier.size(28.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.protection_title), style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                            Text(
                                stringResource(if (enabled) R.string.protection_on else R.string.protection_off),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (enabled) c.secondary else c.textSecondary,
                            )
                        }
                        Icon(Icons.Rounded.Tune, stringResource(R.string.browser_protection_settings), tint = c.textSecondary)
                    }
                    Row(Modifier.fillMaxWidth()) {
                        ProtectionCounter(stats.ads, stringResource(R.string.protection_ads), Icons.Rounded.Block, Modifier.weight(1f))
                        ProtectionCounter(stats.trackers, stringResource(R.string.protection_trackers), Icons.Rounded.VisibilityOff, Modifier.weight(1f))
                        ProtectionCounter(stats.popups, stringResource(R.string.protection_popups), Icons.Rounded.Layers, Modifier.weight(1f))
                    }
                }
            }

            SectionTitle(stringResource(R.string.browser_quick_links))
            QUICK_LINKS.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { (name, url) ->
                        Box(
                            Modifier
                                .weight(1f)
                                .heightIn(min = 56.dp)
                                .clip(MaterialTheme.shapes.medium)
                                .background(c.surface)
                                .clickable { onOpen(url) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(name, style = MaterialTheme.typography.titleSmall.merge(NumberStyle), color = c.textPrimary, maxLines = 1)
                        }
                    }
                }
            }
            Text(stringResource(R.string.browser_platforms_note), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)

            SettingGroup(stringResource(R.string.browser_tools)) {
                SettingRow(Icons.Rounded.Delete, stringResource(R.string.browser_clear_data), subtitle = stringResource(R.string.browser_clear_data_hint), onClick = onClear)
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

// ---- Media sheet ----

private data class MediaRowModel(val item: DetectedMedia, val probe: MediaProbe?)

@Composable
private fun MediaSheet(info: PageMediaInfo, host: String?, vm: DownloadsViewModel, onDismiss: () -> Unit, onStarted: () -> Unit) {
    val c = Deeper.colors
    val downloadable = info.items.filter { it.kind != MediaKind.STREAM }
    val streams = info.items.filter { it.kind == MediaKind.STREAM }
    val probes = remember(downloadable) { mutableStateMapOf<String, MediaProbe>() }
    LaunchedEffect(downloadable) {
        downloadable.forEach { m -> launch { probes[m.url] = vm.probeMedia(m.url) } }
    }
    var selected by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(probes.size) {
        if (selected == null) selected = downloadable.firstOrNull { probes[it.url] is MediaProbe.Ok }?.url
    }
    val chosen = (probes[selected] as? MediaProbe.Ok)?.candidate

    DeeperSheet(onDismiss = onDismiss) {
        Text(stringResource(R.string.media_title), style = MaterialTheme.typography.titleLarge, color = c.textPrimary)
        info.posterUrl?.let {
            RemoteImage(it, Modifier.fillMaxWidth().aspectRatio(16f / 9f, matchHeightConstraintsFirst = false).clip(MaterialTheme.shapes.medium))
        }
        if (info.pageTitle.isNotBlank()) {
            Text(info.pageTitle, style = MaterialTheme.typography.bodyMedium, color = c.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (info.items.isEmpty()) {
            Text(
                stringResource(if (MediaSniffer.isPlatformHost(host)) R.string.media_platform_unsupported else R.string.media_none_found),
                style = MaterialTheme.typography.bodyMedium,
                color = c.textSecondary,
            )
        }
        downloadable.forEach { m ->
            val probe = probes[m.url]
            val title: String
            val subtitle: String
            when (probe) {
                is MediaProbe.Ok -> {
                    title = probe.candidate.fileName
                    subtitle = listOf(
                        stringResource(if (m.kind == MediaKind.AUDIO) R.string.cat_audio else R.string.cat_video),
                        MediaSniffer.extensionOf(probe.candidate.fileName).uppercase().ifEmpty { null },
                        if (probe.candidate.sizeBytes > 0) Format.bytes(probe.candidate.sizeBytes) else stringResource(R.string.details_unknown_size),
                    ).filterNotNull().joinToString(" · ")
                }
                MediaProbe.Failed -> {
                    title = m.url.substringBefore('?').substringAfterLast('/').ifEmpty { m.url }
                    subtitle = stringResource(R.string.media_probe_failed)
                }
                null -> {
                    title = m.url.substringBefore('?').substringAfterLast('/').ifEmpty { m.url }
                    subtitle = stringResource(R.string.add_analyzing)
                }
            }
            MediaOptionRow(title, subtitle, selected = selected == m.url, onClick = { if (probe is MediaProbe.Ok) selected = m.url })
        }
        streams.forEach { m ->
            MediaOptionRow(
                title = m.url.substringBefore('?').substringAfterLast('/').ifEmpty { m.url },
                subtitle = stringResource(R.string.media_stream_unsupported),
                selected = false,
                onClick = {},
                modifier = Modifier.padding(0.dp),
            )
        }
        if (info.items.isNotEmpty()) {
            Text(stringResource(R.string.media_honest_note), style = MaterialTheme.typography.bodySmall, color = c.textMuted)
        }
        PrimaryButton(
            text = stringResource(R.string.media_download),
            icon = Icons.Rounded.Download,
            enabled = chosen != null,
            modifier = Modifier.fillMaxWidth(),
            onClick = { chosen?.let { vm.start(listOf(it), null); onStarted() } },
        )
    }
}
