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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType

/** The start page: identity, search, shortcuts, recent pages and the protection counters. */
@Composable
fun BrowserHome(vm: BrowserViewModel, onOpen: (String) -> Unit, onSeeHistory: () -> Unit, onProtection: () -> Unit) {
    val c = Deeper.colors
    val home by vm.home.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()
    val enabled by vm.protection.enabled.collectAsStateWithLifecycle()
    val totals by vm.protection.totals.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<Shortcut?>(null) }
    var adding by remember { mutableStateOf(false) }
    val recent = remember(history) { history.distinctBy { it.url }.take(3) }

    Column(
        Modifier.fillMaxSize().background(c.background).verticalScroll(rememberScrollState()).padding(horizontal = DeeperTokens.Space16),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = 600.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(DeeperTokens.Space32))
            DeeperLogo(64.dp)
            Spacer(Modifier.height(DeeperTokens.Space8))
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium, color = c.textPrimary)
            Spacer(Modifier.height(DeeperTokens.Space20))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = { Text(stringResource(R.string.browser_address_hint), maxLines = 1) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                shape = CircleShape,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = c.surfaceVariant,
                    unfocusedContainerColor = c.surfaceVariant,
                    focusedBorderColor = c.primary,
                    unfocusedBorderColor = c.border,
                ),
                textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go, keyboardType = KeyboardType.Uri),
                keyboardActions = KeyboardActions(onGo = { if (query.isNotBlank()) { onOpen(query); query = "" } }),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(DeeperTokens.Space20))
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val columns = (maxWidth / 80.dp).toInt().coerceIn(3, 8)
                val cells: List<Shortcut?> = if (home.shortcuts.size < MAX_SHORTCUTS) home.shortcuts + null else home.shortcuts
                Column(verticalArrangement = Arrangement.spacedBy(DeeperTokens.Space12)) {
                    cells.chunked(columns).forEach { row ->
                        Row(Modifier.fillMaxWidth()) {
                            row.forEach { shortcut ->
                                if (shortcut == null) {
                                    AddTile(Modifier.weight(1f)) { adding = true }
                                } else {
                                    ShortcutTile(
                                        shortcut, Modifier.weight(1f),
                                        onOpen = { onOpen(shortcut.url) },
                                        onEdit = { editing = shortcut },
                                        onRemove = { vm.deleteShortcut(shortcut.id) },
                                    )
                                }
                            }
                            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
            if (recent.isNotEmpty()) {
                Spacer(Modifier.height(DeeperTokens.Space20))
                Panel(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(vertical = DeeperTokens.Space8)) {
                        Row(Modifier.padding(horizontal = DeeperTokens.Space16), verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.bx_continue), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = c.textPrimary)
                            TextButton(onClick = onSeeHistory) { Text(stringResource(R.string.bx_see_all)) }
                        }
                        recent.forEach { PageRow(it.url, it.title, onClick = { onOpen(it.url) }) }
                    }
                }
            }
            Spacer(Modifier.height(DeeperTokens.Space12))
            DeeperCard(onClick = onProtection, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(DeeperTokens.Space16), verticalArrangement = Arrangement.spacedBy(DeeperTokens.Space12)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DeeperTokens.Space12)) {
                        Icon(Icons.Rounded.Shield, null, tint = if (enabled) c.secondary else c.textMuted, modifier = Modifier.size(DeeperTokens.IconLarge))
                        Text(stringResource(R.string.protection_title), style = MaterialTheme.typography.titleSmall, color = c.textPrimary, modifier = Modifier.weight(1f))
                        DeeperStatusChip(
                            text = stringResource(if (enabled) R.string.protection_on else R.string.protection_off),
                            tone = if (enabled) DeeperStatusTone.Success else DeeperStatusTone.Neutral,
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        ProtectionCounter(totals.ads, stringResource(R.string.protection_ads), Icons.Rounded.Block, Modifier.weight(1f))
                        ProtectionCounter(totals.trackers, stringResource(R.string.protection_trackers), Icons.Rounded.VisibilityOff, Modifier.weight(1f))
                        ProtectionCounter(totals.popups, stringResource(R.string.protection_popups), Icons.AutoMirrored.Rounded.OpenInNew, Modifier.weight(1f))
                    }
                }
            }
            Spacer(Modifier.height(DeeperTokens.Space24))
        }
    }

    if (adding || editing != null) {
        ShortcutDialog(
            initial = editing,
            onDismiss = { adding = false; editing = null },
            onSave = { title, url ->
                val saved = vm.saveShortcut(editing?.id, title, url)
                if (saved) { adding = false; editing = null }
                saved
            },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShortcutTile(shortcut: Shortcut, modifier: Modifier, onOpen: () -> Unit, onEdit: () -> Unit, onRemove: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Box(modifier, contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.clip(MaterialTheme.shapes.medium)
                .combinedClickable(onClick = onOpen, onLongClick = { menu = true }, onLongClickLabel = stringResource(R.string.bx_edit))
                .padding(DeeperTokens.Space4),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            SiteIcon(shortcut.url, shortcut.title, Modifier.size(56.dp))
            Spacer(Modifier.height(DeeperTokens.Space4))
            Text(shortcut.title, style = MaterialTheme.typography.labelSmall, color = Deeper.colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.bx_edit)) }, onClick = { menu = false; onEdit() })
            DropdownMenuItem(text = { Text(stringResource(R.string.action_delete)) }, onClick = { menu = false; onRemove() })
        }
    }
}

