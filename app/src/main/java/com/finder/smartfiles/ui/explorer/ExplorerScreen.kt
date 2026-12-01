package com.finder.smartfiles.ui.explorer

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.finder.smartfiles.R
import com.finder.smartfiles.core.util.Format
import com.finder.smartfiles.ui.components.EmptyState
import com.finder.smartfiles.ui.components.openFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One browsable entry. [doc] keeps the SAF handle so deep navigation works. */
data class ExplorerEntry(val doc: DocumentFile) {
    val name: String get() = doc.name ?: "?"
    val isDirectory: Boolean get() = doc.isDirectory
    val uri: String get() = doc.uri.toString()
    val size: Long get() = doc.length()
    val modified: Long get() = doc.lastModified()
    val mimeType: String get() = doc.type ?: "*/*"
}

data class ExplorerUiState(
    val current: DocumentFile? = null,
    val entries: List<ExplorerEntry> = emptyList(),
    val pathLabel: String = "",
    val loading: Boolean = false
)

class ExplorerViewModel : ViewModel() {
    private val _ui = MutableStateFlow(ExplorerUiState())
    val ui: StateFlow<ExplorerUiState> = _ui

    fun openTree(context: android.content.Context, tree: Uri) {
        val root = DocumentFile.fromTreeUri(context, tree) ?: return
        openDirectory(root, tree.toString())
    }

    fun openDirectory(dir: DocumentFile, label: String) {
        viewModelScope.launch {
            _ui.value = _ui.value.copy(loading = true, current = dir, pathLabel = label)
            val entries = withContext(Dispatchers.IO) {
                val children = runCatching { dir.listFiles() }.getOrDefault(emptyArray())
                children.map { ExplorerEntry(it) }
                    .sortedWith(
                        compareByDescending<ExplorerEntry> { it.isDirectory }
                            .thenBy { it.name.lowercase() }
                    )
            }
            _ui.value = _ui.value.copy(entries = entries, loading = false)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExplorerScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val vm: ExplorerViewModel = viewModel(factory = viewModelFactory {
        initializer { ExplorerViewModel() }
    })
    val state by vm.ui.collectAsState()

    val treeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            vm.openTree(context, uri)
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(stringResource(R.string.nav_explorer)) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                }
            },
            actions = {
                TextButton(onClick = { treeLauncher.launch(null) }) {
                    Text(stringResource(R.string.explorer_pick_folder))
                }
            }
        )

        if (state.current == null) {
            EmptyState(stringResource(R.string.explorer_empty_hint))
            return@Column
        }

        if (state.loading) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }

        LazyColumn {
            items(state.entries, key = { it.uri }) { entry ->
                ListItem(
                    leadingContent = {
                        Icon(
                            if (entry.isDirectory) Icons.Filled.Folder else Icons.Outlined.InsertDriveFile,
                            contentDescription = null,
                            tint = if (entry.isDirectory) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    headlineContent = { Text(entry.name, maxLines = 1) },
                    supportingContent = {
                        if (!entry.isDirectory) {
                            Text("${Format.size(entry.size)} · ${Format.date(entry.modified)}", maxLines = 1)
                        }
                    },
                    modifier = Modifier.clickable {
                        if (entry.isDirectory) {
                            vm.openDirectory(entry.doc, entry.name)
                        } else {
                            openFile(context, entry.uri, entry.mimeType)
                        }
                    }
                )
                HorizontalDivider()
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}
