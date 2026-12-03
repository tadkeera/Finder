package com.finder.smartfiles.ui.categories

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.finder.smartfiles.FinderApp
import com.finder.smartfiles.R
import com.finder.smartfiles.core.util.FileOps
import com.finder.smartfiles.core.util.Format
import com.finder.smartfiles.data.AppContainer
import com.finder.smartfiles.data.db.CategoryCount
import com.finder.smartfiles.data.db.FileEntity
import com.finder.smartfiles.data.model.FileCategory
import com.finder.smartfiles.ui.components.SectionHeader
import com.finder.smartfiles.ui.components.categoryLabel
import com.finder.smartfiles.ui.components.openFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class CategoriesUiState(
    val counts: List<CategoryCount> = emptyList(),
    val selected: FileCategory? = null,
    val files: List<FileEntity> = emptyList()
)

class CategoriesViewModel(private val container: AppContainer) : ViewModel() {
    private val db = container.database
    private val _ui = MutableStateFlow(CategoriesUiState())
    val ui: StateFlow<CategoriesUiState> = _ui

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _ui.value = _ui.value.copy(counts = db.fileDao().categoryCounts())
            _ui.value.selected?.let { select(it) }
        }
    }

    fun select(category: FileCategory) {
        viewModelScope.launch {
            val files = db.fileDao().byCategory(category.name, limit = 1000)
            _ui.value = _ui.value.copy(selected = category, files = files)
        }
    }

    /** Move to recycle bin (with UI confirmation) + refresh the list. */
    fun delete(context: android.content.Context, file: FileEntity) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { runCatching { com.finder.smartfiles.core.util.Trash.moveToTrash(context, File(file.path)) } }
            refresh()
        }
    }
}

@Composable
fun CategoriesScreen(
    initialCategory: String? = null,
    onOpenFolder: (String) -> Unit = {},
    onOpenImage: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val app = context.applicationContext as FinderApp
    val vm: CategoriesViewModel = viewModel(factory = viewModelFactory {
        initializer { CategoriesViewModel(app.container) }
    })
    LaunchedEffect(initialCategory) {
        if (!initialCategory.isNullOrBlank()) {
            runCatching {
                vm.select(com.finder.smartfiles.data.model.FileCategory.valueOf(initialCategory))
            }
        }
    }
    val state by vm.ui.collectAsState()
    var filter by remember { mutableStateOf("") }
    var menuFor by remember { mutableStateOf<FileEntity?>(null) }
    var deleteFor by remember { mutableStateOf<FileEntity?>(null) }

    // Delete confirmation — never automatic.
    deleteFor?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteFor = null },
            title = { Text(stringResource(R.string.explorer_delete)) },
            text = { Text(stringResource(R.string.explorer_delete_confirm, target.name)) },
            confirmButton = {
                TextButton(onClick = { vm.delete(context, target); deleteFor = null }) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteFor = null }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            SectionHeader(stringResource(R.string.categories_title))
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.heightIn(max = 420.dp),
                userScrollEnabled = false
            ) {
                items(state.counts) { cat ->
                    val category = runCatching { FileCategory.valueOf(cat.category) }
                        .getOrDefault(FileCategory.OTHER)
                    Card(
                        modifier = Modifier
                            .padding(5.dp)
                            .clickable { vm.select(category) },
                        colors = CardDefaults.cardColors(
                            containerColor = if (state.selected == category)
                                MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceVariant
                        )
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text(
                                stringResource(categoryLabel(category)),
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                "${cat.count} · ${Format.size(cat.totalSize)}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }
        }

        state.selected?.let { selected ->
            item {
                SectionHeader(stringResource(categoryLabel(selected)))
                // Search / filter within the category
                OutlinedTextField(
                    value = filter,
                    onValueChange = { filter = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    placeholder = { Text(stringResource(R.string.categories_search_hint)) },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    singleLine = true
                )
            }

            val filtered = if (filter.isBlank()) state.files
            else state.files.filter { it.name.contains(filter, ignoreCase = true) }

            items(filtered, key = { it.id }) { file ->
                ListItem(
                    headlineContent = { Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = {
                        Text("${Format.size(file.size)} · ${Format.date(file.dateModified)}", maxLines = 1)
                    },
                    trailingContent = {
                        IconButton(onClick = { menuFor = file }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.explorer_actions))
                        }
                    },
                    modifier = Modifier.clickable {
                        if (file.mimeType.startsWith("image/")) onOpenImage(file.path)
                        else openFile(context, file.uri, file.mimeType)
                    }
                )
                HorizontalDivider()
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }

    // Per-file actions
    menuFor?.let { target ->
        AlertDialog(
            onDismissRequest = { menuFor = null },
            title = { Text(target.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = {
                Column {
                    TextButton(onClick = {
                        menuFor = null
                        if (target.mimeType.startsWith("image/")) onOpenImage(target.path)
                        else openFile(context, target.uri, target.mimeType)
                    }) {
                        Text(stringResource(R.string.action_open))
                    }
                    TextButton(onClick = { menuFor = null; onOpenFolder(target.path) }) {
                        Text(stringResource(R.string.explorer_open_folder))
                    }
                    TextButton(onClick = { deleteFor = target; menuFor = null }) {
                        Text(stringResource(R.string.explorer_delete), color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { menuFor = null }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }
}
