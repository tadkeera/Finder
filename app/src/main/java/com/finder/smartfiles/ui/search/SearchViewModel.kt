package com.finder.smartfiles.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.finder.smartfiles.core.util.FileClassifier
import com.finder.smartfiles.core.util.SnapEntry
import com.finder.smartfiles.core.util.StorageSnapshot
import com.finder.smartfiles.data.AppContainer
import com.finder.smartfiles.data.model.FileCategory
import com.finder.smartfiles.data.model.SearchResult
import com.finder.smartfiles.data.model.SearchScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class SearchUiState(
    val query: String = "",
    val scope: SearchScope = SearchScope.ALL,
    val category: FileCategory? = null,
    val suggestions: List<String> = emptyList(),
    val searching: Boolean = false,
    val storageSearching: Boolean = false,
    val contentSearching: Boolean = false,
    val ocrEnabled: Boolean = true,
    val tookMs: Long = 0,
    val liveResults: List<SearchResult> = emptyList(),
    val error: String? = null
) {
    val displayResults: List<SearchResult>
        get() = if (category == null) liveResults
        else liveResults.filter { it.category == category }
}

/**
 * INSTANT live search: name hits come from the in-memory snapshot as you
 * type (debounced, milliseconds). Content/OCR search runs on submit and
 * merges into the same list. No database, no re-scans per keystroke.
 */
class SearchViewModel(private val container: AppContainer) : ViewModel() {

    private val _ui = MutableStateFlow(SearchUiState())
    val ui: StateFlow<SearchUiState> = _ui.asStateFlow()

    private var nameHits: List<SearchResult> = emptyList()
    private var contentHits: List<SearchResult> = emptyList()
    private var debounceJob: Job? = null
    private var contentJob: Job? = null

    init {
        viewModelScope.launch {
            container.settings.ocrEnabled.collect { on ->
                _ui.update { it.copy(ocrEnabled = on) }
            }
        }
        viewModelScope.launch {
            container.settings.recentQueries.collect { recents ->
                _ui.update { state ->
                    state.copy(suggestions = recents.filter {
                        it.contains(state.query, true) && !it.equals(state.query, true)
                    })
                }
            }
        }
    }

    fun onQueryChange(q: String) {
        _ui.update { it.copy(query = q) }
        debounceJob?.cancel()
        contentHits = emptyList()
        if (q.trim().length < 2) {
            nameHits = emptyList()
            _ui.update { it.copy(liveResults = emptyList(), storageSearching = false) }
            return
        }
        debounceJob = viewModelScope.launch {
            delay(250) // debounce typing
            _ui.update { it.copy(storageSearching = true) }
            val t0 = System.currentTimeMillis()
            val entries = StorageSnapshot.awaitReady()
            nameHits = when (_ui.value.scope) {
                SearchScope.CONTENT -> emptyList()
                else -> StorageSnapshot.searchNames(q).map { it.toResult() }
            }
            _ui.update {
                it.copy(
                    storageSearching = false,
                    liveResults = nameHits,
                    tookMs = System.currentTimeMillis() - t0
                )
            }
        }
    }

    fun setScope(scope: SearchScope) {
        _ui.update { it.copy(scope = scope) }
    }

    fun setCategory(category: FileCategory?) {
        _ui.update { it.copy(category = category) }
    }

    fun setOcr(enabled: Boolean) {
        viewModelScope.launch { container.settings.setOcrEnabled(enabled) }
    }

    fun useSuggestion(s: String) {
        _ui.update { it.copy(query = s) }
        submit()
    }

    /** Search button: instant name hits + full content/OCR search merged in. */
    fun submit() {
        val q = _ui.value.query.trim()
        if (q.isBlank()) return
        val scope = _ui.value.scope
        val withOcr = _ui.value.ocrEnabled
        contentJob?.cancel()
        debounceJob?.cancel()
        viewModelScope.launch {
            val t0 = System.currentTimeMillis()
            _ui.update { it.copy(searching = true, storageSearching = true, contentSearching = false, error = null) }
            runCatching {
                // 1) Name hits — instant from the snapshot.
                val entries = StorageSnapshot.awaitReady()
                nameHits = if (scope != SearchScope.CONTENT) {
                    StorageSnapshot.searchNames(q).map { it.toResult() }
                } else emptyList()
                contentHits = emptyList()
                _ui.update {
                    it.copy(storageSearching = false, contentSearching = scope != SearchScope.FILE_NAME, liveResults = nameHits)
                }

                // 2) Content + OCR — on demand, results merged as they finish.
                if (scope != SearchScope.FILE_NAME) {
                    val hits = container.liveSearch.searchContent(q, withOcr)
                    contentHits = hits.map { ch ->
                        val existing = nameHits.firstOrNull { it.path == ch.path }
                        if (existing != null && existing.score >= ch.score) existing else ch.toResult()
                    }
                }
                val merged = LinkedHashMap<String, SearchResult>()
                for (r in nameHits + contentHits) {
                    val prev = merged[r.path]
                    if (prev == null || r.score > prev.score) merged[r.path] = r
                }
                container.settings.addRecentQuery(q)
                _ui.update {
                    it.copy(
                        searching = false,
                        contentSearching = false,
                        liveResults = merged.values.sortedByDescending { it.score },
                        tookMs = System.currentTimeMillis() - t0
                    )
                }
            }.onFailure { e ->
                _ui.update {
                    it.copy(
                        searching = false,
                        storageSearching = false,
                        contentSearching = false,
                        error = e.message ?: "Search failed"
                    )
                }
            }
        }
    }

    private fun SnapEntry.toResult(): SearchResult {
        val file = File(path)
        val ext = name.substringAfterLast('.', "")
        return SearchResult(
            fileId = path.hashCode().toLong(),
            name = name,
            extension = ext,
            mimeType = mimeType,
            size = size,
            dateModified = dateModified,
            snippet = "",
            score = 1.0,
            path = path,
            parentPath = file.parent ?: "",
            category = category,
            uri = android.net.Uri.fromFile(file).toString()
        )
    }

    private fun com.finder.smartfiles.search.LiveHit.toResult(): SearchResult {
        val file = File(path)
        val ext = name.substringAfterLast('.', "")
        return SearchResult(
            fileId = path.hashCode().toLong(),
            name = name,
            extension = ext,
            mimeType = mimeType,
            size = size,
            dateModified = dateModified,
            snippet = snippet,
            score = score,
            path = path,
            parentPath = file.parent ?: "",
            category = FileClassifier.classify(name, mimeType, ext),
            uri = uri
        )
    }
}
