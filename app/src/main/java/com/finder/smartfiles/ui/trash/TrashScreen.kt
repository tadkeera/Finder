package com.finder.smartfiles.ui.trash

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.finder.smartfiles.R
import com.finder.smartfiles.core.util.Format
import com.finder.smartfiles.core.util.Trash
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Recycle bin — restore deleted files or delete them forever. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrashScreen(onBack: () -> Unit = {}) {
    val context = LocalContext.current
    var items by remember { mutableStateOf<List<Trash.TrashItem>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<Trash.TrashItem?>(null) }
    var confirmEmpty by remember { mutableStateOf(false) }

    suspend fun reload() {
        withContext(Dispatchers.IO) {
            items = Trash.list(context)
            loaded = true
        }
    }

    LaunchedEffect(Unit) { reload() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.trash_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back))
                    }
                },
                actions = {
                    if (items.isNotEmpty()) {
                        IconButton(onClick = { confirmEmpty = true }) {
                            Icon(Icons.Filled.DeleteForever, stringResource(R.string.trash_empty))
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(Modifier.padding(padding)) {
            Text(
                stringResource(R.string.trash_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
            if (!loaded) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            } else if (items.isEmpty()) {
                Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.trash_empty_state))
                }
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(items, key = { it.file.absolutePath }) { item ->
                        ListItem(
                            headlineContent = {
                                Text(
                                    item.file.name.substringAfter('_', item.file.name),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            supportingContent = {
                                Text(
                                    "${item.originalPath}\n${Format.date(item.deletedAt)}",
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            trailingContent = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(onClick = {
                                        kotlinx.coroutines.runBlocking {
                                            withContext(Dispatchers.IO) {
                                                Trash.restore(context, item)
                                            }
                                        }
                                        kotlinx.coroutines.runBlocking { reload() }
                                    }) {
                                        Icon(
                                            Icons.Filled.RestoreFromTrash,
                                            stringResource(R.string.trash_restore)
                                        )
                                    }
                                    IconButton(onClick = { confirmDelete = item }) {
                                        Icon(
                                            Icons.Filled.DeleteForever,
                                            stringResource(R.string.trash_delete_forever),
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }
                        )
                        HorizontalDivider()
                    }
                }
            }
        }
    }

    confirmDelete?.let { item ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text(stringResource(R.string.trash_delete_forever)) },
            text = { Text(stringResource(R.string.trash_empty_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    kotlinx.coroutines.runBlocking {
                        withContext(Dispatchers.IO) { Trash.deleteForever(item) }
                        reload()
                    }
                    confirmDelete = null
                }) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (confirmEmpty) {
        AlertDialog(
            onDismissRequest = { confirmEmpty = false },
            title = { Text(stringResource(R.string.trash_empty)) },
            text = { Text(stringResource(R.string.trash_empty_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    kotlinx.coroutines.runBlocking {
                        withContext(Dispatchers.IO) { Trash.empty(context) }
                        reload()
                    }
                    confirmEmpty = false
                }) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmEmpty = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}
