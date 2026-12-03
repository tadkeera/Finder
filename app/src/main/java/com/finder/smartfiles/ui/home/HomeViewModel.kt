package com.finder.smartfiles.ui.home

import android.app.Application
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.finder.smartfiles.FinderApp
import com.finder.smartfiles.core.util.Trash
import com.finder.smartfiles.data.db.CategoryCount
import com.finder.smartfiles.data.model.IndexProgress
import com.finder.smartfiles.indexing.IndexingProgressTracker
import com.finder.smartfiles.indexing.IndexingService
import com.finder.smartfiles.indexing.IndexingWorker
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
    val lastScanAt: Long? = null,
    val loading: Boolean = true
)

class HomeViewModel(app: Application) : AndroidViewModel(app) {

    private val container = (getApplication<Application>() as FinderApp).container
    private val db = container.database

    private val _state = MutableStateFlow(HomeUiState())
    val state: StateFlow<HomeUiState> = _state
    val progress: StateFlow<IndexProgress> = IndexingProgressTracker.state

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true)
            val stat = runCatching {
                val fs = StatFs(Environment.getExternalStorageDirectory().absolutePath)
                val total = fs.totalBytes
                val free = fs.availableBytes
                Pair(total, free)
            }.getOrDefault(Pair(0L, 0L))

            val counts = runCatching { db.fileDao().categoryCounts() }.getOrDefault(emptyList())
            val lastScan = runCatching {
                db.indexStateDao().get(IndexingService.KEY_LAST_SCAN)?.toLongOrNull()
            }.getOrNull()

            val recent = loadRecent()
            val trashCount = runCatching {
                withContext2 { Trash.list(getApplication()).size }
            }.getOrDefault(0)

            _state.value = HomeUiState(
                totalStorage = stat.first,
                usedStorage = stat.first - stat.second,
                freeStorage = stat.second,
                categories = counts,
                recent = recent,
                trashCount = trashCount,
                lastScanAt = lastScan,
                loading = false
            )
        }
    }

    private suspend fun <T> withContext2(block: suspend () -> T): T =
        kotlinx.coroutines.withContext(Dispatchers.IO) { block() }

    private fun loadRecent(): List<RecentFile> = runCatching {
        val out = ArrayList<RecentFile>()
        getApplication<Application>().contentResolver.query(
            MediaStore.Files.getContentUri("external"),
            arrayOf(
                MediaStore.Files.FileColumns.DATA,
                MediaStore.Files.FileColumns.DISPLAY_NAME,
                MediaStore.Files.FileColumns.SIZE,
                MediaStore.Files.FileColumns.DATE_MODIFIED,
                MediaStore.Files.FileColumns.MIME_TYPE,
                MediaStore.Files.FileColumns._ID
            ),
            "mime_type IS NOT NULL", null,
            MediaStore.Files.FileColumns.DATE_MODIFIED + " DESC LIMIT 8"
        )?.use { c ->
            val dataCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATA)
            val nameCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
            val sizeCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
            val dateCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_MODIFIED)
            val mimeCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MIME_TYPE)
            val idCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
            while (c.moveToNext() && out.size < 8) {
                val path = c.getString(dataCol) ?: continue
                out += RecentFile(
                    name = c.getString(nameCol) ?: path.substringAfterLast('/'),
                    path = path,
                    uri = android.content.ContentUris.withAppendedId(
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

    fun reindex(full: Boolean = true) {
        IndexingWorker.enqueueNow(getApplication(), fullScan = full)
    }
}
