@file:OptIn(ExperimentalMaterial3Api::class)

package com.deeper.download.ui

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Debug
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deeper.download.R
import com.deeper.download.core.AddressSuggestion
import com.deeper.download.core.BackupParse
import com.deeper.download.core.BrowserBackupData
import com.deeper.download.core.DiagSection
import com.deeper.download.core.OfflineKind
import com.deeper.download.core.OfflinePage
import com.deeper.download.core.READER_EXTRACT_JS
import com.deeper.download.core.ReaderArticle
import com.deeper.download.core.ReaderPrefs
import com.deeper.download.core.ReaderTheme
import com.deeper.download.core.SearchEngine
import com.deeper.download.core.SuggestionKind
import com.deeper.download.core.TRANSLATE_LANGUAGES
import com.deeper.download.core.addressSuggestions
import com.deeper.download.core.backupTabs
import com.deeper.download.core.backupToJson
import com.deeper.download.core.buildDiagnosticsReport
import com.deeper.download.core.buildReaderHtml
import com.deeper.download.core.canTranslate
import com.deeper.download.core.decryptBackup
import com.deeper.download.core.encryptBackup
import com.deeper.download.core.formatBytes
import com.deeper.download.core.isTranslatedUrl
import com.deeper.download.core.mergeLibraries
import com.deeper.download.core.mergeReading
import com.deeper.download.core.offlineTotalBytes
import com.deeper.download.core.originalUrlOfTranslated
import com.deeper.download.core.parseBackup
import com.deeper.download.core.parseReaderResult
import com.deeper.download.core.readerThemeById
import com.deeper.download.core.redactUrl
import com.deeper.download.core.searchEngineById
import com.deeper.download.core.translateLanguageByCode
import com.deeper.download.core.translateUrl
import com.deeper.download.deeperApp
import com.deeper.download.platform.BrowserExtras
import com.deeper.download.platform.BrowserMode
import com.deeper.download.platform.OfflinePageStore
import com.deeper.download.platform.WebEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class Panel { NONE, SEARCH, OFFLINE, BACKUP, DIAGNOSTICS }

private fun stamp(ms: Long): String = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(ms))

/**
 * Everything behind the browser menu's "Page tools" entry: reader mode, page translation, saving pages for
 * offline reading and the list of saved pages, the search and address-bar settings, the browser backup,
 * and the diagnostics screen. It lives in one place so the rest of the browser screen only has to show it.
 */
