package com.finder.smartfiles.ui.home

import android.app.Application
import android.os.Environment
import android.os.StatFs
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.finder.smartfiles.FinderApp
import com.finder.smartfiles.data.db.CategoryCount
import com.finder.smartfiles.data.model.IndexProgress
import com.finder.smartfiles.indexing.IndexingProgressTracker
import com.finder.smartfiles.indexing.IndexingService
import com.finder.smartfiles.indexing.IndexingWorker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

data class DashboardState(
    val totalStorage: Long = 0,
    val usedStorage: Long = 0,
    val freeStorage: Long = 0,
    val fileCount: Int = 0,
    val folderCount: Int = 0,
    val indexedBytes: Long = 0,
    val categories: List<CategoryCount> = emptyList(),
    val lastScanAt: Long? = null,
    val loading: Boolean = true
)

class HomeViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as FinderApp).container
    private val db = container.database

    private val _state = MutableStateFlow(DashboardState())
    val state: StateFlow<DashboardState> = _state
    val progress: StateFlow<IndexProgress> = IndexingProgressTracker.state

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            val stat = StatFs(Environment.getExternalStorageDirectory().absolutePath)
            val total = stat.totalBytes
            val free = stat.availableBytes
            val lastScan = db.indexStateDao().get(IndexingService.KEY_LAST_SCAN)?.toLongOrNull()
            _state.value = DashboardState(
                totalStorage = total,
                usedStorage = total - free,
                freeStorage = free,
                fileCount = db.fileDao().fileCount(),
                folderCount = db.fileDao().folderCount(),
                indexedBytes = db.fileDao().totalFileBytes() ?: 0L,
                categories = db.fileDao().categoryCounts(),
                lastScanAt = lastScan,
                loading = false
            )
        }
    }

    /**
     * Called when storage access becomes available (banner dismissed):
     * refresh stats and — on first run only — start indexing automatically.
     */
    fun onStorageAccessAvailable() {
        viewModelScope.launch {
            val lastScan = db.indexStateDao().get(IndexingService.KEY_LAST_SCAN)
            _state.value = _state.value.copy(lastScanAt = lastScan?.toLongOrNull())
            if (lastScan == null && !IndexingProgressTracker.state.value.isRunning) {
                reindex(full = true)
            }
        }
    }

    fun reindex(full: Boolean = true) {
        IndexingWorker.enqueueNow(getApplication(), fullScan = full)
    }
}
