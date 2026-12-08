package com.deeper.download.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.deeper.download.deeperApp
import com.deeper.download.core.FileCategory
import com.deeper.download.core.RequestContext
import com.deeper.download.core.isDuplicateDownload
import com.deeper.download.core.isValidLink
import com.deeper.download.engine.Analysis
import com.deeper.download.engine.AnalysisException
import com.deeper.download.engine.Candidate
import com.deeper.download.engine.DownloadItem
import com.deeper.download.engine.DownloadStatus
import com.deeper.download.engine.LinkAnalyzer
import com.deeper.download.engine.NewPipeYouTubeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class DownloadFilter { ALL, ACTIVE, COMPLETED, FAILED, VIDEOS, TORRENTS }

sealed interface AddState {
    data object Idle : AddState
    data object Checking : AddState
    data class Failed(val kind: AnalysisException.Kind, val httpCode: Int = 0) : AddState
    data class Ready(val analysis: Analysis) : AddState
}

class DownloadsViewModel(app: Application) : AndroidViewModel(app) {
    private val engine = app.deeperApp.engine
    private val diagnostics = app.deeperApp.diagnostics

    init {
        // Download failures land in the local diagnostics log (once per
        // item; the URL's query string is redacted by the log itself).
        viewModelScope.launch {
            var knownFailed = emptySet<Long>()
            engine.items.collect { list ->
                val failed = list.filter { it.status == DownloadStatus.FAILED }
                for (item in failed) {
                    if (item.id !in knownFailed) {
                        val detail = item.diagnostics?.describe()?.takeIf { it.isNotEmpty() }?.let { " — $it" } ?: ""
                        diagnostics.log("download", "FAILED ${item.fileName} — ${item.errorCode ?: "unknown"}$detail — ${item.url}")
                    }
                }
                knownFailed = failed.map { it.id }.toSet()
            }
        }
    }
    private val analyzer = LinkAnalyzer(
        app.deeperApp.httpClient,
        NewPipeYouTubeSource(app.deeperApp.httpClient, app.deeperApp.requestContextProvider),
        videoSites = app.deeperApp.videoSites,
    )

    val items: StateFlow<List<DownloadItem>> = engine.items
    val speedHistory: StateFlow<List<Long>> = engine.speedHistory
    val settings = app.deeperApp.settings.settings

    private val _filter = MutableStateFlow(DownloadFilter.ALL)
    val filter: StateFlow<DownloadFilter> = _filter.asStateFlow()

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val _selection = MutableStateFlow<Set<Long>>(emptySet())
    val selection: StateFlow<Set<Long>> = _selection.asStateFlow()

