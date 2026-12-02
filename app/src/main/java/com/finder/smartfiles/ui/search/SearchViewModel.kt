package com.finder.smartfiles.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.finder.smartfiles.core.util.FileClassifier
import com.finder.smartfiles.data.AppContainer
import com.finder.smartfiles.data.model.FileCategory
import com.finder.smartfiles.data.model.SearchRequest
import com.finder.smartfiles.data.model.SearchResponse
import com.finder.smartfiles.data.model.SearchResult
import com.finder.smartfiles.data.model.SearchScope
import com.finder.smartfiles.search.LiveHit
import com.finder.smartfiles.search.LiveSearch
import com.finder.smartfiles.search.SearchEngine
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

data class SearchUiState(
    val query: String = "",
    val scope: SearchScope = SearchScope.ALL,
    val category: FileCategory? = null,
    val response: SearchResponse? = null,
    val suggestions: List<String> = emptyList(),
    val searching: Boolean = false,
    val loadedPages: Int = 1,
    val liveResults: List<SearchResult> = emptyList(),
    val storageSearching: Boolean = false,
    val contentSearching: Boolean = false,
    val ocrEnabled: Boolean = false
) {
    /** Merged, de-duplicated display list: live storage hits + index hits. */
    val displayResults: List<SearchResult>
        get() {
            val byPath = LinkedHashMap<String, SearchResult>()
            for (r in liveResults) byPath.putIfAbsent(r.path, r)
            for (r in response?.results.orEmpty()) {
                val existing = byPath[r.path]
                if (existing == null) byPath[r.path] = r
                else if (r.snippet.isNotBlank() && existing.snippet.isBlank()) {
                    byPath[r.path] = existing.copy(snippet = r.snippet, score = maxOf(existing.score, r.score))
                }
            }
            return byPath.values.sortedByDescending { it.score }
        }
}

@OptIn(FlowPreview::class)
class SearchViewModel(container: AppContainer) : ViewModel() {

    private val engine: SearchEngine = container.searchEngine
    private val liveSearch = container.liveSearch

    private val _ui = MutableStateFlow(SearchUiState())
    val ui: StateFlow<SearchUiState> = _ui.asStateFlow()

    init {
        viewModelScope.launch {
            _ui.map { it.query }
                .debounce(250)
                .distinctUntilChanged()
                .collectLatest { q ->
                    val s = if (q.length >= 2) engine.suggest(q) else emptyList()
                    _ui.update { it.copy(suggestions = s) }
                }
        }
    }

    fun onQueryChange(q: String) {
        _ui.update { it.copy(query = q) }
    }

    fun setScope(scope: SearchScope) {
        _ui.update { it.copy(scope = scope) }
        if (_ui.value.query.isNotBlank()) submit()
    }

    fun setCategory(category: FileCategory?) {
        _ui.update { it.copy(category = category) }
        if (_ui.value.query.isNotBlank()) submit()
    }

    fun setOcr(enabled: Boolean) {
        _ui.update { it.copy(ocrEnabled = enabled) }
        if (_ui.value.query.isNotBlank()) submit()
    }

    /**
     * Direct storage search first (instant, no index), then the local index
     * (full-text/semantic snippets), then optional on-the-fly content + OCR.
     */
    fun submit() {
        val current = _ui.value
        if (current.query.isBlank()) return
        viewModelScope.launch {
            _ui.update {
                it.copy(
                    searching = true, storageSearching = true, contentSearching = false,
                    suggestions = emptyList(), liveResults = emptyList(), response = null, loadedPages = 1
                )
            }
            engine.recordQuery(current.query)

            // ---- 1) DIRECT storage name search (MediaStore + live walk) ----
            val liveHits = runCatching {
                liveSearch.searchByName(current.query)
            }.getOrDefault(emptyList())
            _ui.update {
                it.copy(
                    liveResults = liveHits.map { hit -> hit.toResult() }.filterByCategory(current.category),
                    storageSearching = false
                )
            }

            // ---- 2) Local index (full-text + fuzzy + semantic snippets) ----
            val response = runCatching {
                engine.search(
                    SearchRequest(
                        query = current.query,
                        scope = current.scope,
                        category = current.category,
                        limit = SearchViewModel.PAGE_SIZE,
                        offset = 0
                    )
                )
            }.getOrNull()

            // ---- 3) On-the-fly content search straight from storage (+ OCR) ----
            var liveContent: List<SearchResult> = emptyList()
            if (current.scope != SearchScope.FILE_NAME) {
                _ui.update { it.copy(contentSearching = true) }
                liveContent = runCatching {
                    liveSearch.searchContent(current.query, withOcr = current.ocrEnabled)
                }.getOrDefault(emptyList()).map { it.toResult() }.filterByCategory(current.category)
            }

            _ui.update {
                it.copy(
                    response = response,
                    liveResults = it.liveResults + liveContent,
                    searching = false,
                    contentSearching = false
                )
            }
        }
    }

    /** Pagination for the index layer only. */
    fun loadMore() {
        val current = _ui.value
        val response = current.response ?: return
        if (response.results.size >= response.totalMatched) return
        viewModelScope.launch {
            _ui.update { it.copy(searching = true) }
            val next = runCatching {
                engine.search(
                    SearchRequest(
                        query = current.query,
                        scope = current.scope,
                        category = current.category,
                        limit = PAGE_SIZE,
                        offset = current.loadedPages * PAGE_SIZE
                    )
                )
            }.getOrNull()
            _ui.update {
                it.copy(
                    response = if (next != null) response.copy(results = response.results + next.results) else response,
                    searching = false,
                    loadedPages = it.loadedPages + 1
                )
            }
        }
    }

    fun useSuggestion(s: String) {
        _ui.update { it.copy(query = s, suggestions = emptyList()) }
        submit()
    }

    private fun LiveHit.toResult(): SearchResult = SearchResult(
        fileId = path.hashCode().toLong(),
        name = name,
        extension = name.substringAfterLast('.', ""),
        mimeType = mimeType,
        size = size,
        dateModified = dateModified,
        snippet = snippet,
        score = score,
        path = path,
        parentPath = java.io.File(path).parent ?: "",
        category = runCatching {
            FileClassifier.classify(name, mimeType, name.substringAfterLast('.', ""))
        }.getOrDefault(FileCategory.OTHER),
        uri = uri
    )

    private fun List<SearchResult>.filterByCategory(category: FileCategory?): List<SearchResult> =
        if (category == null) this else filter { it.category == category }

    companion object {
        const val PAGE_SIZE = 50
    }
}
