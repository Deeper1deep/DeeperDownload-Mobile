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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deeper.download.R
import com.deeper.download.browser.FaviconStore
import com.deeper.download.core.*

/** A site's own icon when the browser has seen it, otherwise its first letter. */
@Composable
fun SiteIcon(url: String, title: String, modifier: Modifier = Modifier) {
    val c = Deeper.colors
    val context = LocalContext.current
    val version = FaviconStore.version
    val icon = remember(url, version) { FaviconStore.get(context, url) }
    Box(modifier.clip(RoundedCornerShape(Radii.sm)).background(c.surfaceVariant), contentAlignment = Alignment.Center) {
        if (icon != null) {
            Image(icon.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize(0.65f))
        } else {
            Text(siteLetter(title, url), style = MaterialTheme.typography.titleMedium, color = c.primary)
        }
    }
}

@Composable
fun SecurityIndicator(security: SiteSecurity, incognito: Boolean, onClick: () -> Unit) {
    val c = Deeper.colors
    val (icon, tint, label) = when (security) {
        SiteSecurity.ENCRYPTED -> Triple(Icons.Rounded.Lock, c.secondary, R.string.browser_secure)
        SiteSecurity.NOT_ENCRYPTED -> Triple(Icons.Rounded.LockOpen, c.warning, R.string.browser_not_secure)
        SiteSecurity.CERTIFICATE_ERROR -> Triple(Icons.Rounded.Warning, c.error, R.string.bx_cert_error)
        SiteSecurity.NONE -> Triple(Icons.Rounded.Search, c.textSecondary, R.string.browser_address_hint)
    }
    IconButton(onClick = onClick, enabled = security != SiteSecurity.NONE, modifier = Modifier.size(44.dp)) {
        Icon(
            if (incognito && security == SiteSecurity.NONE) Icons.Rounded.VisibilityOff else icon,
            contentDescription = stringResource(label),
            tint = tint,
            modifier = Modifier.size(IconSizes.md),
        )
    }
}

@Composable
fun SecurityDialog(security: SiteSecurity, url: String, onDismiss: () -> Unit) {
    val (title, body) = when (security) {
        SiteSecurity.ENCRYPTED -> R.string.browser_secure to R.string.bx_secure_body
        SiteSecurity.CERTIFICATE_ERROR -> R.string.bx_cert_error to R.string.bx_cert_body
        else -> R.string.browser_not_secure to R.string.bx_insecure_body
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Deeper.colors.surface,
        title = { Text(stringResource(title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Text(siteHost(url).orEmpty(), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(body))
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) } },
    )
}

/** Back, forward, home, tabs and menu. Directional arrows mirror in right-to-left layouts. */
@Composable
fun BrowserBottomBar(
    canBack: Boolean,
    canForward: Boolean,
    atHome: Boolean,
    incognito: Boolean,
    tabCount: Int,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onHome: () -> Unit,
    onTabs: () -> Unit,
    onMenu: () -> Unit,
) {
    val c = Deeper.colors
    val tabsLabel = stringResource(R.string.tabs_title)
    Column(Modifier.fillMaxWidth().background(if (incognito) c.primaryContainer else c.surface)) {
        HorizontalDivider(color = c.border)
        Row(Modifier.fillMaxWidth().height(56.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, enabled = canBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.action_back))
            }
            IconButton(onClick = onForward, enabled = canForward) {
                Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = stringResource(R.string.browser_forward))
            }
            IconButton(onClick = onHome) {
                Icon(Icons.Rounded.Home, contentDescription = stringResource(R.string.browser_home), tint = if (atHome) c.primary else LocalContentColor.current)
            }
            IconButton(onClick = onTabs, modifier = Modifier.semantics { contentDescription = tabsLabel }) {
                Box(Modifier.size(24.dp).border(2.dp, c.primary, RoundedCornerShape(7.dp)), contentAlignment = Alignment.Center) {
                    Text(tabCount.toString(), style = MaterialTheme.typography.labelSmall.merge(NumberStyle), color = c.primary)
                }
            }
            IconButton(onClick = onMenu) {
                Icon(Icons.Rounded.Menu, contentDescription = stringResource(R.string.action_more))
            }
        }
    }
}

class BrowserMenuState(val hasPage: Boolean, val desktop: Boolean, val adBlock: Boolean, val bookmarked: Boolean)

