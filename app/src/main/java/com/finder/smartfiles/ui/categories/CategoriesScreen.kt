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

/** Category browsing straight from MediaStore — no app-side index. */
class CategoriesViewModel(app: Application) : AndroidViewModel(app) {

    private val _ui = MutableStateFlow(CategoriesUiState())
    val ui: StateFlow<CategoriesUiState> = _ui

    init {
        refresh()
    }

    private fun selectionFor(category: FileCategory): String = when (category) {
        FileCategory.IMAGE -> "mime_type LIKE 'image/%'"
        FileCategory.VIDEO -> "mime_type LIKE 'video/%'"
        FileCategory.AUDIO -> "mime_type LIKE 'audio/%'"
        FileCategory.PDF -> "mime_type = 'application/pdf'"
        FileCategory.WORD -> "mime_type LIKE '%wordprocessingml%' OR mime_type = 'application/msword'"
        FileCategory.EXCEL -> "mime_type LIKE '%spreadsheetml%' OR mime_type = 'application/vnd.ms-excel'"
        FileCategory.POWERPOINT -> "mime_type LIKE '%presentationml%' OR mime_type = 'application/vnd.ms-powerpoint'"
        FileCategory.TEXT -> "mime_type LIKE 'text/%'"
        FileCategory.ARCHIVE -> "mime_type LIKE '%zip%' OR mime_type LIKE '%rar%' OR mime_type LIKE '%compressed%'"
        FileCategory.APK -> "mime_type = 'application/vnd.android.package-archive'"
        else -> "mime_type NOT LIKE 'image/%' AND mime_type NOT LIKE 'video/%' AND mime_type NOT LIKE 'audio/%' " +
            "AND mime_type NOT LIKE 'text/%' AND mime_type NOT LIKE '%word%' AND mime_type NOT LIKE '%sheet%' " +
            "AND mime_type NOT LIKE '%excel%' AND mime_type NOT LIKE '%presentation%' AND mime_type NOT LIKE '%powerpoint%' " +
            "AND mime_type NOT LIKE '%zip%' AND mime_type NOT LIKE '%rar%' AND mime_type NOT LIKE '%compressed%' " +
            "AND mime_type NOT LIKE '%pdf%' AND mime_type NOT LIKE '%apk%'"
    }

    fun refresh() {
        viewModelScope.launch(Dispatchers.IO) {
            val buckets = listOf(
                FileCategory.IMAGE, FileCategory.VIDEO, FileCategory.AUDIO, FileCategory.PDF,
                FileCategory.WORD, FileCategory.EXCEL, FileCategory.POWERPOINT,
                FileCategory.TEXT, FileCategory.ARCHIVE, FileCategory.APK
            )
            val counts = buckets.map { cat ->
                val (c, size) = queryAgg(selectionFor(cat))
                CategoryCount(cat.name, c, size)
            }
            val other = queryAgg(selectionFor(FileCategory.OTHER))
            _ui.value = _ui.value.copy(
                counts = counts + CategoryCount(FileCategory.OTHER.name, other.first, other.second)
            )
        }
    }

    private fun queryAgg(selection: String): Pair<Int, Long> = runCatching {
        var count = 0
        var size = 0L
        getApplication<Application>().contentResolver.query(
            MediaStore.Files.getContentUri("external"),
            arrayOf(MediaStore.Files.FileColumns.SIZE),
            selection, null, null
        )?.use { c ->
            val sizeCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
            while (c.moveToNext()) {
                count++
                size += c.getLong(sizeCol)
            }
        }
        Pair(count, size)
    }.getOrDefault(Pair(0, 0L))

    fun clearSelection() {
        _ui.value = _ui.value.copy(selected = null, files = emptyList())
        refresh()
    }

    fun select(category: FileCategory) {
        viewModelScope.launch(Dispatchers.IO) {
            val files = queryFiles(category)
            _ui.value = _ui.value.copy(selected = category, files = files)
        }
    }

    private fun queryFiles(category: FileCategory): List<FileItem> = runCatching {
        val out = ArrayList<FileItem>()
        getApplication<Application>().contentResolver.query(
            MediaStore.Files.getContentUri("external"),
            arrayOf(
                MediaStore.Files.FileColumns._ID,
                MediaStore.Files.FileColumns.DATA,
                MediaStore.Files.FileColumns.DISPLAY_NAME,
                MediaStore.Files.FileColumns.SIZE,
                MediaStore.Files.FileColumns.DATE_MODIFIED,
                MediaStore.Files.FileColumns.MIME_TYPE
            ),
            selectionFor(category), null,
            MediaStore.Files.FileColumns.DATE_MODIFIED + " DESC LIMIT 500"
        )?.use { c ->
            val idCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
            val dataCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATA)
            val nameCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
            val sizeCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
            val dateCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_MODIFIED)
            val mimeCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MIME_TYPE)
            while (c.moveToNext()) {
                val path = c.getString(dataCol) ?: continue
                out += FileItem(
                    id = c.getLong(idCol),
                    path = path,
                    uri = android.content.ContentUris.withAppendedId(
                        MediaStore.Files.getContentUri("external"), c.getLong(idCol)
                    ).toString(),
                    name = c.getString(nameCol) ?: path.substringAfterLast('/'),
                    size = c.getLong(sizeCol),
                    dateModified = c.getLong(dateCol) * 1000,
                    mimeType = c.getString(mimeCol) ?: "application/octet-stream"
                )
            }
        }
        out
    }.getOrDefault(emptyList())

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
