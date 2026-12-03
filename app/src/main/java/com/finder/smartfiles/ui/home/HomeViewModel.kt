package com.finder.smartfiles.ui.home

import android.app.Application
import android.os.Environment
import android.os.StatFs
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.finder.smartfiles.core.util.SnapState
import com.finder.smartfiles.core.util.StorageAccess
import com.finder.smartfiles.core.util.StorageSnapshot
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

/**
 * Home stats from the shared in-memory snapshot — instant after the single
 * startup scan. StatFs + snapshot only; zero re-scans, zero background work.
 */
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

            val entries = StorageSnapshot.awaitReady()

            val categories = StorageSnapshot.counts()
            val recent = entries
                .sortedByDescending { it.dateModified }
                .take(8)
                .map {
                    RecentFile(
                        name = it.name,
                        path = it.path,
                        uri = android.net.Uri.fromFile(java.io.File(it.path)).toString(),
                        mimeType = it.mimeType,
                        size = it.size,
                        dateModified = it.dateModified
                    )
                }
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

    /** Force a fresh single scan (pull-to-refresh style). */
    fun rescan() {
        viewModelScope.launch(Dispatchers.IO) {
            StorageSnapshot.invalidate()
            refresh()
        }
    }
}
