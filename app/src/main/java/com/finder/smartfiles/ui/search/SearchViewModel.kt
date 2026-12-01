package com.finder.smartfiles.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.finder.smartfiles.data.AppContainer
import com.finder.smartfiles.data.model.FileCategory
import com.finder.smartfiles.data.model.SearchRequest
import com.finder.smartfiles.data.model.SearchResponse
import com.finder.smartfiles.data.model.SearchScope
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
    val loadedPages: Int = 1
)

@OptIn(FlowPreview::class)
class SearchViewModel(container: AppContainer) : ViewModel() {

    private val engine: SearchEngine = container.searchEngine

    private val _ui = MutableStateFlow(SearchUiState())
    val ui: StateFlow<SearchUiState> = _ui.asStateFlow()

    init {
        // Live suggestions with debounce.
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

    fun submit() {
        val current = _ui.value
        if (current.query.isBlank()) return
        viewModelScope.launch {
            _ui.update { it.copy(searching = true, suggestions = emptyList()) }
            engine.recordQuery(current.query)
            val response = engine.search(
                SearchRequest(
                    query = current.query,
                    scope = current.scope,
                    category = current.category,
                    limit = PAGE_SIZE,
                    offset = 0
                )
            )
            _ui.update {
                it.copy(response = response, searching = false, loadedPages = 1)
            }
        }
    }

    /** Pagination: append the next page of the same query. */
    fun loadMore() {
        val current = _ui.value
        val response = current.response ?: return
        if (response.results.size >= response.totalMatched) return
        viewModelScope.launch {
            _ui.update { it.copy(searching = true) }
            val next = engine.search(
                SearchRequest(
                    query = current.query,
                    scope = current.scope,
                    category = current.category,
                    limit = PAGE_SIZE,
                    offset = current.loadedPages * PAGE_SIZE
                )
            )
            _ui.update {
                it.copy(
                    response = response.copy(
                        results = response.results + next.results
                    ),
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

    companion object {
        const val PAGE_SIZE = 50
    }
}