@Composable
fun PageToolsHost(vm: BrowserViewModel, showTools: Boolean, onDismissTools: () -> Unit, snackbar: SnackbarHostState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val extras = remember { BrowserExtras.get(context) }
    val store = remember { OfflinePageStore.get(context) }
    val tabs by vm.tabs.collectAsStateWithLifecycle()
    val activeId by vm.activeTabId.collectAsStateWithLifecycle()
    val controller = vm.controller
    val incognito = tabs.firstOrNull { it.id == activeId }?.incognito == true
    var panel by remember { mutableStateOf(Panel.NONE) }
    var reader by remember { mutableStateOf<ReaderArticle?>(null) }
    var readerUrl by remember { mutableStateOf("") }
    var viewing by remember { mutableStateOf<OfflinePage?>(null) }
    val originals = remember { mutableStateMapOf<String, String>() }
    var pendingTranslate by remember { mutableStateOf<String?>(null) }
    var sawLoading by remember { mutableStateOf(false) }
    val prefs by extras.settings.collectAsStateWithLifecycle()

    fun say(res: Int) { scope.launch { snackbar.showSnackbar(context.getString(res)) } }

    val url = controller.url
    val hasPage = url.startsWith("http://", true) || url.startsWith("https://", true)
    val translatedNow = isTranslatedUrl(url)

    // Translation outcome: a translated page that loads is left alone; one that fails puts the original back.
    LaunchedEffect(pendingTranslate, controller.loading, controller.failed, controller.title, url) {
        val original = pendingTranslate ?: return@LaunchedEffect
        if (controller.loading) { sawLoading = true; return@LaunchedEffect }
        if (!sawLoading) return@LaunchedEffect
        val bad = controller.failed || controller.title.startsWith("Error", true) || controller.title.startsWith("404")
        pendingTranslate = null
        sawLoading = false
        if (bad) {
            originals.remove(activeId)
            say(R.string.pt_translate_failed)
            controller.load(original)
        }
    }

    if (showTools) {
        DeeperSheet(onDismiss = onDismissTools) {
            Text(stringResource(R.string.pt_title), style = MaterialTheme.typography.titleLarge, color = Deeper.colors.textPrimary)
            ToolRow(Icons.Rounded.MenuBook, R.string.pt_reader, hasPage && !translatedNow) {
                onDismissTools()
                controller.webView.evaluateJavascript(READER_EXTRACT_JS) { raw ->
                    val article = parseReaderResult(raw)
                    if (article == null) say(R.string.pt_reader_none) else { readerUrl = controller.url; reader = article }
                }
            }
            val showingOriginal = translatedNow || originals.containsKey(activeId)
            ToolRow(
                Icons.Rounded.Translate,
                if (showingOriginal) R.string.pt_translate_original else R.string.pt_translate,
                if (showingOriginal) true else canTranslate(url),
            ) {
                onDismissTools()
                if (showingOriginal) {
                    val back = originals[activeId] ?: originalUrlOfTranslated(url)
                    originals.remove(activeId)
                    pendingTranslate = null
                    if (back != null) controller.load(back) else controller.goBack()
                } else {
                    originals[activeId] = url
                    sawLoading = false
                    pendingTranslate = url
                    controller.load(translateUrl(url, prefs.translateLang))
                }
            }
            if (!showingOriginal) {
                Text(
                    stringResource(R.string.pt_translate_note, translateLanguageByCode(prefs.translateLang).label),
                    style = MaterialTheme.typography.bodySmall, color = Deeper.colors.textSecondary,
                )
                LanguageRow(prefs.translateLang) { code -> extras.update { it.copy(translateLang = code) } }
            }
            ToolRow(Icons.Rounded.Storage, R.string.pt_save_archive, hasPage && !incognito && !translatedNow) {
                onDismissTools()
                val reserved = store.reserve(url, controller.title, OfflineKind.ARCHIVE)
                if (reserved == null) say(R.string.pt_save_failed) else {
                    val (page, file) = reserved
                    controller.webView.saveWebArchive(file.path, false) { path ->
                        scope.launch {
                            val ok = path != null && withContext(Dispatchers.IO) { store.commit(page, file) }
                            if (!ok) withContext(Dispatchers.IO) { file.delete() }
                            say(if (ok) R.string.pt_saved_archive else R.string.pt_save_failed)
                        }
                    }
                }
            }
            ToolRow(Icons.Rounded.Storage, R.string.pt_save_snapshot, hasPage && !incognito && !translatedNow) {
                onDismissTools()
                val pageUrl = url
                val title = controller.title
                controller.webView.evaluateJavascript(READER_EXTRACT_JS) { raw ->
                    val article = parseReaderResult(raw)
                    val reserved = store.reserve(pageUrl, title.ifBlank { article?.title.orEmpty() }, OfflineKind.SNAPSHOT)
                    if (article == null) say(R.string.pt_snapshot_none)
                    else if (reserved == null) say(R.string.pt_save_failed)
                    else scope.launch {
                        val (page, file) = reserved
                        val ok = withContext(Dispatchers.IO) {
                            runCatching { file.writeText(buildReaderHtml(article, ReaderPrefs(), pageUrl)) }.isSuccess && store.commit(page, file)
                        }
                        say(if (ok) R.string.pt_saved_snapshot else R.string.pt_save_failed)
                    }
                }
            }
            if (incognito) Text(stringResource(R.string.pt_private_no_save), style = MaterialTheme.typography.bodySmall, color = Deeper.colors.textSecondary)
            HorizontalDivider(color = Deeper.colors.border)
            ToolRow(Icons.Rounded.Storage, R.string.pt_offline_list, true) { onDismissTools(); panel = Panel.OFFLINE }
            ToolRow(Icons.Rounded.Search, R.string.pt_search_settings, true) { onDismissTools(); panel = Panel.SEARCH }
            ToolRow(Icons.Rounded.Backup, R.string.pt_backup, true) { onDismissTools(); panel = Panel.BACKUP }
            ToolRow(Icons.Rounded.BugReport, R.string.pt_diagnostics, true) { onDismissTools(); panel = Panel.DIAGNOSTICS }
        }
    }

    when (panel) {
        Panel.SEARCH -> SearchSettingsSheet(extras) { panel = Panel.NONE }
        Panel.OFFLINE -> OfflineListSheet(store, onOpen = { viewing = it; panel = Panel.NONE }, onClose = { panel = Panel.NONE })
        Panel.BACKUP -> BackupSheet(vm, extras, snackbar) { panel = Panel.NONE }
        Panel.DIAGNOSTICS -> DiagnosticsSheet(vm, extras) { panel = Panel.NONE }
        Panel.NONE -> {}
    }

    reader?.let { article ->
        ReaderDialog(
            article = article,
            prefs = prefs.reader,
            sourceUrl = readerUrl,
            onPrefs = { next -> extras.update { it.copy(reader = next) } },
            onLink = { link -> reader = null; vm.openInNewTab(link) },
            onClose = { reader = null },
        )
    }
    viewing?.let { page ->
        OfflineViewerDialog(
            page = page,
            store = store,
            onLink = { link -> viewing = null; vm.openInNewTab(link) },
            onDelete = { store.delete(page.id); viewing = null },
            onClose = { viewing = null },
        )
    }
}

