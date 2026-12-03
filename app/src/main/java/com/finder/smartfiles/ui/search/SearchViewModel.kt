package com.finder.smartfiles.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.finder.smartfiles.core.util.FileClassifier
import com.finder.smartfiles.data.AppContainer
import com.finder.smartfiles.data.model.FileCategory
import com.finder.smartfiles.data.model.SearchResult
import com.finder.smartfiles.data.model.SearchScope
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
 * Pure LIVE search — file names + on-the-fly content extraction + OCR.
 * No index, no database, no background work.
 */
class SearchViewModel(private val container: AppContainer) : ViewModel() {

    private val _ui = MutableStateFlow(SearchUiState())
    val ui: StateFlow<SearchUiState> = _ui.asStateFlow()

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

    fun submit() {
        val q = _ui.value.query.trim()
        if (q.isBlank()) return
        val scope = _ui.value.scope
        val withOcr = _ui.value.ocrEnabled
        viewModelScope.launch {
            val t0 = System.currentTimeMillis()
            _ui.update {
                it.copy(
                    searching = true,
                    storageSearching = scope != SearchScope.CONTENT,
                    contentSearching = false,
                    error = null
                )
            }
            runCatching {
                val nameHits =
                    if (scope != SearchScope.CONTENT) container.liveSearch.searchByName(q)
                    else emptyList()
                _ui.update {
                    it.copy(storageSearching = false, contentSearching = scope != SearchScope.FILE_NAME)
                }
                val contentHits =
                    if (scope != SearchScope.FILE_NAME) container.liveSearch.searchContent(q, withOcr)
                    else emptyList()

                val merged = LinkedHashMap<String, SearchResult>()
                for (hit in nameHits + contentHits) {
                    val existing = merged[hit.path]
                    if (existing == null || hit.score > existing.score) {
                        merged[hit.path] = hit.toResult()
                    }
                }
                val results = merged.values.sortedByDescending { it.score }
                container.settings.addRecentQuery(q)
                _ui.update {
                    it.copy(
                        searching = false,
                        contentSearching = false,
                        liveResults = results,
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