@Composable
private fun AddTile(modifier: Modifier, onClick: () -> Unit) {
    val c = Deeper.colors
    Box(modifier, contentAlignment = Alignment.TopCenter) {
        Column(Modifier.clip(MaterialTheme.shapes.medium).clickable(onClick = onClick).padding(DeeperTokens.Space4), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(56.dp).clip(RoundedCornerShape(DeeperTokens.RadiusMedium)).background(c.surfaceVariant), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Add, contentDescription = null, tint = c.primary)
            }
            Spacer(Modifier.height(DeeperTokens.Space4))
            Text(stringResource(R.string.bx_add_shortcut), style = MaterialTheme.typography.labelSmall, color = c.textSecondary, maxLines = 1)
        }
    }
}

@Composable
private fun ShortcutDialog(initial: Shortcut?, onDismiss: () -> Unit, onSave: (String, String) -> Boolean) {
    var title by remember { mutableStateOf(initial?.title.orEmpty()) }
    var url by remember { mutableStateOf(initial?.url.orEmpty()) }
    var invalid by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (initial == null) R.string.bx_add_shortcut else R.string.bx_edit_shortcut)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(DeeperTokens.Space8)) {
                OutlinedTextField(title, { title = it }, label = { Text(stringResource(R.string.bx_name)) }, singleLine = true)
                OutlinedTextField(
                    url, { url = it; invalid = false },
                    label = { Text(stringResource(R.string.bx_address)) },
                    singleLine = true,
                    isError = invalid,
                    supportingText = if (invalid) ({ Text(stringResource(R.string.bx_invalid_address)) }) else null,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
            }
        },
        confirmButton = { TextButton(onClick = { invalid = !onSave(title, url) }) { Text(stringResource(R.string.bx_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** One saved or visited page: icon, title, address and an optional trailing control. */
@Composable
fun PageRow(url: String, title: String, onClick: () -> Unit, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    val c = Deeper.colors
    Row(
        modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 56.dp).padding(start = DeeperTokens.Space16, end = DeeperTokens.Space4, top = DeeperTokens.Space6, bottom = DeeperTokens.Space6),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SiteIcon(url, title, Modifier.size(36.dp))
        Spacer(Modifier.width(DeeperTokens.Space12))
        Column(Modifier.weight(1f)) {
            Text(title.ifBlank { url }, style = MaterialTheme.typography.bodyMedium, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(url, style = MaterialTheme.typography.bodySmall, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trailing?.invoke()
    }
}

/** A private tab with nothing loaded. The wording promises only what the private profile really does. */
@Composable
fun PrivateHome() {
    val c = Deeper.colors
    Column(
        Modifier.fillMaxSize().background(c.background).verticalScroll(rememberScrollState()).padding(DeeperTokens.Space32),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(DeeperTokens.Space16),
    ) {
        Spacer(Modifier.height(DeeperTokens.Space24))
        Icon(Icons.Rounded.VisibilityOff, contentDescription = null, tint = c.primary, modifier = Modifier.size(72.dp))
        Text(stringResource(R.string.tabs_incognito), style = MaterialTheme.typography.headlineMedium, color = c.textPrimary, textAlign = TextAlign.Center)
        Text(stringResource(R.string.bx_private_saved), color = c.textSecondary, textAlign = TextAlign.Center)
        Text(stringResource(R.string.bx_private_limits), style = MaterialTheme.typography.bodySmall, color = c.textMuted, textAlign = TextAlign.Center)
    }
}
