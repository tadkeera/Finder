package com.finder.smartfiles.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import com.finder.smartfiles.data.model.FileCategory

// Brand palette shared by all modern screens.
object Ui {
    val violet = Color(0xFF7B61FF)
    val blue = Color(0xFF5A8DFF)
    val amber = Color(0xFFFFB74D)
    val pink = Color(0xFFFF6B8A)
    val teal = Color(0xFF26C6DA)
    val green = Color(0xFF4CAF50)
    val red = Color(0xFFE5484D)
    val lavender = Color(0xFFF1EEFB)
    val gray = Color(0xFF8E8AA8)
}

fun mimeColor(mime: String): Color = when {
    mime.startsWith("image/") -> Ui.violet
    mime.startsWith("video/") -> Ui.pink
    mime.startsWith("audio/") -> Ui.amber
    mime.contains("pdf") -> Ui.red
    mime.contains("word") || mime.contains("document") -> Ui.blue
    mime.contains("sheet") || mime.contains("excel") -> Ui.teal
    mime.contains("presentation") || mime.contains("powerpoint") -> Color(0xFFFF8A3D)
    mime.startsWith("text/") -> Ui.blue
    mime.contains("zip") || mime.contains("rar") || mime.contains("compressed") -> Color(0xFF00897B)
    mime.contains("android.package") -> Ui.green
    else -> Ui.gray
}

fun mimeIcon(mime: String): ImageVector = when {
    mime.startsWith("image/") -> Icons.Filled.Photo
    mime.startsWith("video/") -> Icons.Filled.VideoLibrary
    mime.startsWith("audio/") -> Icons.Filled.MusicNote
    mime.contains("pdf") -> Icons.Filled.PictureAsPdf
    mime.contains("sheet") || mime.contains("excel") -> Icons.Filled.TableView
    mime.contains("presentation") || mime.contains("powerpoint") -> Icons.Filled.Slideshow
    mime.startsWith("text/") || mime.contains("word") || mime.contains("document") -> Icons.Filled.Description
    mime.contains("zip") || mime.contains("rar") || mime.contains("compressed") -> Icons.Filled.FolderZip
    mime.contains("android.package") -> Icons.Filled.Android
    else -> Icons.Filled.InsertDriveFile
}

fun catColor(cat: FileCategory): Color = when (cat) {
    FileCategory.IMAGE -> Ui.violet
    FileCategory.VIDEO -> Ui.pink
    FileCategory.AUDIO -> Ui.amber
    FileCategory.PDF -> Ui.red
    FileCategory.WORD, FileCategory.TEXT -> Ui.blue
    FileCategory.EXCEL -> Ui.teal
    FileCategory.POWERPOINT -> Color(0xFFFF8A3D)
    FileCategory.ARCHIVE -> Color(0xFF00897B)
    FileCategory.APK -> Ui.green
    else -> Ui.gray
}

fun catIcon(cat: FileCategory): ImageVector = when (cat) {
    FileCategory.IMAGE -> Icons.Filled.Photo
    FileCategory.VIDEO -> Icons.Filled.VideoLibrary
    FileCategory.AUDIO -> Icons.Filled.MusicNote
    FileCategory.PDF -> Icons.Filled.PictureAsPdf
    FileCategory.WORD, FileCategory.TEXT -> Icons.Filled.Description
    FileCategory.EXCEL -> Icons.Filled.TableView
    FileCategory.POWERPOINT -> Icons.Filled.Slideshow
    FileCategory.ARCHIVE -> Icons.Filled.FolderZip
    FileCategory.APK -> Icons.Filled.Android
    else -> Icons.Filled.FolderOpen
}

/** Rounded-square tinted icon — the signature tile of the new design. */
@Composable
fun TintIconBox(
    icon: ImageVector,
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 42.dp,
    corner: Dp = 13.dp
) {
    Box(
        modifier
            .size(size)
            .background(color.copy(alpha = 0.15f), RoundedCornerShape(corner)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(size * 0.52f)
        )
    }
}

@Composable
fun ModernSectionHeader(
    title: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f)
        )
        if (actionLabel != null && onAction != null) {
            TextButton(onClick = onAction) {
                Text(actionLabel, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
fun GradientButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(50),
        colors = ButtonDefaults.buttonColors(containerColor = Ui.violet),
        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 10.dp),
        modifier = modifier
    ) {
        Text(text, fontWeight = FontWeight.SemiBold)
    }
}
