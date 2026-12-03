package com.finder.smartfiles.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.finder.smartfiles.FinderApp
import com.finder.smartfiles.R
import com.finder.smartfiles.core.util.Format
import com.finder.smartfiles.data.model.FileCategory
import com.finder.smartfiles.data.model.SearchResult
import com.finder.smartfiles.data.model.SearchScope
import com.finder.smartfiles.ui.components.*
import com.finder.smartfiles.ui.components.Ui

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(onOpenFolder: (String) -> Unit = {}, onOpenImage: (String) -> Unit = {}) {
    val context = LocalContext.current
    val app = context.applicationContext as FinderApp
    val vm: SearchViewModel = viewModel(factory = viewModelFactory {
        initializer { SearchViewModel(app.container) }
    })
    val state by vm.ui.collectAsState()

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // ---- Title ----
        Text(
            stringResource(R.string.nav_search),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
        )

        // ---- Search field (white pill) ----
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = 3.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        ) {
            OutlinedTextField(
                value = state.query,
                onValueChange = vm::onQueryChange,
                placeholder = { Text(stringResource(R.string.search_placeholder)) },
                leadingIcon = {
                    Icon(Icons.Filled.Search, null, tint = Ui.violet)
                },
                trailingIcon = {
                    if (state.query.isNotEmpty()) {
                        IconButton(onClick = { vm.onQueryChange("") }) {
                            Icon(Icons.Filled.Clear, stringResource(R.string.action_clear))
                        }
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { vm.submit() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = androidx.compose.ui.graphics.Color.Transparent,
                    unfocusedBorderColor = androidx.compose.ui.graphics.Color.Transparent
                ),
                modifier = Modifier.fillMaxWidth()
            )
        }

        // ---- Suggestions ----
        if (state.suggestions.isNotEmpty() && state.query.isNotBlank()) {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                Column(Modifier.padding(6.dp)) {
                    state.suggestions.take(6).forEach { s ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Icon(
                                Icons.Filled.History, null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            TextButton(
                                onClick = { vm.useSuggestion(s) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(s, Modifier.fillMaxWidth(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }

        // ---- Scope chips: segmented pills (theme-selector style) ----
        val scopeOptions = listOf(SearchScope.ALL, SearchScope.FILE_NAME, SearchScope.CONTENT)
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Ui.lavender)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                scopeOptions.forEach { option ->
                    val active = state.scope == option
                    Box(
                        Modifier
                            .weight(1f)
                            .height(38.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(if (active) Ui.violet else Color.Transparent)
                            .clickable {
                                vm.setScope(option)
                                vm.submit()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            stringResource(
                                when (option) {
                                    SearchScope.ALL -> R.string.chip_all
                                    SearchScope.FILE_NAME -> R.string.chip_file_name
                                    SearchScope.CONTENT -> R.string.chip_content
                                }
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (active) Color.White else Ui.gray,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        // ---- OCR + search button ----
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = state.ocrEnabled,
                onClick = { vm.setOcr(!state.ocrEnabled) },
                shape = RoundedCornerShape(50),
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = Ui.amber,
                    selectedLabelColor = androidx.compose.ui.graphics.Color.White
                ),
                label = { Text(stringResource(R.string.search_ocr_chip)) }
            )
            Spacer(Modifier.weight(1f))
            GradientButton(text = stringResource(R.string.action_search), onClick = { vm.submit() }, enabled = !state.searching)
        }

        // ---- Category filter (same look as search field) ----
        var categoryExpanded by remember { mutableStateOf(false) }
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = Color.White,
            shadowElevation = 4.dp
        ) {
            ExposedDropdownMenuBox(
                expanded = categoryExpanded,
                onExpandedChange = { categoryExpanded = it }
            ) {
                OutlinedTextField(
                    value = state.category?.let { stringResource(categoryLabel(it)) }
                        ?: stringResource(R.string.search_category_all),
                    onValueChange = {},
                    readOnly = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .menuAnchor(MenuAnchorType.PrimaryNotEditable),
                    textStyle = MaterialTheme.typography.bodyMedium,
                    shape = RoundedCornerShape(18.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent
                    ),
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = categoryExpanded) },
                    leadingIcon = {
                        Icon(
                            Icons.Filled.FilterList, contentDescription = null,
                            tint = Ui.gray, modifier = Modifier.size(18.dp)
                        )
                    }
                )
                ExposedDropdownMenu(
                    expanded = categoryExpanded,
                    onDismissRequest = { categoryExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.search_category_all)) },
                        onClick = { vm.setCategory(null); categoryExpanded = false }
                    )
                    enumValues<FileCategory>().forEach { cat ->
                        DropdownMenuItem(
                            text = { Text(stringResource(categoryLabel(cat))) },
                            onClick = { vm.setCategory(cat); categoryExpanded = false }
                        )
                    }
                }
            }
        }

        // ---- Live progress ----
        if (state.storageSearching || state.contentSearching) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Ui.violet)
                Spacer(Modifier.width(8.dp))
                Text(
                    if (state.contentSearching) stringResource(R.string.searching_content)
                    else stringResource(R.string.searching_storage),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // ---- Results ----
        val results = state.displayResults
        when {
            state.searching && results.isEmpty() -> {
                Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Ui.violet)
                }
            }
            state.liveResults.isEmpty() && !state.searching ->
                ModernEmpty(stringResource(R.string.search_hint))
            results.isEmpty() -> ModernEmpty(stringResource(R.string.search_no_results))
            else -> {
                Text(
                    stringResource(R.string.search_result_stats, results.size, state.tookMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
                )
                LazyColumn(Modifier.weight(1f)) {
                    items(results, key = { it.path }) { result ->
                        ModernResultCard(
                            result = result,
                            onOpen = {
                                if (result.mimeType.startsWith("image/")) onOpenImage(result.path)
                                else openFile(context, result.uri, result.mimeType)
                            },
                            onOpenFolder = { onOpenFolder(result.path) }
                        )
                    }
                    item { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }
}

@Composable
private fun ModernEmpty(text: String) {
    Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
        Card(
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = Ui.lavender)
        ) {
            Text(
                text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 28.dp, vertical = 22.dp)
            )
        }
    }
}

@Composable
private fun ModernResultCard(
    result: SearchResult,
    onOpen: () -> Unit,
    onOpenFolder: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 5.dp)
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TintIconBox(mimeIcon(result.mimeType), mimeColor(result.mimeType))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        result.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        "${Format.size(result.size)} · ${Format.date(result.dateModified)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (result.snippet.isNotBlank()) {
                Text(
                    result.snippet,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .background(Ui.lavender, RoundedCornerShape(12.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
            Text(
                result.path,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp)
            )
            Row(
                Modifier.padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                GradientButton(
                    text = stringResource(R.string.action_open),
                    onClick = onOpen
                )
                OutlinedButton(onClick = onOpenFolder, shape = RoundedCornerShape(50)) {
                    Text(stringResource(R.string.explorer_open_folder))
                }
            }
        }
    }
}