    /** The list after the filter chip and the search text were applied, newest first. */
    val visible: StateFlow<List<DownloadItem>> = combine(engine.items, _filter, _query) { list, filter, query ->
        val q = query.trim()
        list.asSequence()
            .filter { item ->
                when (filter) {
                    DownloadFilter.ALL -> true
                    DownloadFilter.ACTIVE -> item.status != DownloadStatus.COMPLETED && item.status != DownloadStatus.FAILED
                    DownloadFilter.COMPLETED -> item.status == DownloadStatus.COMPLETED
                    DownloadFilter.FAILED -> item.status == DownloadStatus.FAILED
                    DownloadFilter.VIDEOS -> item.category == FileCategory.VIDEO
                    DownloadFilter.TORRENTS -> item.category == FileCategory.TORRENT
                }
            }
            .filter { q.isEmpty() || it.fileName.contains(q, ignoreCase = true) || it.url.contains(q, ignoreCase = true) }
            .sortedByDescending { it.createdAt }
            .toList()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun setFilter(value: DownloadFilter) {
        _filter.value = value
    }

    // ---- Grouping and sorting ----

    private val _groupMode = MutableStateFlow(GroupMode.NONE)
    val groupMode: StateFlow<GroupMode> = _groupMode.asStateFlow()

    private val _sortMode = MutableStateFlow(SortMode.DATE)
    val sortMode: StateFlow<SortMode> = _sortMode.asStateFlow()

    /** The visible list, grouped and sorted as the user chose (see DownloadsOrganizer). */
    val organized: StateFlow<List<DownloadSection>> =
        combine(visible, _groupMode, _sortMode) { list, group, sort -> organizeDownloads(list, group, sort) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun setGroupMode(value: GroupMode) {
        _groupMode.value = value
    }

    fun setSortMode(value: SortMode) {
        _sortMode.value = value
    }

    fun setQuery(value: String) {
        _query.value = value
    }

    // ---- Selection ----

    fun toggleSelected(id: Long) {
        _selection.value = _selection.value.let { if (id in it) it - id else it + id }
    }

    fun selectAllVisible() {
        _selection.value = visible.value.map { it.id }.toSet()
    }

    fun clearSelection() {
        _selection.value = emptySet()
    }

    // ---- Actions ----

    fun pause(ids: Collection<Long>) = engine.pause(ids)
    fun resume(ids: Collection<Long>) = engine.resume(ids)
    fun retry(ids: Collection<Long>) = engine.retry(ids)
    fun pauseAll() = engine.pauseAll()
    fun resumeAll() = engine.resumeAll()
    fun setSpeedLimit(id: Long, bps: Long) = engine.setSpeedLimit(id, bps)

    fun remove(ids: Set<Long>, deleteFile: Boolean) {
        engine.remove(ids, deleteFile)
        _selection.value = _selection.value - ids
    }

    fun item(id: Long): DownloadItem? = items.value.firstOrNull { it.id == id }

    suspend fun fileStillExists(item: DownloadItem): Boolean = engine.fileStillExists(item)

    /**
     * Renames a finished download (D31): the engine's rename, reusing
     * the shared rename rules — no second rename implementation.
     * Returns null on success, or a reason code (`not_finished`,
     * `no_change`, `missing`, `storage`) the UI turns into a message.
     */
    suspend fun rename(id: Long, newName: String): String? = engine.rename(id, newName)

    // ---- Add-link flow ----

    private val _addState = MutableStateFlow<AddState>(AddState.Idle)
    val addState: StateFlow<AddState> = _addState.asStateFlow()
    private var analyzeJob: Job? = null

    /** A link a private tab asked to download: it is probed and downloaded without the normal profile's cookies. */
    var privateLink: String? = null

    fun analyze(raw: String) {
        analyzeJob?.cancel()
        val link = raw.trim()
        if (link.isEmpty()) {
            _addState.value = AddState.Idle
            return
        }
        if (!isValidLink(link)) {
            _addState.value = AddState.Failed(AnalysisException.Kind.INVALID_LINK)
            return
        }
        _addState.value = AddState.Checking
        analyzeJob = viewModelScope.launch {
            _addState.value = try {
                // Add-Link has no page context: pass it explicitly
                // (pageUrl = null) so probes never inherit a page (D33).
                val isPrivate = link == privateLink?.trim()
                val found = analyzer.analyze(link, RequestContext(pageUrl = null, userAgent = null, incognito = isPrivate))
                AddState.Ready(if (isPrivate) found.asPrivate() else found)
            } catch (e: CancellationException) {
                throw e
            } catch (e: AnalysisException) {
                AddState.Failed(e.kind, e.httpCode)
            } catch (e: Exception) {
                AddState.Failed(AnalysisException.Kind.NETWORK)
            }
        }
    }

    fun resetAdd() {
        analyzeJob?.cancel()
        _addState.value = AddState.Idle
    }

    fun start(candidates: List<Candidate>, nameOverride: String?, later: Boolean = false) {
        engine.add(candidates, nameOverride, startPaused = later)
        resetAdd()
    }

    // ---- Duplicate warning and batch import ----

    /** True when [url] is already in the downloads list (spelling differences count as the same link). */
    fun isDuplicate(url: String): Boolean =
        url.isNotBlank() && isDuplicateDownload(url.trim(), items.value.map { it.url })

    /** Splits a pasted text into links that would be added and links already in the list. */
    fun batchPreview(text: String): BatchPreview = buildBatchPreview(text, items.value.map { it.url })

    /**
     * Probes every link with the same analyzer the single-link flow uses and
     * adds everything it finds in one engine call. A link that fails to probe
     * (dead, network down) is skipped and does not stop the others.
     */
    fun startBatch(links: List<String>) {
        if (links.isEmpty()) return
        viewModelScope.launch {
            val all = ArrayList<Candidate>()
            for (link in links) {
                try {
                    all += analyzer.analyze(link, RequestContext(pageUrl = null, userAgent = null)).candidates
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Skipped on purpose: one bad link must not block the batch.
                }
            }
            if (all.isNotEmpty()) engine.add(all)
        }
    }
}

/** The same analysis with every choice marked as coming from a private tab. */
internal fun Analysis.asPrivate(): Analysis = copy(candidates = candidates.map { it.copy(isPrivate = true) })