@Composable
private fun ToolRow(icon: ImageVector, label: Int, enabled: Boolean, onClick: () -> Unit) {
    val c = Deeper.colors
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = if (enabled) c.textPrimary else c.textMuted)
        Spacer(Modifier.width(16.dp))
        Text(stringResource(label), color = if (enabled) c.textPrimary else c.textMuted)
    }
}

@Composable
private fun LanguageRow(selected: String, onPick: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().heightIn(max = 160.dp).verticalScroll(rememberScrollState())) {
        TRANSLATE_LANGUAGES.chunked(3).forEach { rowItems ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                rowItems.forEach { lang ->
                    FilterChip(
                        selected = lang.code == selected,
                        onClick = { onPick(lang.code) },
                        label = { Text(lang.label, maxLines = 1) },
                    )
                }
            }
        }
    }
}

// ---------------- Reader ----------------

@Composable
private fun ReaderDialog(
    article: ReaderArticle,
    prefs: ReaderPrefs,
    sourceUrl: String,
    onPrefs: (ReaderPrefs) -> Unit,
    onLink: (String) -> Unit,
    onClose: () -> Unit,
) {
    val c = Deeper.colors
    val html = remember(article, prefs, sourceUrl) { buildReaderHtml(article, prefs, sourceUrl) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = c.background) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.pt_reader_exit)) }
                    Text(stringResource(R.string.pt_reader), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                    TextButton(onClick = { onPrefs(prefs.copy(fontPercent = prefs.fontPercent - 10)) }) { Text("A-") }
                    TextButton(onClick = { onPrefs(prefs.copy(fontPercent = prefs.fontPercent + 10)) }) { Text("A+") }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ReaderTheme.entries.forEach { t ->
                        FilterChip(
                            selected = prefs.theme == t,
                            onClick = { onPrefs(prefs.copy(theme = readerThemeById(t.id))) },
                            label = { Text(stringResource(readerThemeLabel(t)), maxLines = 1) },
                        )
                    }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { onPrefs(prefs.copy(lineSpacing = prefs.lineSpacing - 0.2f)) }) { Text(stringResource(R.string.pt_reader_tighter)) }
                    OutlinedButton(onClick = { onPrefs(prefs.copy(lineSpacing = prefs.lineSpacing + 0.2f)) }) { Text(stringResource(R.string.pt_reader_looser)) }
                    FilterChip(selected = prefs.serif, onClick = { onPrefs(prefs.copy(serif = !prefs.serif)) }, label = { Text(stringResource(R.string.pt_reader_serif)) })
                }
                HorizontalDivider(color = c.border)
                // The article is shown in its own web view with scripts off; the page behind it is not touched.
                AndroidView(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = false
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            settings.setGeolocationEnabled(false)
                            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                    val target = request.url.toString()
                                    if (target.startsWith("http://", true) || target.startsWith("https://", true)) onLink(target)
                                    return true
                                }
                            }
                        }
                    },
                    update = { view ->
                        if (view.tag != html) {
                            view.tag = html
                            view.loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
                        }
                    },
                    onRelease = { it.destroy() },
                )
            }
        }
    }
}

private fun readerThemeLabel(t: ReaderTheme): Int = when (t) {
    ReaderTheme.LIGHT -> R.string.pt_theme_light
    ReaderTheme.SEPIA -> R.string.pt_theme_sepia
    ReaderTheme.DARK -> R.string.pt_theme_dark
    ReaderTheme.BLACK -> R.string.pt_theme_black
}

// ---------------- Offline pages ----------------

