package com.deeper.download.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.deeper.download.deeperApp
import com.deeper.download.core.FileCategory
import com.deeper.download.core.isValidLink
import com.deeper.download.engine.Analysis
import com.deeper.download.engine.AnalysisException
import com.deeper.download.engine.Candidate
import com.deeper.download.engine.DownloadItem
import com.deeper.download.engine.DownloadStatus
import com.deeper.download.engine.Http
import com.deeper.download.engine.LinkAnalyzer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class DownloadFilter { ALL, ACTIVE, COMPLETED, VIDEOS, TORRENTS }

/** Result of looking at one media link found in the browser. */
sealed interface MediaProbe {
    data class Ok(val candidate: Candidate) : MediaProbe
    data object Failed : MediaProbe
}

sealed interface AddState {
    data object Idle : AddState
    data object Checking : AddState
    data class Failed(val kind: AnalysisException.Kind, val httpCode: Int = 0) : AddState
    data class Ready(val analysis: Analysis) : AddState
}

class DownloadsViewModel(app: Application) : AndroidViewModel(app) {
    private val engine = app.deeperApp.engine
    private val analyzer = LinkAnalyzer(Http.newClient())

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

    // ---- Add-link flow ----

    private val _addState = MutableStateFlow<AddState>(AddState.Idle)
    val addState: StateFlow<AddState> = _addState.asStateFlow()
    private var analyzeJob: Job? = null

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
                AddState.Ready(analyzer.analyze(link))
            } catch (e: CancellationException) {
                throw e
            } catch (e: AnalysisException) {
                AddState.Failed(e.kind, e.httpCode)
            } catch (e: Exception) {
                AddState.Failed(AnalysisException.Kind.NETWORK)
            }
        }
    }

    /** Checks one direct media link (size, type, name) without starting a download. */
    suspend fun probeMedia(url: String): MediaProbe = try {
        analyzer.analyze(url).candidates.firstOrNull()?.let { MediaProbe.Ok(it) } ?: MediaProbe.Failed
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        MediaProbe.Failed
    }

    fun resetAdd() {
        analyzeJob?.cancel()
        _addState.value = AddState.Idle
    }

    fun start(candidates: List<Candidate>, nameOverride: String?) {
        engine.add(candidates, nameOverride)
        resetAdd()
    }
}
