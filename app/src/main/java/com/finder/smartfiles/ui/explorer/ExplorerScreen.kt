package com.finder.smartfiles.ui.explorer

import android.os.Environment
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.finder.smartfiles.R
import com.finder.smartfiles.core.util.FileOps
import com.finder.smartfiles.core.util.Trash
import com.finder.smartfiles.core.util.Format
import com.finder.smartfiles.core.util.MoveSession
import com.finder.smartfiles.ui.components.PermissionBanner
import com.finder.smartfiles.ui.components.openFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class ExplorerState(
    val currentDir: File = Environment.getExternalStorageDirectory(),
    val entries: List<File> = emptyList(),
    val moveSession: MoveSession? = null,
    val loading: Boolean = false,
    val message: String? = null,
    val focusPath: String? = null
)

/** Full file explorer working DIRECTLY on storage — no search index involved. */
class ExplorerViewModel : ViewModel() {
    private val _state = MutableStateFlow(ExplorerState())
    val state: StateFlow<ExplorerState> = _state
    private var openJob: kotlinx.coroutines.Job? = null

    /**
     * SINGLE navigation entry point: accepts a file OR a folder OR blank.
     * A file target opens its containing folder and remembers the file to
     * focus (scroll + highlight). No competing auto-open exists anymore, so
     * the requested listing can never be overwritten by a stale one.
     */
    fun openTarget(path: String?) {
        val raw = path?.trim().orEmpty()
        if (raw.isEmpty()) {
            open(Environment.getExternalStorageDirectory(), focusFile = null)
            return
        }
        val target = File(raw)
        when {
            target.isDirectory -> open(target, focusFile = null)
            target.parentFile != null && target.parentFile.exists() ->
                open(target.parentFile, focusFile = target.absolutePath)
            else -> open(Environment.getExternalStorageDirectory(), focusFile = null)
        }
    }

    fun open(dir: File, focusFile: String? = null) {
        openJob?.cancel()
        openJob = viewModelScope.launch {
            _state.value = _state.value.copy(
                loading = true, currentDir = dir,
                focusPath = focusFile, entries = emptyList()
            )
            val entries = withContext(Dispatchers.IO) {
                runCatching { FileOps.listEntries(dir) }.getOrDefault(emptyList())
            }
            _state.value = _state.value.copy(entries = entries, loading = false)
        }
    }

    fun clearFocus() {
        _state.value = _state.value.copy(focusPath = null)
    }

    fun refresh() = open(_state.value.currentDir)

    fun up() {
        val parent = _state.value.currentDir.parentFile
        if (parent != null && parent.canRead()) open(parent)
    }

    private fun op(block: () -> Boolean, successMsg: Int, failMsg: Int) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { block() }.getOrDefault(false) }
            _state.value = _state.value.copy(message = if (ok) "OK:$successMsg" else "ERR:$failMsg")
            refresh()
        }
    }

    fun createFolder(name: String) = op({ FileOps.createFolder(_state.value.currentDir, name) },
        R.string.explorer_msg_created, R.string.explorer_msg_failed)

    fun createFile(name: String) = op({ FileOps.createFile(_state.value.currentDir, name) },
        R.string.explorer_msg_created, R.string.explorer_msg_failed)

    fun rename(target: File, newName: String) = op({ FileOps.rename(target, newName) },
        R.string.explorer_msg_renamed, R.string.explorer_msg_failed)

    fun delete(context: android.content.Context, target: File) = op({
        com.finder.smartfiles.core.util.FileOps.delete(target)
        com.finder.smartfiles.core.util.StorageSnapshot.remove(target.absolutePath)
        com.finder.smartfiles.core.util.StorageAccess.notifyStorageChange(context, arrayOf(target.absolutePath))
        true
    }, R.string.explorer_msg_deleted, R.string.explorer_msg_failed)

    fun startMove(sources: List<File>, cut: Boolean) {
        _state.value = _state.value.copy(moveSession = MoveSession(sources, cut))
    }

    fun cancelMove() {
        _state.value = _state.value.copy(moveSession = null)
    }

    fun pasteHere() {
        val session = _state.value.moveSession ?: return
        val dest = _state.value.currentDir
        op(
            { if (session.cut) FileOps.move(session.sources, dest) else FileOps.copy(session.sources, dest) },
            R.string.explorer_msg_moved, R.string.explorer_msg_failed
        )
        cancelMove()
    }

    fun consumeMessage() {
        _state.value = _state.value.copy(message = null)
    }
}

