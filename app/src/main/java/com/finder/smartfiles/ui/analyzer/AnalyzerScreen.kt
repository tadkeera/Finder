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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import com.finder.smartfiles.FinderApp
import com.finder.smartfiles.R
import com.finder.smartfiles.analysis.DuplicateGroup
import com.finder.smartfiles.core.util.Format
import com.finder.smartfiles.data.model.FileItem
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
    val large: List<FileItem> = emptyList(),
    val empty: List<FileItem> = emptyList(),
    val old: List<FileItem> = emptyList(),
    val recoverableBytes: Long = 0,
    val loading: Boolean = true
)

/** Direct on-demand analysis — no index, each refresh walks storage. */
class AnalyzerViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as FinderApp).container

    private val _ui = MutableStateFlow(AnalyzerUiState())
    val ui: StateFlow<AnalyzerUiState> = _ui

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _ui.value = _ui.value.copy(loading = true)
            runCatching {
                when (_ui.value.tab) {
                    AnalyzerTab.DUPLICATES -> {
                        val dupes = container.analyzer.duplicateGroups()
                        val waste = dupes.sumOf { g ->
                            g.totalSize - (g.files.maxOfOrNull { it.size } ?: 0)
                        }
                        _ui.value = _ui.value.copy(duplicates = dupes, recoverableBytes = waste)
                    }
                    AnalyzerTab.LARGE -> _ui.value = _ui.value.copy(large = container.analyzer.largestFiles())
                    AnalyzerTab.EMPTY -> _ui.value = _ui.value.copy(empty = container.analyzer.emptyFiles())
                    AnalyzerTab.OLD -> _ui.value = _ui.value.copy(old = container.analyzer.oldestFiles())
                }
            }
            _ui.value = _ui.value.copy(loading = false)
        }
    }

    fun setTab(tab: AnalyzerTab) {
        _ui.value = _ui.value.copy(tab = tab)
        refresh()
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
    var pendingDelete by remember { mutableStateOf<List<FileItem>>(emptyList()) }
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

    LazyColumn(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // ---- Header ----
        item {
            Text(
                stringResource(R.string.analyzer_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
            )
        }

        // ---- Recoverable summary (gradient card) ----
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = Color.Transparent),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Box(
                    Modifier.background(Brush.linearGradient(listOf(Ui.violet, Ui.blue)))
                ) {
                    Row(
                        Modifier.padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TintIconBox(Icons.Filled.CleaningServices, Color.White, size = 46.dp)
                        Spacer(Modifier.width(14.dp))
                        Column {
                            Text(
                                stringResource(R.string.analyzer_recoverable, Format.size(state.recoverableBytes)),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Text(
                                stringResource(R.string.analyzer_recoverable_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.85f)
                            )
                        }
                    }
                }
            }
        }

        // ---- Pill tabs ----
        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .background(Ui.lavender, RoundedCornerShape(18.dp))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                AnalyzerTab.entries.forEach { tab ->
                    val selected = state.tab == tab
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (selected) Ui.violet else Color.Transparent)
                            .clickable { vm.setTab(tab) }
                            .padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            when (tab) {
                                AnalyzerTab.DUPLICATES -> stringResource(R.string.analyzer_tab_duplicates)
                                AnalyzerTab.LARGE -> stringResource(R.string.analyzer_tab_large)
                                AnalyzerTab.EMPTY -> stringResource(R.string.analyzer_tab_empty)
                                AnalyzerTab.OLD -> stringResource(R.string.analyzer_tab_old)
                            },
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        if (state.loading) {
            item {
                LinearProgressIndicator(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    color = Ui.violet
                )
            }
        }

        when (state.tab) {
            AnalyzerTab.DUPLICATES -> {
                if (state.duplicates.isEmpty()) {
                    item { EmptyState(stringResource(R.string.analyzer_no_duplicates)) }
                }
                items(state.duplicates, key = { it.hash }) { group ->
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 5.dp)
                    ) {
                        Column(Modifier.padding(14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TintIconBox(Icons.Filled.ContentCopy, Ui.violet, size = 38.dp)
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    stringResource(
                                        R.string.analyzer_dup_group,
                                        group.files.size,
                                        Format.size(group.totalSize)
                                    ),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            group.files.forEach { f ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(vertical = 2.dp)
                                ) {
                                    Icon(
                                        mimeIcon(f.mimeType), null,
                                        tint = mimeColor(f.mimeType),
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        "${f.name} — ${Format.size(f.size)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                            Row(Modifier.padding(top = 6.dp)) {
                                OutlinedButton(
                                    onClick = { confirmGroup = group },
                                    shape = RoundedCornerShape(50),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                                ) {
                                    Text(stringResource(R.string.action_delete_copies))
                                }
                            }
                        }
                    }
                }
            }
            AnalyzerTab.LARGE -> items(state.large, key = { "l${it.path}" }) { ModernFileLine(it) }
            AnalyzerTab.EMPTY -> items(state.empty, key = { "e${it.path}" }) { ModernFileLine(it) }
            AnalyzerTab.OLD -> items(state.old, key = { "o${it.path}" }) { ModernFileLine(it) }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun ModernFileLine(file: FileItem) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
    ) {
        Row(
            Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TintIconBox(mimeIcon(file.mimeType), mimeColor(file.mimeType), size = 38.dp)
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
