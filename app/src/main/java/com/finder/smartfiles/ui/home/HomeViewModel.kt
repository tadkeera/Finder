package com.finder.smartfiles.ui.home

import android.app.Application
import android.content.ContentUris
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.finder.smartfiles.FinderApp
import com.finder.smartfiles.core.util.Trash
import com.finder.smartfiles.data.model.CategoryCount
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

data class RecentFile(
    val name: String,
    val path: String,
    val uri: String,
    val mimeType: String,
    val size: Long,
    val dateModified: Long
)

data class HomeUiState(
    val totalStorage: Long = 0,
    val usedStorage: Long = 0,
    val freeStorage: Long = 0,
    val categories: List<CategoryCount> = emptyList(),
    val recent: List<RecentFile> = emptyList(),
    val trashCount: Int = 0,
    val loading: Boolean = true
)

/** Home stats — StatFs + MediaStore counts. Zero indexing, zero background work. */
class HomeViewModel(app: Application) : AndroidViewModel(app) {

    private val _state = MutableStateFlow(HomeUiState())
    val state: StateFlow<HomeUiState> = _state

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch(Dispatchers.IO) {
            _state.value = _state.value.copy(loading = true)
            val stat = runCatching {
                val fs = StatFs(Environment.getExternalStorageDirectory().path)
                val total = fs.totalBytes
                val free = fs.availableBytes
                Triple(total, total - free, free)
            }.getOrDefault(Triple(0L, 0L, 0L))

            fun query(selection: String): Pair<Int, Long> = runCatching {
                var count = 0
                var size = 0L
                getApplication<Application>().contentResolver.query(
                    MediaStore.Files.getContentUri("external"),
                    arrayOf(MediaStore.Files.FileColumns.SIZE),
                    selection, null, null
                )?.use { c ->
                    val sizeCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
                    while (c.moveToNext()) {
                        count++
                        size += c.getLong(sizeCol)
                    }
                }
                Pair(count, size)
            }.getOrDefault(Pair(0, 0L))

            fun cat(name: String, selection: String): CategoryCount {
                val (c, s) = query(selection)
                return CategoryCount(name, c, s)
            }

            val categories = listOf(
                cat("IMAGE", "mime_type LIKE 'image/%'"),
                cat("VIDEO", "mime_type LIKE 'video/%'"),
                cat("AUDIO", "mime_type LIKE 'audio/%'"),
                cat("PDF", "mime_type = 'application/pdf'"),
                cat("WORD", "mime_type LIKE '%wordprocessingml%' OR mime_type = 'application/msword'"),
                cat("EXCEL", "mime_type LIKE '%spreadsheetml%' OR mime_type = 'application/vnd.ms-excel'"),
                cat("POWERPOINT", "mime_type LIKE '%presentationml%' OR mime_type = 'application/vnd.ms-powerpoint'"),
                cat("TEXT", "mime_type LIKE 'text/%'"),
                cat("ARCHIVE", "mime_type LIKE '%zip%' OR mime_type LIKE '%rar%' OR mime_type LIKE '%compressed%'"),
                cat("APK", "mime_type = 'application/vnd.android.package-archive'")
            )

            val recent = loadRecent()
            val trashCount = runCatching { Trash.list(getApplication()).size }.getOrDefault(0)

            _state.value = HomeUiState(
                totalStorage = stat.first,
                usedStorage = stat.second,
                freeStorage = stat.third,
                categories = categories,
                recent = recent,
                trashCount = trashCount,
                loading = false
            )
        }
    }

    private fun loadRecent(): List<RecentFile> = runCatching {
        val out = ArrayList<RecentFile>()
        getApplication<Application>().contentResolver.query(
            MediaStore.Files.getContentUri("external"),
            arrayOf(
                MediaStore.Files.FileColumns._ID,
                MediaStore.Files.FileColumns.DATA,
                MediaStore.Files.FileColumns.DISPLAY_NAME,
                MediaStore.Files.FileColumns.SIZE,
                MediaStore.Files.FileColumns.DATE_MODIFIED,
                MediaStore.Files.FileColumns.MIME_TYPE
            ),
            "mime_type IS NOT NULL", null,
            MediaStore.Files.FileColumns.DATE_MODIFIED + " DESC LIMIT 8"
        )?.use { c ->
            val idCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
            val dataCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATA)
            val nameCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
            val sizeCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
            val dateCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_MODIFIED)
            val mimeCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MIME_TYPE)
            while (c.moveToNext() && out.size < 8) {
                val path = c.getString(dataCol) ?: continue
                out += RecentFile(
                    name = c.getString(nameCol) ?: path.substringAfterLast('/'),
                    path = path,
                    uri = ContentUris.withAppendedId(
                        MediaStore.Files.getContentUri("external"), c.getLong(idCol)
                    ).toString(),
                    mimeType = c.getString(mimeCol) ?: "application/octet-stream",
                    size = c.getLong(sizeCol),
                    dateModified = c.getLong(dateCol) * 1000
                )
            }
        }
        out
    }.getOrDefault(emptyList())
}
