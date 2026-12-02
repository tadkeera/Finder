package com.finder.smartfiles.ui.home

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.finder.smartfiles.FinderApp
import com.finder.smartfiles.R
import com.finder.smartfiles.core.util.Format
import com.finder.smartfiles.ui.components.PermissionBanner
import com.finder.smartfiles.ui.components.SectionHeader
import com.finder.smartfiles.ui.components.StatCard
import com.finder.smartfiles.ui.components.categoryLabel
import com.finder.smartfiles.data.model.FileCategory

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(onOpenExplorer: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as FinderApp
    val vm: HomeViewModel = viewModel(factory = viewModelFactory {
        initializer { HomeViewModel(app) }
    })
    val state by vm.state.collectAsState()
    val progress by vm.progress.collectAsState()

    LazyColumn(modifier = Modifier.fillMaxSize()) {
        item {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name), fontWeight = FontWeight.Bold) },
                actions = {
                    IconButton(onClick = { vm.refresh() }) {
                        Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.action_refresh))
                    }
                    IconButton(onClick = onOpenExplorer) {
                        Icon(Icons.Filled.Folder, contentDescription = stringResource(R.string.nav_explorer))
                    }
                }
            )
        }

        item {
            val activity = context as? MainActivity
            // The banner disappears the moment access is granted (checked on every resume).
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
            // First-run convenience: once access is available, start indexing automatically.
            LaunchedEffect(hasAccess) {
                if (hasAccess) vm.onStorageAccessAvailable()
            }
        }

        // Indexing progress
        if (progress.isRunning) {
            item {
                Card(Modifier.fillMaxWidth().padding(12.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Text(stringResource(R.string.indexing_in_progress), style = MaterialTheme.typography.titleSmall)
                        LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
                        Text(
                            "${progress.filesScanned} · ${progress.documentsParsed} · ${progress.currentPath}",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        // Storage summary
        item {
            SectionHeader(stringResource(R.string.home_storage))
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp)) {
                StatCard(
                    stringResource(R.string.home_used), Format.size(state.usedStorage),
                    Modifier.weight(1f)
                )
                StatCard(
                    stringResource(R.string.home_free), Format.size(state.freeStorage),
                    Modifier.weight(1f),
                    accent = MaterialTheme.colorScheme.secondaryContainer
                )
                StatCard(
                    stringResource(R.string.home_total), Format.size(state.totalStorage),
                    Modifier.weight(1f),
                    accent = MaterialTheme.colorScheme.tertiaryContainer
                )
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp)) {
                StatCard(stringResource(R.string.home_files), state.fileCount.toString(), Modifier.weight(1f))
                StatCard(
                    stringResource(R.string.home_folders), state.folderCount.toString(),
                    Modifier.weight(1f),
                    accent = MaterialTheme.colorScheme.secondaryContainer
                )
                StatCard(
                    stringResource(R.string.home_indexed), Format.size(state.indexedBytes),
                    Modifier.weight(1f),
                    accent = MaterialTheme.colorScheme.tertiaryContainer
                )
            }
        }

        // Category breakdown (interactive grid)
        item {
            SectionHeader(stringResource(R.string.home_categories))
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.heightIn(max = 420.dp),
                userScrollEnabled = false
            ) {
                items(state.categories) { cat ->
                    val category = runCatching { FileCategory.valueOf(cat.category) }
                        .getOrDefault(FileCategory.OTHER)
                    StatCard(
                        label = stringResource(categoryLabel(category)),
                        value = "${cat.count} · ${Format.size(cat.totalSize)}",
                        accent = MaterialTheme.colorScheme.surfaceVariant
                    )
                }
            }
        }

        // Reindex controls
        item {
            SectionHeader(stringResource(R.string.home_index_status))
            Card(Modifier.fillMaxWidth().padding(12.dp)) {
                Column(Modifier.padding(12.dp)) {
                    Text(
                        state.lastScanAt?.let {
                            stringResource(R.string.home_last_scan, Format.date(it))
                        } ?: stringResource(R.string.home_never_scanned),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Row(Modifier.padding(top = 8.dp)) {
                        Button(onClick = { vm.reindex(full = true) }, enabled = !progress.isRunning) {
                            Text(stringResource(R.string.action_reindex))
                        }
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(onClick = { vm.reindex(full = false) }, enabled = !progress.isRunning) {
                            Text(stringResource(R.string.action_quick_scan))
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

private typealias MainActivity = com.finder.smartfiles.MainActivity

/** All-files access state (Android 11+); pre-R uses the runtime read permission instead. */
private fun hasStorageAccess(): Boolean =
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
        android.os.Environment.isExternalStorageManager()
    } else {
        true
    }