class BrowserMenuActions(
    val newTab: () -> Unit,
    val newPrivateTab: () -> Unit,
    val bookmarks: () -> Unit,
    val readingList: () -> Unit,
    val history: () -> Unit,
    val downloads: () -> Unit,
    val toggleBookmark: () -> Unit,
    val addToReadingList: () -> Unit,
    val share: () -> Unit,
    val copyLink: () -> Unit,
    val find: () -> Unit,
    val addToHomeScreen: () -> Unit,
    val textZoom: () -> Unit,
    val toggleDesktop: () -> Unit,
    val toggleAdBlock: (Boolean) -> Unit,
    val protection: () -> Unit,
    val sitePermissions: () -> Unit,
    val pageTools: () -> Unit,
    val settings: () -> Unit,
    val exit: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserMenuSheet(state: BrowserMenuState, actions: BrowserMenuActions, onDismiss: () -> Unit) {
    val c = Deeper.colors
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.surface,
        contentColor = c.textPrimary,
    ) {
        @Composable
        fun item(icon: ImageVector, label: Int, enabled: Boolean = true, trailing: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
            Row(
                Modifier.fillMaxWidth().clickable(enabled = enabled) { onDismiss(); onClick() }
                    .heightIn(min = 48.dp).padding(horizontal = Spacing.xl),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(icon, contentDescription = null, tint = if (enabled) c.textPrimary else c.textMuted)
                Spacer(Modifier.width(Spacing.lg + Spacing.xs))
                Text(stringResource(label), Modifier.weight(1f), color = if (enabled) c.textPrimary else c.textMuted)
                trailing?.invoke()
            }
        }
        @Composable
        fun divider() = HorizontalDivider(Modifier.padding(horizontal = Spacing.xl, vertical = Spacing.xs), color = c.border)
        val page = state.hasPage
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 12.dp)) {
            item(Icons.Rounded.Add, R.string.tabs_new, onClick = actions.newTab)
            item(Icons.Rounded.VisibilityOff, R.string.tabs_new_incognito, onClick = actions.newPrivateTab)
            divider()
            item(Icons.Rounded.Star, R.string.browser_bookmarks, onClick = actions.bookmarks)
            item(Icons.Rounded.Bookmarks, R.string.bx_reading_list, onClick = actions.readingList)
            item(Icons.Rounded.History, R.string.browser_history, onClick = actions.history)
            item(Icons.Rounded.Download, R.string.nav_downloads, onClick = actions.downloads)
            divider()
            item(
                if (state.bookmarked) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                if (state.bookmarked) R.string.browser_remove_bookmark else R.string.bx_add_bookmark,
                page, onClick = actions.toggleBookmark,
            )
            item(Icons.Rounded.BookmarkAdd, R.string.bx_add_reading, page, onClick = actions.addToReadingList)
            item(Icons.Rounded.Share, R.string.action_share, page, onClick = actions.share)
            item(Icons.Rounded.ContentCopy, R.string.browser_copy_link, page, onClick = actions.copyLink)
            item(Icons.Rounded.Search, R.string.browser_find, page, onClick = actions.find)
            item(Icons.Rounded.AddToHomeScreen, R.string.bx_add_home_screen, page, onClick = actions.addToHomeScreen)
            item(Icons.Rounded.TextFields, R.string.browser_text_zoom, onClick = actions.textZoom)
            divider()
            item(Icons.Rounded.DesktopWindows, R.string.browser_desktop_mode, trailing = {
                Switch(checked = state.desktop, onCheckedChange = null, colors = deeperSwitchColors())
            }, onClick = actions.toggleDesktop)
            item(Icons.Rounded.Block, R.string.bx_ad_blocker, trailing = {
                Switch(checked = state.adBlock, onCheckedChange = null, colors = deeperSwitchColors())
            }, onClick = { actions.toggleAdBlock(!state.adBlock) })
            item(Icons.Rounded.Shield, R.string.browser_protection_settings, onClick = actions.protection)
            item(Icons.Rounded.Lock, R.string.menu_site_permissions, onClick = actions.sitePermissions)
            item(Icons.Rounded.MenuBook, R.string.pt_title, onClick = actions.pageTools)
            item(Icons.Rounded.Settings, R.string.nav_settings, onClick = actions.settings)
            item(Icons.AutoMirrored.Rounded.ExitToApp, R.string.bx_exit, onClick = actions.exit)
        }
    }
}
