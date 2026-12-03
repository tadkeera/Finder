package com.finder.smartfiles.ui.home

import android.app.Application
import android.os.Environment
import android.os.StatFs
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.finder.smartfiles.core.util.FileClassifier
import com.finder.smartfiles.core.util.StorageAccess
import com.finder.smartfiles.core.util.Trash
import com.finder.smartfiles.data.model.CategoryCount
import com.finder.smartfiles.data.model.FileCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File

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
 * Home stats via DIRECT filesystem walk (file-manager style) + StatFs.
 * Works with All-Files access alone — no MediaStore, no index.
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

            val countMap = HashMap<FileCategory, Pair<Int, Long>>()
            val allFiles = ArrayList<RecentFile>()

            runCatching {
                StorageAccess.walkStorage { f ->
                    val cat = FileClassifier.classify(
                        f.name,
                        StorageAccess.guessMime(f.name),
                        f.name.substringAfterLast('.', "")
                    )
                    val cur = countMap[cat] ?: Pair(0, 0L)
                    countMap[cat] = Pair(cur.first + 1, cur.second + f.length())
                    allFiles.add(
                        RecentFile(
                            name = f.name,
                            path = f.absolutePath,
                            uri = android.net.Uri.fromFile(f).toString(),
                            mimeType = StorageAccess.guessMime(f.name),
                            size = f.length(),
                            dateModified = f.lastModified()
                        )
                    )
                }
            }

            val categories = FileCategory.entries.map { cat ->
                val (c, s) = countMap[cat] ?: Pair(0, 0L)
                CategoryCount(cat.name, c, s)
            }
            val recent = allFiles.sortedByDescending { it.dateModified }.take(8)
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
}