@Composable
private fun OfflineListSheet(store: OfflinePageStore, onOpen: (OfflinePage) -> Unit, onClose: () -> Unit) {
    val c = Deeper.colors
    val pages by store.pages.collectAsStateWithLifecycle()
    var confirmAll by remember { mutableStateOf(false) }
    DeeperSheet(onDismiss = onClose, skipPartial = true) {
        Text(stringResource(R.string.pt_offline_list), style = MaterialTheme.typography.titleLarge, color = c.textPrimary)
        Text(
            stringResource(R.string.pt_offline_storage, formatBytes(offlineTotalBytes(pages)), pages.size, formatBytes(store.freeBytes())),
            style = MaterialTheme.typography.bodySmall, color = c.textSecondary,
        )
        Text(stringResource(R.string.pt_offline_kinds), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        if (pages.isEmpty()) {
            Text(stringResource(R.string.pt_offline_empty), color = c.textSecondary)
        } else {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                pages.forEach { page ->
                    Row(Modifier.fillMaxWidth().clickable { onOpen(page) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(page.title, maxLines = 2, color = c.textPrimary)
                            Text(
                                stringResource(if (page.kind == OfflineKind.ARCHIVE) R.string.pt_kind_archive else R.string.pt_kind_snapshot) +
                                    " · " + formatBytes(page.bytes) + " · " + stamp(page.savedAt),
                                style = MaterialTheme.typography.bodySmall, color = c.textSecondary,
                            )
                            Text(redactUrl(page.url), style = MaterialTheme.typography.bodySmall, color = c.textMuted, maxLines = 1)
                        }
                        IconButton(onClick = { store.delete(page.id) }) {
                            Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.pt_delete))
                        }
                    }
                }
            }
            OutlinedButton(onClick = { confirmAll = true }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.pt_delete_all)) }
        }
    }
    if (confirmAll) {
        AlertDialog(
            onDismissRequest = { confirmAll = false },
            title = { Text(stringResource(R.string.pt_delete_all)) },
            text = { Text(stringResource(R.string.pt_delete_all_body)) },
            confirmButton = { TextButton(onClick = { store.deleteAll(); confirmAll = false }) { Text(stringResource(R.string.pt_delete)) } },
            dismissButton = { TextButton(onClick = { confirmAll = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
private fun OfflineViewerDialog(page: OfflinePage, store: OfflinePageStore, onLink: (String) -> Unit, onDelete: () -> Unit, onClose: () -> Unit) {
    val c = Deeper.colors
    val file = remember(page) { store.fileOf(page)?.takeIf { it.isFile && it.length() > 0 } }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = c.background) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.action_close)) }
                    Text(page.title, Modifier.weight(1f), maxLines = 1, style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                }
                Text(
                    stringResource(if (page.kind == OfflineKind.ARCHIVE) R.string.pt_viewer_archive else R.string.pt_viewer_snapshot),
                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall, color = c.textSecondary,
                )
                HorizontalDivider(color = c.border)
                if (file == null) {
                    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(stringResource(R.string.pt_viewer_missing), color = c.error)
                        OutlinedButton(onClick = onDelete) { Text(stringResource(R.string.pt_delete)) }
                    }
                } else {
                    // Scripts off, and for a full archive the network is off too: it shows only what was saved.
                    AndroidView(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                settings.javaScriptEnabled = false
                                settings.allowFileAccess = page.kind == OfflineKind.ARCHIVE
                                settings.allowContentAccess = false
                                settings.setGeolocationEnabled(false)
                                settings.blockNetworkLoads = page.kind == OfflineKind.ARCHIVE
                                settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                        val target = request.url.toString()
                                        if (target.startsWith("http://", true) || target.startsWith("https://", true)) onLink(target)
                                        return true
                                    }
                                }
                                if (page.kind == OfflineKind.ARCHIVE) loadUrl(Uri.fromFile(file).toString())
                                else loadDataWithBaseURL(null, file.readText(), "text/html", "utf-8", null)
                            }
                        },
                        onRelease = { it.destroy() },
                    )
                }
            }
        }
    }
}

// ---------------- Search and address bar settings ----------------