private fun guessMime(name: String): String {
    val ext = name.substringAfterLast('.', "").lowercase()
    return android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
        ?: "application/octet-stream"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExplorerScreen(
    initialPath: String? = null,
    onBack: () -> Unit = {},
    onOpenImage: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val app = context.applicationContext as com.finder.smartfiles.FinderApp
    val vm: ExplorerViewModel = viewModel(factory = viewModelFactory {
        initializer { ExplorerViewModel() }
    })
    val state by vm.state.collectAsState()
    val listState = rememberLazyListState()

    // THE navigation entry point (file -> its folder + focus; folder -> itself).
    LaunchedEffect(Unit) {
        vm.openTarget(initialPath)
    }

    // Scroll to the requested file and keep it highlighted for 4 seconds.
    LaunchedEffect(state.entries, state.focusPath, state.loading) {
        val target = state.focusPath ?: return@LaunchedEffect
        if (state.loading) return@LaunchedEffect
        val focusName = File(target).name
        val idx = state.entries.indexOfFirst { entry ->
            entry.absolutePath == target || entry.name.equals(focusName, true)
        }
        if (idx >= 0) {
            listState.animateScrollToItem(idx)
            kotlinx.coroutines.delay(4000)
            vm.clearFocus()
        } else {
            // File not present in this listing (deleted/hidden) — never keep stale state.
            kotlinx.coroutines.delay(2500)
            vm.clearFocus()
        }
    }

    var menuFor by remember { mutableStateOf<File?>(null) }
    var renameFor by remember { mutableStateOf<File?>(null) }
    var deleteFor by remember { mutableStateOf<File?>(null) }
    var detailsFor by remember { mutableStateOf<File?>(null) }
    var showNewFolder by remember { mutableStateOf(false) }
    var showNewFile by remember { mutableStateOf(false) }

    val hasAccess = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
        android.os.Environment.isExternalStorageManager()
    } else true

    // ---- dialogs ----
    if (showNewFolder) NameDialog(stringResource(R.string.explorer_new_folder)) { name ->
        showNewFolder = false
        if (name != null) vm.createFolder(name)
    }
    if (showNewFile) NameDialog(stringResource(R.string.explorer_new_file)) { name ->
        showNewFile = false
        if (name != null) vm.createFile(name)
    }
    renameFor?.let { target ->
        NameDialog(stringResource(R.string.explorer_rename), initial = target.name) { name ->
            renameFor = null
            if (name != null) vm.rename(target, name)
        }
    }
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
    detailsFor?.let { target ->
        AlertDialog(
            onDismissRequest = { detailsFor = null },
            title = { Text(target.name) },
            text = {
                Text(
                    "${stringResource(R.string.explorer_details_path)}: ${target.absolutePath}\n" +
                        "${stringResource(R.string.home_files)}: ${Format.size(FileOps.totalSize(target))}\n" +
                        "${stringResource(R.string.explorer_details_modified)}: ${Format.date(target.lastModified())}"
                )
            },
            confirmButton = {
                TextButton(onClick = { detailsFor = null }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Text(
                    if (state.currentDir == Environment.getExternalStorageDirectory())
                        stringResource(R.string.explorer_internal_storage)
                    else state.currentDir.name,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            navigationIcon = {
                IconButton(onClick = {
                    if (state.currentDir.parentFile?.canRead() == true) vm.up() else onBack()
                }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                }
            },
            actions = {
                if (state.moveSession != null) {
                    FilledTonalButton(onClick = { vm.pasteHere() }, modifier = Modifier.padding(end = 4.dp)) {
                        Icon(Icons.Filled.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.explorer_paste))
                    }
                    IconButton(onClick = { vm.cancelMove() }) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.action_cancel))
                    }
                }
                IconButton(onClick = { showNewFolder = true }) {
                    Icon(Icons.Filled.CreateNewFolder, contentDescription = stringResource(R.string.explorer_new_folder))
                }
                IconButton(onClick = { showNewFile = true }) {
                    Icon(Icons.Filled.NoteAdd, contentDescription = stringResource(R.string.explorer_new_file))
                }
            }
        )

        // Current path (tap-to-copy style breadcrumb)
        Text(
            state.currentDir.absolutePath,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 2.dp)
        )

        if (!hasAccess) {
            val activity = context as? com.finder.smartfiles.MainActivity
            if (activity != null) {
                PermissionBanner(onGrantAllFiles = { activity.requestAllFilesAccess() })
            }
        }

        if (state.moveSession != null) {
            val session = state.moveSession
            if (session != null) {
                Card(
                    Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                ) {
                    Text(
                        stringResource(
                            R.string.explorer_move_hint,
                            session.sources.size
                        ),
                        modifier = Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        if (state.loading) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }

        if (state.entries.isEmpty() && !state.loading) {
            Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.explorer_empty_folder))
            }
        }

        LazyColumn(Modifier.weight(1f), state = listState) {
            items(state.entries, key = { it.absolutePath }) { entry ->
                val focusName = state.focusPath?.let { java.io.File(it).name }
                val isFocused = state.focusPath != null && (
                    entry.absolutePath == state.focusPath ||
                        (focusName != null && entry.name.equals(focusName, true))
                    )
                ListItem(
                    leadingContent = {
                        Icon(
                            if (entry.isDirectory) Icons.Filled.Folder else Icons.Filled.InsertDriveFile,
                            contentDescription = null,
                            tint = if (isFocused) MaterialTheme.colorScheme.primary
                            else if (entry.isDirectory) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    headlineContent = {
                        Text(
                            entry.name,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = if (isFocused) FontWeight.Bold else null,
                            color = if (isFocused) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface
                        )
                    },
                    supportingContent = {
                        Text(
                            if (entry.isDirectory) stringResource(R.string.explorer_folder_label)
                            else "${Format.size(entry.length())} · ${Format.date(entry.lastModified())}",
                            maxLines = 1
                        )
                    },
                    trailingContent = {
                        IconButton(onClick = { menuFor = entry }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.explorer_actions))
                        }
                    },
                    colors = ListItemDefaults.colors(
                        containerColor = if (isFocused)
                            MaterialTheme.colorScheme.tertiaryContainer
                        else MaterialTheme.colorScheme.surface
                    ),
                    modifier = Modifier.clickable {
                        if (entry.isDirectory) vm.open(entry)
                        else {
                            val mime = guessMime(entry.name)
                            if (mime.startsWith("image/")) onOpenImage(entry.absolutePath)
                            else openFile(context, entry.absolutePath, mime)
                        }
                    }
                )
                HorizontalDivider()
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    // Per-item action menu
    menuFor?.let { target ->
        AlertDialog(
            onDismissRequest = { menuFor = null },
            title = { Text(target.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = {
                Column {
                    if (!target.isDirectory) {
                        TextButton(onClick = {
                            menuFor = null
                            val mime = guessMime(target.name)
                            if (mime.startsWith("image/")) onOpenImage(target.absolutePath)
                            else openFile(context, target.absolutePath, mime)
                        }) { Text(stringResource(R.string.action_open)) }
                    } else {
                        TextButton(onClick = { menuFor = null; vm.open(target) }) {
                            Text(stringResource(R.string.explorer_open_folder))
                        }
                    }
                    TextButton(onClick = { renameFor = target; menuFor = null }) {
                        Text(stringResource(R.string.explorer_rename))
                    }
                    TextButton(onClick = { vm.startMove(listOf(target), cut = true); menuFor = null }) {
                        Text(stringResource(R.string.explorer_move))
                    }
                    TextButton(onClick = { vm.startMove(listOf(target), cut = false); menuFor = null }) {
                        Text(stringResource(R.string.explorer_copy))
                    }
                    TextButton(onClick = { detailsFor = target; menuFor = null }) {
                        Text(stringResource(R.string.explorer_details))
                    }
                    TextButton(onClick = { deleteFor = target; menuFor = null }) {
                        Text(
                            stringResource(R.string.explorer_delete),
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { menuFor = null }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }

    // Toast-like message
    state.message?.let { msg ->
        LaunchedEffect(msg) {
            kotlinx.coroutines.delay(1500)
            vm.consumeMessage()
        }
    }
}

@Composable
private fun NameDialog(title: String, initial: String = "", onResult: (String?) -> Unit) {
    var value by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = { onResult(null) },
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(onClick = { onResult(value.trim().ifBlank { null }) }) {
                Text(stringResource(R.string.action_ok))
            }
        },
        dismissButton = {
            TextButton(onClick = { onResult(null) }) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}
