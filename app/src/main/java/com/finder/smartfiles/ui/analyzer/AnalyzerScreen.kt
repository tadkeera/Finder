package com.finder.smartfiles.ui.analyzer

import android.app.Application
import android.content.IntentSender
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.finder.smartfiles.FinderApp
import com.finder.smartfiles.R
import com.finder.smartfiles.analysis.DuplicateGroup
import com.finder.smartfiles.core.util.Format
import com.finder.smartfiles.data.db.FileEntity
import com.finder.smartfiles.ui.components.EmptyState
import com.finder.smartfiles.ui.components.SectionHeader
import com.finder.smartfiles.ui.components.openFile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

enum class AnalyzerTab { DUPLICATES, LARGE, EMPTY, OLD }

data class AnalyzerUiState(
    val tab: AnalyzerTab = AnalyzerTab.DUPLICATES,
    val duplicates: List<DuplicateGroup> = emptyList(),
    val large: List<FileEntity> = emptyList(),
    val empty: List<FileEntity> = emptyList(),
    val old: List<FileEntity> = emptyList(),
    val recoverableBytes: Long = 0,
    val loading: Boolean = true
)

class AnalyzerViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as FinderApp).container
    private val analyzer = container.analyzer
    private val _ui = MutableStateFlow(AnalyzerUiState())
    val ui: StateFlow<AnalyzerUiState> = _ui

    init { refresh() }

    fun refresh() {
        viewModelScope.launch {
            _ui.value = AnalyzerUiState(
                duplicates = analyzer.duplicateGroups(),
                large = analyzer.largestFiles(50),
                empty = analyzer.emptyFiles(200),
                old = analyzer.oldestFiles(50),
                recoverableBytes = analyzer.recoverableEstimateBytes(),
                loading = false
            )
        }
    }

    fun setTab(tab: AnalyzerTab) {
        _ui.value = _ui.value.copy(tab = tab)
    }
}

@Composable
fun AnalyzerScreen() {
    val context = LocalContext.current
    val app = context.applicationContext as FinderApp
    val vm: AnalyzerViewModel = viewModel(factory = viewModelFactory {
        initializer { AnalyzerViewModel(app) }
    })
    val state by vm.ui.collectAsState()

    // System-confirmed batch deletion (API 30+). The app NEVER deletes silently.
    var pendingDelete by remember { mutableStateOf<List<FileEntity>>(emptyList()) }
    val deleteLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { vm.refresh() }

    LaunchedEffect(pendingDelete) {
        if (pendingDelete.isNotEmpty() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val uris = pendingDelete.map { android.net.Uri.parse(it.uri) }
            val request = android.provider.MediaStore.createDeleteRequest(
                context.contentResolver, uris
            )
            deleteLauncher.launch(IntentSenderRequest.Builder(request.intentSender).build())
            pendingDelete = emptyList()
        }
    }

    var confirmGroup by remember { mutableStateOf<DuplicateGroup?>(null) }
    confirmGroup?.let { group ->
        AlertDialog(
            onDismissRequest = { confirmGroup = null },
            title = { Text(stringResource(R.string.analyzer_confirm_delete_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.analyzer_confirm_delete_text,
                        group.files.size - 1,
                        Format.size(group.totalSize - (group.files.maxOfOrNull { it.size } ?: 0))
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    // Keep the newest copy, request deletion of the rest.
                    pendingDelete = group.files.sortedByDescending { it.dateModified }.drop(1)
                    confirmGroup = null
                }) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmGroup = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            SectionHeader(stringResource(R.string.analyzer_title))
            Card(Modifier.fillMaxWidth().padding(12.dp)) {
                Column(Modifier.padding(12.dp)) {
                    Text(
                        stringResource(R.string.analyzer_recoverable, Format.size(state.recoverableBytes)),
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        stringResource(R.string.analyzer_recoverable_hint),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AnalyzerTab.entries.forEach { tab ->
                    FilterChip(
                        selected = state.tab == tab,
                        onClick = { vm.setTab(tab) },
                        label = {
                            Text(
                                when (tab) {
                                    AnalyzerTab.DUPLICATES -> stringResource(R.string.analyzer_tab_duplicates)
                                    AnalyzerTab.LARGE -> stringResource(R.string.analyzer_tab_large)
                                    AnalyzerTab.EMPTY -> stringResource(R.string.analyzer_tab_empty)
                                    AnalyzerTab.OLD -> stringResource(R.string.analyzer_tab_old)
                                },
                                maxLines = 1
                            )
                        }
                    )
                }
            }
        }

        when (state.tab) {
            AnalyzerTab.DUPLICATES -> {
                if (state.duplicates.isEmpty()) {
                    item { EmptyState(stringResource(R.string.analyzer_no_duplicates)) }
                }
                items(state.duplicates, key = { it.hash }) { group ->
                    Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                        Column(Modifier.padding(12.dp)) {
                            Text(
                                stringResource(
                                    R.string.analyzer_dup_group,
                                    group.files.size,
                                    Format.size(group.totalSize)
                                ),
                                style = MaterialTheme.typography.titleSmall
                            )
                            group.files.forEach { f ->
                                Text(
                                    "• ${f.name} — ${Format.size(f.size)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1
                                )
                            }
                            Row {
                                TextButton(onClick = { confirmGroup = group }) {
                                    Text(stringResource(R.string.action_delete_copies))
                                }
                            }
                        }
                    }
                }
            }
            AnalyzerTab.LARGE -> items(state.large, key = { "l${it.id}" }) { FileLine(it) }
            AnalyzerTab.EMPTY -> items(state.empty, key = { "e${it.id}" }) { FileLine(it) }
            AnalyzerTab.OLD -> items(state.old, key = { "o${it.id}" }) { FileLine(it) }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun FileLine(file: FileEntity) {
    val context = LocalContext.current
    ListItem(
        headlineContent = { Text(file.name, maxLines = 1) },
        supportingContent = {
            Text("${Format.size(file.size)} · ${Format.date(file.dateModified)}", maxLines = 1)
        },
        modifier = Modifier.padding(horizontal = 4.dp)
    )
    HorizontalDivider()
}