@Composable
private fun SearchSettingsSheet(extras: BrowserExtras, onClose: () -> Unit) {
    val c = Deeper.colors
    val s by extras.settings.collectAsStateWithLifecycle()
    val history by extras.searchHistory.collectAsStateWithLifecycle()
    DeeperSheet(onDismiss = onClose, skipPartial = true) {
        Text(stringResource(R.string.pt_search_settings), style = MaterialTheme.typography.titleLarge, color = c.textPrimary)
        Text(stringResource(R.string.pt_search_engine), style = MaterialTheme.typography.titleSmall, color = c.textPrimary)
        SearchEngine.entries.forEach { engine ->
            Row(
                Modifier.fillMaxWidth().clickable { extras.update { it.copy(engine = searchEngineById(engine.id)) } }.heightIn(min = 44.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = s.engine == engine, onClick = { extras.update { it.copy(engine = engine) } })
                Text(engine.label, color = c.textPrimary)
            }
        }
        SwitchRow(R.string.pt_online_suggestions, R.string.pt_online_suggestions_hint, s.onlineSuggestions) { v -> extras.update { it.copy(onlineSuggestions = v) } }
        SwitchRow(R.string.pt_clipboard_suggest, R.string.pt_clipboard_suggest_hint, s.clipboardSuggest) { v -> extras.update { it.copy(clipboardSuggest = v) } }
        OutlinedButton(onClick = { extras.clearSearchHistory() }, enabled = history.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.pt_clear_searches))
        }
    }
}

@Composable
private fun SwitchRow(title: Int, hint: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    val c = Deeper.colors
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(title), color = c.textPrimary)
            Text(stringResource(hint), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        }
        DeeperSwitch(checked, onChange)
    }
}

// ---------------- Backup ----------------

private val PREF_ENGINE = "search_engine"
private val PREF_ONLINE = "online_suggestions"
private val PREF_CLIPBOARD = "clipboard_suggest"
private val PREF_LANG = "translate_lang"
private val PREF_R_FONT = "reader_font"
private val PREF_R_SPACING = "reader_spacing"
private val PREF_R_THEME = "reader_theme"
private val PREF_R_SERIF = "reader_serif"
private val PREF_MODE = "browser_mode"
private val PREF_3P = "block_3p_cookies"
private val PREF_DNT = "do_not_track"
private val PREF_COSMETIC = "block_cosmetic_ads"

/** The browser preferences that go into a backup: only choices, never data. */
private fun collectPrefs(context: Context, extras: BrowserExtras): Map<String, String> {
    val x = extras.settings.value
    val a = context.deeperApp.settings.settings.value
    return mapOf(
        PREF_ENGINE to x.engine.id, PREF_ONLINE to x.onlineSuggestions.toString(), PREF_CLIPBOARD to x.clipboardSuggest.toString(),
        PREF_LANG to x.translateLang, PREF_R_FONT to x.reader.fontPercent.toString(), PREF_R_SPACING to x.reader.lineSpacing.toString(),
        PREF_R_THEME to x.reader.theme.id, PREF_R_SERIF to x.reader.serif.toString(),
        PREF_MODE to a.browserMode.name, PREF_3P to a.blockThirdPartyCookies.toString(),
        PREF_DNT to a.doNotTrack.toString(), PREF_COSMETIC to a.blockCosmeticAds.toString(),
    )
}

/** Applies known keys with valid values; anything else in the file is ignored. */
private fun applyPrefs(context: Context, extras: BrowserExtras, map: Map<String, String>) {
    extras.update { cur ->
        cur.copy(
            engine = map[PREF_ENGINE]?.let { searchEngineById(it) } ?: cur.engine,
            onlineSuggestions = map[PREF_ONLINE]?.toBooleanStrictOrNull() ?: cur.onlineSuggestions,
            clipboardSuggest = map[PREF_CLIPBOARD]?.toBooleanStrictOrNull() ?: cur.clipboardSuggest,
            translateLang = map[PREF_LANG] ?: cur.translateLang,
            reader = cur.reader.copy(
                fontPercent = map[PREF_R_FONT]?.toIntOrNull() ?: cur.reader.fontPercent,
                lineSpacing = map[PREF_R_SPACING]?.toFloatOrNull() ?: cur.reader.lineSpacing,
                theme = map[PREF_R_THEME]?.let { readerThemeById(it) } ?: cur.reader.theme,
                serif = map[PREF_R_SERIF]?.toBooleanStrictOrNull() ?: cur.reader.serif,
            ),
        )
    }
    context.deeperApp.settings.update { a ->
        a.copy(
            browserMode = map[PREF_MODE]?.let { m -> runCatching { BrowserMode.valueOf(m) }.getOrNull() } ?: a.browserMode,
            blockThirdPartyCookies = map[PREF_3P]?.toBooleanStrictOrNull() ?: a.blockThirdPartyCookies,
            doNotTrack = map[PREF_DNT]?.toBooleanStrictOrNull() ?: a.doNotTrack,
            blockCosmeticAds = map[PREF_COSMETIC]?.toBooleanStrictOrNull() ?: a.blockCosmeticAds,
        )
    }
}

private const val MAX_BACKUP_BYTES = 5 * 1024 * 1024

