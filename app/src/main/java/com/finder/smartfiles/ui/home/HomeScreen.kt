package com.finder.smartfiles.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.finder.smartfiles.FinderApp
import com.finder.smartfiles.MainActivity
import com.finder.smartfiles.R
import com.finder.smartfiles.core.util.Format
import com.finder.smartfiles.data.db.CategoryCount
import com.finder.smartfiles.ui.components.PermissionBanner
import com.finder.smartfiles.ui.components.openFile
import com.finder.smartfiles.ui.theme.FinderColors
import java.util.Calendar

private fun greetingRes(): Int = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
    in 5..11 -> R.string.home_greeting_morning
    in 12..17 -> R.string.home_greeting_afternoon
    else -> R.string.home_greeting_evening
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onOpenExplorer: () -> Unit,
    onOpenImage: (String) -> Unit,
    onOpenCategory: (String) -> Unit,
    onOpenTrash: () -> Unit
) {
    val context = LocalContext.current
    val app = context.applicationContext as FinderApp
    val vm: HomeViewModel = viewModel(factory = viewModelFactory {
        initializer { HomeViewModel(app) }
    })
    val state by vm.state.collectAsState()
    val progress by vm.progress.collectAsState()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // ---- Greeting header ----
        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(greetingRes()),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        stringResource(R.string.app_name),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
                IconButton(onClick = { vm.refresh() }) {
                    Icon(Icons.Filled.Refresh, stringResource(R.string.action_refresh))
                }
                FilledIconButton(
                    onClick = onOpenExplorer,
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Filled.Folder, stringResource(R.string.nav_explorer))
                }
            }
        }

        // ---- Permission banner ----
        item {
            val activity = context as? MainActivity
            var hasAccess by remember { mutableStateOf(hasStorageAccess()) }
            val lifecycleOwner = LocalLifecycleOwner.current
            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) hasAccess = hasStorageAccess()
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }
            if (!hasAccess && activity != null) {
                PermissionBanner(onGrantAllFiles = { activity.requestAllFilesAccess() })
            }
        }

        // ---- Big storage card (gradient) ----
        item {
            val used = state.usedStorage
            val total = state.totalStorage
            val pct = if (total > 0) (used * 100 / total).toInt() else 0
            Card(
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .clickable(onClick = onOpenExplorer),
                colors = CardDefaults.cardColors(containerColor = Color.Transparent)
            ) {
                Box(
                    Modifier
                        .background(
                            Brush.linearGradient(
                                listOf(FinderColors.violet, FinderColors.blue)
                            )
                        )
                        .fillMaxWidth()
                ) {
                    Column(Modifier.padding(20.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                stringResource(R.string.home_storage_card_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White,
                                modifier = Modifier.weight(1f)
                            )
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = Color.White.copy(alpha = 0.22f)
                            ) {
                                Text(
                                    stringResource(R.string.home_usage) + " $pct%",
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "${Format.size(used)} / ${Format.size(total)}",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Spacer(Modifier.height(12.dp))
                        LinearProgressIndicator(
                            progress = { if (total > 0) used.toFloat() / total else 0f },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(10.dp),
                            color = Color.White,
                            trackColor = Color.White.copy(alpha = 0.25f),
                            strokeCap = androidx.compose.ui.graphics.StrokeCap.Round
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            stringResource(R.string.home_free) + ": " + Format.size(state.freeStorage),
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.85f)
                        )
                    }
                }
            }
        }

        // ---- Category tiles ----
        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(R.string.home_categories),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { onOpenCategory("") }) {
                    Text(stringResource(R.string.home_see_all))
                }
            }
        }
        item {
            val countOf = { name: String ->
                state.categories.firstOrNull { it.category.equals(name, true) }?.count ?: 0
            }
            val tiles = listOf(
                CatTile(FileCategoryName.IMAGE, R.string.cat_image, Icons.Filled.Photo, FinderColors.violet),
                CatTile(FileCategoryName.VIDEO, R.string.cat_video, Icons.Filled.VideoLibrary, FinderColors.pink),
                CatTile(FileCategoryName.AUDIO, R.string.cat_audio, Icons.Filled.MusicNote, FinderColors.amber),
                CatTile(FileCategoryName.DOCUMENTS, R.string.home_documents, Icons.Filled.Description, FinderColors.blue),
                CatTile(FileCategoryName.ARCHIVE, R.string.cat_archive, Icons.Filled.FolderZip, FinderColors.teal),
                CatTile(FileCategoryName.APK, R.string.cat_apk, Icons.Filled.Android, Color(0xFF4CAF50))
            )
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.height(232.dp),
                contentPadding = PaddingValues(horizontal = 12.dp)
            ) {
                items(tiles) { tile ->
                    val count = when (tile.name) {
                        FileCategoryName.DOCUMENTS ->
                            countOf("PDF") + countOf("WORD") + countOf("EXCEL") + countOf("POWERPOINT") + countOf("TEXT")
                        else -> countOf(tile.name.name)
                    }
                    CategoryTile(tile, count) {
                        onOpenCategory(
                            if (tile.name == FileCategoryName.DOCUMENTS) "PDF" else tile.name.name
                        )
                    }
                }
            }
        }

        // ---- Recent files ----
        item {
            Text(
                stringResource(R.string.home_recent),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
            )
        }
        if (state.recent.isEmpty()) {
            item {
                Text(
                    stringResource(R.string.explorer_empty_folder),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp)
                )
            }
        }
        items(state.recent) { file ->
            val icon = when {
                file.mimeType.startsWith("image/") -> Icons.Filled.Photo
                file.mimeType.startsWith("video/") -> Icons.Filled.VideoLibrary
                file.mimeType.startsWith("audio/") -> Icons.Filled.MusicNote
                else -> Icons.Filled.Description
            }
            val tint = when {
                file.mimeType.startsWith("image/") -> FinderColors.violet
                file.mimeType.startsWith("video/") -> FinderColors.pink
                file.mimeType.startsWith("audio/") -> FinderColors.amber
                else -> FinderColors.blue
            }
            Card(
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .clickable {
                        if (file.mimeType.startsWith("image/")) onOpenImage(file.path)
                        else openFile(context, file.uri, file.mimeType)
                    },
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Row(
                    Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier
                            .size(42.dp)
                            .background(tint.copy(alpha = 0.15f), RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(icon, null, tint = tint)
                    }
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
                }
            }
        }

        // ---- Recently deleted ----
        item {
            Text(
                stringResource(R.string.home_recently_deleted),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
            )
            Card(
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .clickable(onClick = onOpenTrash),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Row(
                    Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier
                            .size(42.dp)
                            .background(FinderColors.pink.copy(alpha = 0.15f), RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Filled.Delete, null, tint = FinderColors.pink)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.trash_title),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            if (state.trashCount > 0)
                                stringResource(R.string.home_trash_count, state.trashCount)
                            else stringResource(R.string.trash_empty_state),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(Icons.Filled.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        // ---- Index status (compact) ----
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Filled.Search,
                            null,
                            tint = FinderColors.violet,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (progress.isRunning) stringResource(R.string.indexing_in_progress)
                            else stringResource(R.string.settings_index_idle),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        if (!progress.isRunning) {
                            TextButton(onClick = { vm.reindex(full = true) }) {
                                Text(stringResource(R.string.action_reindex))
                            }
                        }
                    }
                    if (progress.isRunning) {
                        LinearProgressIndicator(
                            Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp)
                        )
                    }
                }
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }
}

private enum class FileCategoryName { IMAGE, VIDEO, AUDIO, DOCUMENTS, ARCHIVE, APK }

private data class CatTile(
    val name: FileCategoryName,
    val labelRes: Int,
    val icon: ImageVector,
    val color: Color
)

@Composable
private fun CategoryTile(tile: CatTile, count: Int, onClick: () -> Unit) {
    Card(
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .padding(6.dp)
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            Modifier.padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                Modifier
                    .size(40.dp)
                    .background(tile.color.copy(alpha = 0.16f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(tile.icon, null, tint = tile.color)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(tile.labelRes),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
            Text(
                count.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun hasStorageAccess(): Boolean =
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R)
        android.os.Environment.isExternalStorageManager()
    else true
