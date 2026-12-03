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

    LazyColumn(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        item {
            Text(
                stringResource(R.string.nav_settings),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
            )
        }

        // ---- Appearance: segmented pills ----
        item { ModernSectionHeader(stringResource(R.string.settings_appearance)) }
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ThemeMode.entries.forEach { mode ->
                        val selected = theme == mode
                        Box(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (selected) Ui.violet else Ui.lavender)
                                .clickable { vm.setTheme(mode) }
                                .padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                when (mode) {
                                    ThemeMode.SYSTEM -> stringResource(R.string.settings_theme_system)
                                    ThemeMode.LIGHT -> stringResource(R.string.settings_theme_light)
                                    ThemeMode.DARK -> stringResource(R.string.settings_theme_dark)
                                },
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // ---- Search & AI ----
        item { ModernSectionHeader(stringResource(R.string.settings_ai_privacy)) }
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Column(Modifier.padding(6.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(10.dp)
                    ) {
                        TintIconBox(Icons.Filled.DocumentScanner, Ui.violet, size = 40.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.settings_ocr), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                            Text(stringResource(R.string.settings_ocr_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = ocr, onCheckedChange = vm::setOcr)
                    }
                    HorizontalDivider(Modifier.padding(horizontal = 10.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(10.dp)
                    ) {
                        TintIconBox(Icons.Filled.AutoAwesome, Ui.blue, size = 40.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.settings_online_ai), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                            Text(stringResource(R.string.settings_online_ai_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = onlineAi,
                            onCheckedChange = { enabled ->
                                if (enabled) showAiDialog = true else vm.setOnlineAi(false)
                            }
                        )
                    }
                }
            }
        }

        // ---- Indexing ----
        item { ModernSectionHeader(stringResource(R.string.settings_indexing)) }
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Column(Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TintIconBox(Icons.Filled.Sync, Ui.teal, size = 40.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(
                            if (progress.isRunning) stringResource(R.string.indexing_in_progress)
                            else stringResource(R.string.settings_index_idle),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (progress.isRunning) {
                        LinearProgressIndicator(
                            Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp),
                            color = Ui.violet
                        )
                    }
                    Row(
                        Modifier.padding(top = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        GradientButton(
                            text = stringResource(R.string.action_reindex),
                            onClick = { IndexingWorker.enqueueNow(context, fullScan = true) },
                            enabled = !progress.isRunning
                        )
                        OutlinedButton(
                            onClick = { IndexingWorker.cancelAll(context) },
                            enabled = progress.isRunning,
                            shape = RoundedCornerShape(50)
                        ) { Text(stringResource(R.string.action_cancel)) }
                        OutlinedButton(
                            onClick = { IndexingWorker.enqueueNow(context, fullScan = true, deepScan = true) },
                            enabled = !progress.isRunning,
                            shape = RoundedCornerShape(50)
                        ) { Text(stringResource(R.string.action_deep_scan)) }
                    }
                }
            }
        }

        // ---- Maintenance: recycle bin ----
        item { ModernSectionHeader(stringResource(R.string.settings_maintenance)) }
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .clickable(onClick = onOpenTrash)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(14.dp)
                ) {
                    TintIconBox(Icons.Filled.Delete, Ui.pink, size = 40.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.trash_title), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                        Text(stringResource(R.string.trash_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(Icons.Filled.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        // ---- About + developer ----
        item { ModernSectionHeader(stringResource(R.string.settings_about)) }
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Column(Modifier.padding(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(10.dp)) {
                        TintIconBox(Icons.Filled.FolderOpen, Ui.violet, size = 40.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                            Text("v${BuildConfig.VERSION_NAME} · com.finder.smartfiles", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    HorizontalDivider(Modifier.padding(horizontal = 10.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clickable {
                                runCatching {
                                    context.startActivity(
                                        android.content.Intent(
                                            android.content.Intent.ACTION_VIEW,
                                            android.net.Uri.parse("https://link.gettap.co/tadkrah")
                                        ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }
                            }
                            .padding(10.dp)
                    ) {
                        TintIconBox(Icons.Filled.Code, Ui.blue, size = 40.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.settings_developer), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                stringResource(R.string.developer_name),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Icon(Icons.Filled.OpenInNew, null, tint = MaterialTheme.colorScheme.primary)
                    }
                    Text(
                        stringResource(R.string.settings_privacy_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    )
                }
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }
}