@Composable
private fun BackupSheet(vm: BrowserViewModel, extras: BrowserExtras, snackbar: SnackbarHostState, onClose: () -> Unit) {
    val c = Deeper.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var encrypt by remember { mutableStateOf(false) }
    var passphrase by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<Int?>(null) }
    var needPassFor by remember { mutableStateOf<String?>(null) }
    var importPass by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<BrowserBackupData?>(null) }
    var openTabs by remember { mutableStateOf(false) }

    fun accept(text: String, pass: CharArray?) {
        when (val parsed = parseBackup(text)) {
            is BackupParse.Ok -> pending = parsed.data
            BackupParse.Encrypted -> {
                if (pass == null) { needPassFor = text; return }
                val plain = decryptBackup(text, pass)
                if (plain == null) { message = R.string.pt_backup_wrong_pass; return }
                when (val inner = parseBackup(plain)) {
                    is BackupParse.Ok -> pending = inner.data
                    else -> message = R.string.pt_backup_bad
                }
            }
            is BackupParse.Bad -> message = R.string.pt_backup_bad
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val (snapshots, active) = vm.tabSnapshotsForBackup()
                    val data = BrowserBackupData(
                        createdAt = System.currentTimeMillis(),
                        library = vm.bookmarkLibrary.value,
                        preferences = collectPrefs(context, extras),
                        tabs = backupTabs(snapshots),
                        activeTab = active,
                        reading = vm.home.value.reading,
                    )
                    val plain = backupToJson(data)
                    val out = if (encrypt) encryptBackup(plain, passphrase.toCharArray()) else plain
                    context.contentResolver.openOutputStream(uri)?.use { it.write(out.toByteArray(Charsets.UTF_8)) } != null
                }.getOrDefault(false)
            }
            message = if (ok) R.string.pt_backup_saved else R.string.pt_backup_save_failed
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        val bytes = input.readBytes()
                        if (bytes.size > MAX_BACKUP_BYTES) null else String(bytes, Charsets.UTF_8)
                    }
                }.getOrNull()
            }
            if (text == null) message = R.string.pt_backup_bad else accept(text, null)
        }
    }

    DeeperSheet(onDismiss = onClose, skipPartial = true) {
        Text(stringResource(R.string.pt_backup), style = MaterialTheme.typography.titleLarge, color = c.textPrimary)
        Text(stringResource(R.string.pt_backup_contents), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        SwitchRow(R.string.pt_backup_encrypt, R.string.pt_backup_encrypt_hint, encrypt) { encrypt = it }
        if (encrypt) {
            OutlinedTextField(
                value = passphrase, onValueChange = { passphrase = it }, singleLine = true,
                label = { Text(stringResource(R.string.pt_backup_pass)) },
                visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
            )
            Text(stringResource(R.string.pt_backup_pass_warning), style = MaterialTheme.typography.bodySmall, color = c.error)
        }
        PrimaryButton(
            text = stringResource(R.string.pt_backup_export),
            onClick = { exportLauncher.launch("deeper-browser-backup.json") },
            enabled = !encrypt || passphrase.length >= 6,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedButton(onClick = { importLauncher.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.pt_backup_import))
        }
        message?.let { Text(stringResource(it), color = c.textPrimary) }
    }

    needPassFor?.let { text ->
        AlertDialog(
            onDismissRequest = { needPassFor = null; importPass = "" },
            title = { Text(stringResource(R.string.pt_backup_pass)) },
            text = {
                OutlinedTextField(
                    value = importPass, onValueChange = { importPass = it }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val p = importPass.toCharArray()
                    needPassFor = null
                    importPass = ""
                    accept(text, p)
                }) { Text(stringResource(R.string.pt_backup_import)) }
            },
            dismissButton = { TextButton(onClick = { needPassFor = null; importPass = "" }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }

    pending?.let { data ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(stringResource(R.string.pt_backup_restore_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.pt_backup_restore_body, data.library.bookmarks.size, data.library.folders.size, data.reading.size, data.tabs.size))
                    Row(Modifier.fillMaxWidth().clickable { openTabs = !openTabs }, verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.Checkbox(checked = openTabs, onCheckedChange = { openTabs = it })
                        Text(stringResource(R.string.pt_backup_open_tabs))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val added = vm.restoreFromBackup(data, openTabs)
                    applyPrefs(context, extras, data.preferences)
                    pending = null
                    message = R.string.pt_backup_restored
                    scope.launch { snackbar.showSnackbar(context.getString(R.string.pt_backup_restored_n, added)) }
                }) { Text(stringResource(R.string.pt_backup_restore)) }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

// ---------------- Diagnostics ----------------

private fun webKitFeatureRows(): List<Pair<String, String>> {
    val names = listOf(
        "SAFE_BROWSING_ENABLE", "MULTI_PROFILE", "WEB_VIEW_RENDERER_CLIENT_BASIC_USAGE", "WEB_MESSAGE_LISTENER",
        "DOCUMENT_START_SCRIPT", "SERVICE_WORKER_BASIC_USAGE", "SERVICE_WORKER_SHOULD_INTERCEPT_REQUEST",
        "FORCE_DARK", "ALGORITHMIC_DARKENING", "PROXY_OVERRIDE",
    )
    return names.map { it to if (WebEngine.supported(it)) "yes" else "no" }
}

/** Builds the diagnostics sections. Only versions, counts, settings and site names go in; no cookies, passwords, tokens or page content. */
private fun buildSections(context: Context, vm: BrowserViewModel, extras: BrowserExtras): List<DiagSection> {
    val info = WebEngine.detect(context)
    val tabs = vm.tabs.value
    val normal = tabs.filter { !it.incognito }
    val active = tabs.firstOrNull { it.id == vm.activeTabId.value }
    val controller = vm.controller
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    val sys = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
    val mem = Debug.MemoryInfo().also { Debug.getMemoryInfo(it) }
    val rt = Runtime.getRuntime()
    val prot = vm.protection
    val lists = prot.lists.value + prot.seedLists.value
    val totals = prot.totals.value
    val session = prot.session.value
    val app = context.deeperApp.settings.settings.value
    val x = extras.settings.value
    val mb = { b: Long -> "%.1f MB".format(b / 1048576.0) }
    return listOf(
        DiagSection(
            "WebView",
            listOf(
                "Provider" to (info.providerLabel ?: "unknown"),
                "Package" to (info.providerPackage ?: "none"),
                "Version" to listOfNotNull(info.versionName, info.versionCode?.let { "($it)" }).joinToString(" ").ifBlank { "unknown" },
                "Chromium major" to (info.chromiumMajor?.toString() ?: "unknown"),
                "Status" to info.status.name,
            ),
        ),
        DiagSection("Android", listOf("Release" to Build.VERSION.RELEASE, "API level" to Build.VERSION.SDK_INT.toString(), "Device" to "${Build.MANUFACTURER} ${Build.MODEL}")),
        DiagSection("WebKit features", webKitFeatureRows()),
        DiagSection(
            "Tabs",
            buildList {
                add("Open tabs" to tabs.size.toString())
                add("Normal tabs" to normal.size.toString())
                add("Private tabs" to (tabs.size - normal.size).toString())
                add("Active tab" to if (active?.incognito == true) "private (not shown)" else redactUrl(controller.url).ifBlank { "home" })
                normal.take(20).forEachIndexed { i, t -> add("Tab ${i + 1}" to (redactUrl(t.url).ifBlank { "blank" } + if (t.desktop) " (desktop)" else "")) }
            },
        ),
        DiagSection(
            "Memory",
            listOf(
                "App total (PSS)" to mb(mem.totalPss * 1024L),
                "Java heap in use" to mb(rt.totalMemory() - rt.freeMemory()),
                "Java heap limit" to mb(rt.maxMemory()),
                "Device free" to mb(sys.availMem),
                "Device total" to mb(sys.totalMem),
                "Low memory" to sys.lowMemory.toString(),
            ),
        ),
        DiagSection(
            "Filter engine",
            buildList {
                add("Protection on" to prot.enabled.value.toString())
                add("Lists active" to lists.count { it.enabled }.toString() + " of " + lists.size)
                lists.forEach { l ->
                    add(l.list.name to buildString {
                        append(if (l.enabled) "on" else "off")
                        append(", ").append(l.ruleLines).append(" rules")
                        append(", updated ").append(if (l.updatedAt > 0) stamp(l.updatedAt) else "never")
                        if (l.failed) append(", last update failed")
                    })
                }
                add("Blocked this session" to "ads ${session.ads}, trackers ${session.trackers}, popups ${session.popups}")
                add("Blocked in total" to "ads ${totals.ads}, trackers ${totals.trackers}, popups ${totals.popups}")
            },
        ),
        DiagSection("Media detector", listOf("Items found on this page" to controller.media.size.toString())),
        DiagSection("Renderer", listOf("Renderer gone" to controller.rendererGone.toString(), "Renderer unresponsive" to controller.unresponsive.toString())),
        DiagSection(
            "Browser configuration",
            listOf(
                "Default page mode" to app.browserMode.name,
                "Block third-party cookies" to app.blockThirdPartyCookies.toString(),
                "Do Not Track" to app.doNotTrack.toString(),
                "Cosmetic ad blocking" to app.blockCosmeticAds.toString(),
                "Search engine" to x.engine.label,
                "Online suggestions" to x.onlineSuggestions.toString(),
                "Clipboard link suggestion" to x.clipboardSuggest.toString(),
                "Translate language" to x.translateLang,
                "Reader" to "${x.reader.fontPercent}%, spacing ${x.reader.lineSpacing}, ${x.reader.theme.id}, serif ${x.reader.serif}",
            ),
        ),
    )
}

@Composable
private fun DiagnosticsSheet(vm: BrowserViewModel, extras: BrowserExtras, onClose: () -> Unit) {
    val c = Deeper.colors
    val context = LocalContext.current
    var tick by remember { mutableStateOf(0) }
    val sections = remember(tick) { buildSections(context, vm, extras) }
    DeeperSheet(onDismiss = onClose, skipPartial = true) {
        Text(stringResource(R.string.pt_diagnostics), style = MaterialTheme.typography.titleLarge, color = c.textPrimary)
        Text(stringResource(R.string.pt_diag_note), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            sections.forEach { s ->
                Text(s.title, style = MaterialTheme.typography.titleSmall, color = c.primary)
                s.rows.forEach { (k, v) ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(k, Modifier.weight(0.45f), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                        Text(v, Modifier.weight(0.55f), style = MaterialTheme.typography.bodySmall, color = c.textPrimary)
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { tick++ }) { Text(stringResource(R.string.pt_diag_refresh)) }
            PrimaryButton(
                text = stringResource(R.string.pt_diag_export),
                onClick = {
                    val report = buildDiagnosticsReport(sections, stamp(System.currentTimeMillis()))
                    val send = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, report) }
                    runCatching { context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                },
            )
        }
    }
}

// ---------------- Address bar suggestions ----------------

/**
 * The list under the address bar while it has focus. Pages come from bookmarks and history; earlier searches
 * from the search history; and, only when the user turned it on and the tab is not private, the search
 * engine's own suggestions and a link found on the clipboard.
 */
@Composable
fun AddressSuggestionsPanel(
    vm: BrowserViewModel,
    text: String,
    incognito: Boolean,
    clipboardText: String?,
    onPick: (AddressSuggestion) -> Unit,
) {
    val c = Deeper.colors
    val context = LocalContext.current
    val extras = remember { BrowserExtras.get(context) }
    val s by extras.settings.collectAsStateWithLifecycle()
    val searches by extras.searchHistory.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()
    val bookmarks by vm.bookmarks.collectAsStateWithLifecycle()
    var online by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(text, s.onlineSuggestions, s.engine, incognito) {
        online = emptyList()
        if (!s.onlineSuggestions || incognito || text.trim().length < 2) return@LaunchedEffect
        delay(300)
        online = extras.fetchOnlineSuggestions(text)
    }
    val items = remember(text, history, bookmarks, searches, online, clipboardText, incognito, s.clipboardSuggest) {
        addressSuggestions(
            query = text,
            history = if (incognito) emptyList() else history,
            bookmarks = bookmarks,
            // A private tab neither shows nor uses the saved searches.
            searchHistory = if (incognito) emptyList() else searches,
            clipboard = if (s.clipboardSuggest) clipboardText else null,
            online = online,
        )
    }
    if (items.isEmpty()) return
    Column(Modifier.fillMaxWidth().background(c.surface).heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
        items.forEach { item ->
            Row(Modifier.fillMaxWidth().clickable { onPick(item) }.heightIn(min = 48.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (item.url != null) Icons.Rounded.MenuBook else Icons.Rounded.Search,
                    contentDescription = null, tint = c.textSecondary,
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        when (item.kind) {
                            SuggestionKind.CLIPBOARD -> stringResource(R.string.pt_sugg_clipboard)
                            else -> item.text
                        },
                        maxLines = 1, color = c.textPrimary,
                    )
                    if (item.url != null) Text(redactUrl(item.url).substringAfter("://"), maxLines = 1, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                }
            }
        }
        if (text.isBlank() && searches.isNotEmpty() && !incognito) {
            TextButton(onClick = { extras.clearSearchHistory() }, modifier = Modifier.padding(horizontal = 8.dp)) {
                Text(stringResource(R.string.pt_clear_searches))
            }
        }
    }
}
