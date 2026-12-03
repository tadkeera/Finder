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
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material.icons.filled.*
import com.finder.smartfiles.ui.components.GradientButton
import com.finder.smartfiles.ui.components.ModernSectionHeader
import com.finder.smartfiles.ui.components.TintIconBox
import com.finder.smartfiles.ui.components.catColor
import com.finder.smartfiles.ui.components.catIcon
import com.finder.smartfiles.ui.components.mimeColor
import com.finder.smartfiles.ui.components.mimeIcon
import com.finder.smartfiles.ui.components.Ui
import android.app.Application
import android.provider.MediaStore
import androidx.lifecycle.AndroidViewModel
import com.finder.smartfiles.FinderApp
import com.finder.smartfiles.R
import com.finder.smartfiles.core.util.FileOps
import com.finder.smartfiles.core.util.Format
import com.finder.smartfiles.core.util.FileClassifier
import com.finder.smartfiles.core.util.StorageAccess
import com.finder.smartfiles.data.model.CategoryCount
import com.finder.smartfiles.data.model.FileItem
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
    val files: List<FileItem> = emptyList()
)

/** Category browsing via DIRECT filesystem walk — file-manager style, no MediaStore. */
class CategoriesViewModel(app: Application) : AndroidViewModel(app) {

    private val _ui = MutableStateFlow(CategoriesUiState())
    val ui: StateFlow<CategoriesUiState> = _ui

    init {
        refresh()
    }

    private fun classify(f: File): FileCategory = FileClassifier.classify(
        f.name, StorageAccess.guessMime(f.name), f.name.substringAfterLast('.', "")
    )

    fun refresh() {
        viewModelScope.launch(Dispatchers.IO) {
            val countMap = HashMap<FileCategory, Pair<Int, Long>>()
            runCatching {
                StorageAccess.walkStorage { f ->
                    val cat = classify(f)
                    val cur = countMap[cat] ?: Pair(0, 0L)
                    countMap[cat] = Pair(cur.first + 1, cur.second + f.length())
                }
            }
            _ui.value = _ui.value.copy(
                counts = FileCategory.entries.map { cat ->
                    val (c, sz) = countMap[cat] ?: Pair(0, 0L)
                    CategoryCount(cat.name, c, sz)
                }
            )
        }
    }

    fun clearSelection() {
        _ui.value = _ui.value.copy(selected = null, files = emptyList())
        refresh()
    }

    fun select(category: FileCategory) {
        viewModelScope.launch(Dispatchers.IO) {
            val files = ArrayList<FileItem>()
            runCatching {
                StorageAccess.walkStorage { f ->
                    if (classify(f) == category) files.add(StorageAccess.toItem(f))
                }
            }
            _ui.value = _ui.value.copy(
                selected = category,
                files = files.sortedByDescending { it.dateModified }.take(500)
            )
        }
    }

    /** Permanent delete from phone storage + MediaStore cleanup. */
    fun delete(context: android.content.Context, file: FileItem) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching {
                    FileOps.delete(File(file.path))
                    StorageAccess.notifyStorageChange(context, arrayOf(file.path))
                }
            }
            _ui.value.selected?.let { select(it) }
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
        initializer { CategoriesViewModel(app) }
    })
    val state by vm.ui.collectAsState()
    var filter by remember { mutableStateOf("") }
    var menuFor by remember { mutableStateOf<FileItem?>(null) }
    var deleteFor by remember { mutableStateOf<FileItem?>(null) }

    LaunchedEffect(initialCategory) {
        if (!initialCategory.isNullOrBlank()) {
            runCatching {
                vm.select(com.finder.smartfiles.data.model.FileCategory.valueOf(initialCategory))
            }
        }
    }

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

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // ---- Header ----
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (state.selected != null) {
                Box(
                    Modifier
                        .size(40.dp)
                        .background(Ui.lavender, RoundedCornerShape(13.dp))
                        .clickable { vm.clearSelection(); filter = "" },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                }
                Spacer(Modifier.width(12.dp))
            }
            Text(
                state.selected?.let { stringResource(categoryLabel(it)) }
                    ?: stringResource(R.string.categories_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
        }

        if (state.selected == null) {
            // ---- Category tiles (modern) ----
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
            ) {
                items(state.counts) { cat ->
                    val category = runCatching { FileCategory.valueOf(cat.category) }
                        .getOrDefault(FileCategory.OTHER)
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                        modifier = Modifier
                            .padding(6.dp)
                            .fillMaxWidth()
                            .clickable { vm.select(category) }
                    ) {
                        Column(
                            Modifier.padding(14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            TintIconBox(catIcon(category), catColor(category), size = 44.dp)
                            Spacer(Modifier.height(8.dp))
                            Text(
                                stringResource(categoryLabel(category)),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                            Text(
                                "${cat.count} · ${Format.size(cat.totalSize)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        } else {
            // ---- Filter field ----
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 2.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                OutlinedTextField(
                    value = filter,
                    onValueChange = { filter = it },
                    placeholder = { Text(stringResource(R.string.categories_search_hint)) },
                    leadingIcon = { Icon(Icons.Filled.Search, null, tint = Ui.violet) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            val filtered = if (filter.isBlank()) state.files
            else state.files.filter { it.name.contains(filter, ignoreCase = true) }

            if (filtered.isEmpty()) {
                Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
                    Text(
                        stringResource(R.string.explorer_empty_folder),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            LazyColumn(Modifier.weight(1f)) {
                items(filtered, key = { it.path }) { file ->
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .clickable {
                                if (file.mimeType.startsWith("image/")) onOpenImage(file.path)
                                else openFile(context, file.uri, file.mimeType)
                            }
                    ) {
                        Row(
                            Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TintIconBox(mimeIcon(file.mimeType), mimeColor(file.mimeType))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    file.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "${Format.size(file.size)} · ${Format.date(file.dateModified)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { menuFor = file }) {
                                Icon(Icons.Filled.MoreVert, stringResource(R.string.explorer_actions))
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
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
