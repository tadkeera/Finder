package com.finder.smartfiles.ui.viewer

import android.content.Intent
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.finder.smartfiles.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private val IMAGE_EXT = setOf("jpg", "jpeg", "png", "webp", "bmp", "gif", "heic", "heif")

/**
 * Full-screen image viewer: pinch zoom, double-tap zoom, pan,
 * quick share, previous/next within the folder.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImageViewerScreen(path: String?, onBack: () -> Unit = {}) {
    val context = LocalContext.current
    var currentPath by remember { mutableStateOf(path ?: "") }
    var bitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var siblings by remember { mutableStateOf<List<File>>(emptyList()) }
    var index by remember { mutableStateOf(-1) }
    var scale by remember { mutableStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    LaunchedEffect(currentPath) {
        scale = 1f
        offset = Offset.Zero
        bitmap = null
        withContext(Dispatchers.IO) {
            val file = File(currentPath)
            bitmap = runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(currentPath, bounds)
                var sample = 1
                while (bounds.outWidth / (sample * 2) >= 1280 || bounds.outHeight / (sample * 2) >= 1280) {
                    sample *= 2
                }
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                BitmapFactory.decodeFile(currentPath, opts)?.asImageBitmap()
            }.getOrNull()
            siblings = file.parentFile?.listFiles()
                ?.filter { it.isFile && it.name.substringAfterLast('.', "").lowercase() in IMAGE_EXT }
                ?.sortedBy { it.name.lowercase() }
                ?: emptyList()
            index = siblings.indexOfFirst { it.absolutePath == currentPath }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        File(currentPath).name,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back))
                    }
                },
                actions = {
                    IconButton(onClick = {
                        runCatching {
                            val uri = FileProvider.getUriForFile(
                                context, context.packageName + ".fileprovider", File(currentPath)
                            )
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "image/*"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(
                                Intent.createChooser(intent, null)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    }) {
                        Icon(Icons.Filled.Share, stringResource(R.string.viewer_share))
                    }
                }
            )
        }
    ) { padding ->
        Box(
            Modifier
                .padding(padding)
                .fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            val bmp = bitmap
            if (bmp == null) {
                CircularProgressIndicator()
            } else {
                Image(
                    bitmap = bmp,
                    contentDescription = File(currentPath).name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(currentPath) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val newScale = (scale * zoom).coerceIn(1f, 6f)
                                scale = newScale
                                if (newScale > 1f) {
                                    val maxX = size.width * (newScale - 1f) / 2f
                                    val maxY = size.height * (newScale - 1f) / 2f
                                    offset = Offset(
                                        (offset.x + pan.x).coerceIn(-maxX, maxX),
                                        (offset.y + pan.y).coerceIn(-maxY, maxY)
                                    )
                                } else {
                                    offset = Offset.Zero
                                }
                            }
                        }
                        .pointerInput(currentPath) {
                            detectTapGestures(
                                onDoubleTap = {
                                    if (scale > 1f) {
                                        scale = 1f
                                        offset = Offset.Zero
                                    } else {
                                        scale = 2.5f
                                    }
                                }
                            )
                        }
                        .graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = offset.x,
                            translationY = offset.y
                        )
                )
            }

            // Previous / next navigation
            Row(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalButton(
                    onClick = {
                        if (index > 0) currentPath = siblings[index - 1].absolutePath
                    },
                    enabled = index > 0
                ) {
                    Text(stringResource(R.string.viewer_prev))
                }
                Text(
                    if (index >= 0) "${index + 1} / ${siblings.size}" else "",
                    style = MaterialTheme.typography.labelLarge
                )
                FilledTonalButton(
                    onClick = {
                        if (index in 0 until siblings.size - 1) currentPath = siblings[index + 1].absolutePath
                    },
                    enabled = index in 0 until siblings.size - 1
                ) {
                    Text(stringResource(R.string.viewer_next))
                }
            }
        }
    }
}
