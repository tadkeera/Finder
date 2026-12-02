package com.finder.smartfiles.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.finder.smartfiles.R
import com.finder.smartfiles.core.util.Format
import com.finder.smartfiles.data.model.FileCategory
import com.finder.smartfiles.data.model.SearchResult
import java.io.File

@Composable
fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
    )
}

@Composable
fun StatCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    accent: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.primaryContainer
) {
    ElevatedCard(
        modifier = modifier.padding(6.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.elevatedCardColors(containerColor = accent)
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(2.dp))
            Text(label, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun SearchResultCard(result: SearchResult, onOpen: () -> Unit, onOpenFolder: () -> Unit) {
    ElevatedCard(modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 12.dp, vertical = 4.dp)
        .clickable(onClick = onOpen)
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.InsertDriveFile, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(result.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${result.category.name} · ${Format.size(result.size)} · ${Format.date(result.dateModified)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    "%.2f".format(result.score),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
            if (result.snippet.isNotBlank()) {
                Text(
                    result.snippet,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
            Text(
                result.path,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp)
            )
            Row(Modifier.padding(top = 4.dp)) {
                TextButton(onClick = onOpen) { Text(stringResource(R.string.action_open)) }
                TextButton(onClick = onOpenFolder) {
                    Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.action_open_folder))
                }
            }
        }
    }
}

@Composable
fun PermissionBanner(onGrantAllFiles: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(
                stringResource(R.string.permission_banner_title),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            Text(
                stringResource(R.string.permission_banner_text),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            Button(onClick = onGrantAllFiles, modifier = Modifier.padding(top = 8.dp)) {
                Text(stringResource(R.string.permission_banner_action))
            }
        }
    }
}

@Composable
fun EmptyState(text: String) {
    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * Open a file with the system viewer.
 * File paths are converted to content:// via FileProvider — otherwise
 * Android 7+ blocks the intent (FileUriExposedException) and "Open" fails.
 */
fun openFile(context: Context, uriString: String, mimeType: String) {
    runCatching {
        var uri = Uri.parse(uriString)
        if (uriString.startsWith("/") || uri.scheme == "file") {
            val path = if (uriString.startsWith("/")) uriString else uri.path ?: return
            uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", File(path))
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType.ifBlank { "*/*" })
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}

/** Fallback: open the containing folder in an external file manager. */
fun openFolderExternal(context: Context, path: String) {
    val parent = File(path).parent ?: return
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(Uri.fromFile(File(parent)), "resource/folder")
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
}

fun categoryLabel(category: FileCategory): Int = when (category) {
    FileCategory.IMAGE -> R.string.cat_image
    FileCategory.VIDEO -> R.string.cat_video
    FileCategory.AUDIO -> R.string.cat_audio
    FileCategory.PDF -> R.string.cat_pdf
    FileCategory.WORD -> R.string.cat_word
    FileCategory.EXCEL -> R.string.cat_excel
    FileCategory.POWERPOINT -> R.string.cat_powerpoint
    FileCategory.TEXT -> R.string.cat_text
    FileCategory.ARCHIVE -> R.string.cat_archive
    FileCategory.APK -> R.string.cat_apk
    FileCategory.MEDICAL -> R.string.cat_medical
    FileCategory.BUSINESS -> R.string.cat_business
    FileCategory.EDUCATIONAL -> R.string.cat_educational
    FileCategory.FINANCIAL -> R.string.cat_financial
    FileCategory.PERSONAL -> R.string.cat_personal
    FileCategory.TECHNICAL -> R.string.cat_technical
    FileCategory.OTHER -> R.string.cat_other
}
