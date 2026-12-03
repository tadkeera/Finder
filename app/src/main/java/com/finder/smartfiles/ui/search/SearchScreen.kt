package com.finder.smartfiles.ui.search

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.finder.smartfiles.FinderApp
import com.finder.smartfiles.R
import com.finder.smartfiles.data.model.FileCategory
import com.finder.smartfiles.data.model.SearchScope
import com.finder.smartfiles.ui.components.EmptyState
import com.finder.smartfiles.ui.components.SearchResultCard
import com.finder.smartfiles.ui.components.categoryLabel
import com.finder.smartfiles.ui.components.openFile

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(onOpenFolder: (String) -> Unit = {}, onOpenImage: (String) -> Unit = {}) {
    val context = LocalContext.current
    val app = context.applicationContext as FinderApp
    val vm: SearchViewModel = viewModel(factory = viewModelFactory {
        initializer { SearchViewModel(app.container) }
    })
    val state by vm.ui.collectAsState()

    Column(Modifier.fillMaxSize()) {
        // ---- Search bar ----
        OutlinedTextField(
            value = state.query,
            onValueChange = vm::onQueryChange,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            placeholder = { Text(stringResource(R.string.search_placeholder)) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            trailingIcon = {
                if (state.query.isNotEmpty()) {
                    IconButton(onClick = { vm.onQueryChange("") }) {
                        Icon(Icons.Filled.Clear, contentDescription = stringResource(R.string.action_clear))
                    }
                }
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { vm.submit() })
        )

        // ---- Suggestions ----
        if (state.suggestions.isNotEmpty() && state.query.isNotBlank()) {
            Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                Column {
                    state.suggestions.take(6).forEach { s ->
                        TextButton(
                            onClick = { vm.useSuggestion(s) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(s, Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }

        // ---- Scope + OCR filters ----
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SearchScope.entries.forEach { scope ->
                FilterChip(
                    selected = state.scope == scope,
                    onClick = { vm.setScope(scope) },
                    label = {
                        Text(
                            when (scope) {
                                SearchScope.ALL -> stringResource(R.string.search_scope_all)
                                SearchScope.FILE_NAME -> stringResource(R.string.search_scope_name)
                                SearchScope.CONTENT -> stringResource(R.string.search_scope_content)
                            }
                        )
                    }
                )
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = state.ocrEnabled,
                onClick = { vm.setOcr(!state.ocrEnabled) },
                label = { Text(stringResource(R.string.search_ocr_chip)) }
            )
            Spacer(Modifier.weight(1f))
            Button(onClick = { vm.submit() }, enabled = !state.searching) {
                Text(stringResource(R.string.action_search))
            }
        }

        // ---- Category filter ----
        var categoryExpanded by remember { mutableStateOf(false) }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ExposedDropdownMenuBox(
                expanded = categoryExpanded,
                onExpandedChange = { categoryExpanded = it }
            ) {
                OutlinedTextField(
                    value = state.category?.let { stringResource(categoryLabel(it)) }
                        ?: stringResource(R.string.search_all_categories),
                    onValueChange = {},
                    readOnly = true,
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = categoryExpanded) },
                    modifier = Modifier.menuAnchor()
                )
                ExposedDropdownMenu(
                    expanded = categoryExpanded,
                    onDismissRequest = { categoryExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.search_all_categories)) },
                        onClick = { vm.setCategory(null); categoryExpanded = false }
                    )
                    FileCategory.entries.forEach { cat ->
                        DropdownMenuItem(
                            text = { Text(stringResource(categoryLabel(cat))) },
                            onClick = { vm.setCategory(cat); categoryExpanded = false }
                        )
                    }
                }
            }
        }

        // ---- Live progress indicators ----
        if (state.storageSearching || state.contentSearching) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text(
                    if (state.contentSearching) stringResource(R.string.searching_content)
                    else stringResource(R.string.searching_storage),
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }

        // ---- Results (live storage + index merged) ----
        val results = state.displayResults
        when {
            state.searching && results.isEmpty() -> {
                Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            state.response == null && results.isEmpty() && !state.storageSearching ->
                EmptyState(stringResource(R.string.search_hint))
            results.isEmpty() -> EmptyState(stringResource(R.string.search_no_results))
            else -> {
                Text(
                    stringResource(R.string.search_result_stats, results.size, state.response?.tookMs ?: 0),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
                LazyColumn(Modifier.weight(1f)) {
                    items(results, key = { it.path }) { result ->
                        SearchResultCard(
                            result = result,
                            onOpen = {
                                if (result.mimeType.startsWith("image/")) onOpenImage(result.path)
                                else openFile(context, result.uri, result.mimeType)
                            },
                            onOpenFolder = { onOpenFolder(result.path) }
                        )
                    }
                    val response = state.response
                    if (response != null && response.results.size < response.totalMatched) {
                        item {
                            Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                                OutlinedButton(onClick = { vm.loadMore() }, enabled = !state.searching) {
                                    Text(stringResource(R.string.action_load_more))
                                }
                            }
                        }
                    }
                    item { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }
}
