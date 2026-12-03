package com.finder.smartfiles.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.finder.smartfiles.BuildConfig
import com.finder.smartfiles.FinderApp
import com.finder.smartfiles.R
import com.finder.smartfiles.data.AppContainer
import com.finder.smartfiles.data.ThemeMode
import com.finder.smartfiles.indexing.IndexingProgressTracker
import com.finder.smartfiles.indexing.IndexingWorker
import com.finder.smartfiles.ui.components.SectionHeader
import kotlinx.coroutines.launch

class SettingsViewModel(private val container: AppContainer) : ViewModel() {
    val themeMode = container.settings.themeMode
    val ocrEnabled = container.settings.ocrEnabled
    val onlineAiEnabled = container.settings.onlineAiEnabled

    fun setTheme(mode: ThemeMode) = viewModelScope.launch { container.settings.setThemeMode(mode) }
    fun setOcr(enabled: Boolean) = viewModelScope.launch { container.settings.setOcrEnabled(enabled) }
    fun setOnlineAi(enabled: Boolean) = viewModelScope.launch { container.settings.setOnlineAiEnabled(enabled) }
}

@Composable
fun SettingsScreen(onOpenTrash: () -> Unit = {}) {
    val context = LocalContext.current
    val app = context.applicationContext as FinderApp
    val vm: SettingsViewModel = viewModel(factory = viewModelFactory {
        initializer { SettingsViewModel(app.container) }
    })

    val theme by vm.themeMode.collectAsState(initial = ThemeMode.SYSTEM)
    val ocr by vm.ocrEnabled.collectAsState(initial = true)
    val onlineAi by vm.onlineAiEnabled.collectAsState(initial = false)
    val progress by IndexingProgressTracker.state.collectAsState()

    var showAiDialog by remember { mutableStateOf(false) }
    if (showAiDialog) {
        AlertDialog(
            onDismissRequest = { showAiDialog = false },
            title = { Text(stringResource(R.string.settings_online_ai)) },
            text = { Text(stringResource(R.string.settings_online_ai_warning)) },
            confirmButton = {
                TextButton(onClick = {
                    vm.setOnlineAi(true)
                    showAiDialog = false
                }) { Text(stringResource(R.string.action_enable)) }
            },
            dismissButton = {
                TextButton(onClick = { showAiDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    LazyColumn(Modifier.fillMaxSize()) {
        item { SectionHeader(stringResource(R.string.settings_appearance)) }
        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ThemeMode.entries.forEach { mode ->
                    FilterChip(
                        selected = theme == mode,
                        onClick = { vm.setTheme(mode) },
                        label = {
                            Text(
                                when (mode) {
                                    ThemeMode.SYSTEM -> stringResource(R.string.settings_theme_system)
                                    ThemeMode.LIGHT -> stringResource(R.string.settings_theme_light)
                                    ThemeMode.DARK -> stringResource(R.string.settings_theme_dark)
                                }
                            )
                        }
                    )
                }
            }
        }

        item { SectionHeader(stringResource(R.string.settings_ai_privacy)) }
        item {
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_ocr)) },
                supportingContent = { Text(stringResource(R.string.settings_ocr_hint)) },
                trailingContent = {
                    Switch(checked = ocr, onCheckedChange = vm::setOcr)
                }
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_online_ai)) },
                supportingContent = { Text(stringResource(R.string.settings_online_ai_hint)) },
                trailingContent = {
                    Switch(
                        checked = onlineAi,
                        onCheckedChange = { enabled ->
                            if (enabled) showAiDialog = true else vm.setOnlineAi(false)
                        }
                    )
                }
            )
        }

        item { SectionHeader(stringResource(R.string.settings_indexing)) }
        item {
            Card(Modifier.fillMaxWidth().padding(12.dp)) {
                Column(Modifier.padding(12.dp)) {
                    Text(
                        if (progress.isRunning) stringResource(R.string.indexing_in_progress)
                        else stringResource(R.string.settings_index_idle),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Row(Modifier.padding(top = 8.dp)) {
                        Button(
                            onClick = { IndexingWorker.enqueueNow(context, fullScan = true) },
                            enabled = !progress.isRunning
                        ) { Text(stringResource(R.string.action_reindex)) }
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(
                            onClick = { IndexingWorker.cancelAll(context) },
                            enabled = progress.isRunning
                        ) { Text(stringResource(R.string.action_cancel)) }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { IndexingWorker.enqueueNow(context, fullScan = true, deepScan = true) },
                        enabled = !progress.isRunning
                    ) { Text(stringResource(R.string.action_deep_scan)) }
                }
            }
        }

        item { SectionHeader(stringResource(R.string.settings_maintenance)) }
        item {
            ListItem(
                headlineContent = { Text(stringResource(R.string.trash_title)) },
                supportingContent = { Text(stringResource(R.string.trash_note)) },
                trailingContent = {
                    Icon(Icons.Filled.Delete, contentDescription = null)
                },
                modifier = Modifier.clickable(onClick = onOpenTrash)
            )
        }

        item { SectionHeader(stringResource(R.string.settings_about)) }
        item {
            // Developer — tapping the name opens the company link.
            val context = androidx.compose.ui.platform.LocalContext.current
            ListItem(
                headlineContent = {
                    Text(stringResource(R.string.settings_developer))
                },
                supportingContent = {
                    Text(
                        stringResource(R.string.developer_name),
                        color = MaterialTheme.colorScheme.primary,
                        textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline
                    )
                },
                modifier = Modifier.clickable {
                    runCatching {
                        context.startActivity(
                            android.content.Intent(
                                android.content.Intent.ACTION_VIEW,
                                android.net.Uri.parse("https://link.gettap.co/tadkrah")
                            ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }
            )
        }
        item {
            ListItem(
                headlineContent = { Text(stringResource(R.string.app_name)) },
                supportingContent = {
                    Text("v${BuildConfig.VERSION_NAME} · com.finder.smartfiles")
                }
            )
            Text(
                stringResource(R.string.settings_privacy_note),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(16.dp)
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}
