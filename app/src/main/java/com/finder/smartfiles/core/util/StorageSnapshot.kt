package com.finder.smartfiles.core.util

import com.finder.smartfiles.data.model.CategoryCount
import com.finder.smartfiles.data.model.FileCategory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File

/** One lightweight in-memory record — no database, no IPC. */
data class SnapEntry(
    val name: String,
    val path: String,
    val size: Long,
    val dateModified: Long,
    val mimeType: String,
    val category: FileCategory
)

sealed interface SnapState {
    data object Loading : SnapState
    data class Ready(val entries: List<SnapEntry>) : SnapState
}

/**
 * ONE in-memory snapshot of the phone's files, built by a single filesystem
 * walk and reused for every list, count and name search — so tapping a
 * category or typing a query is instant (no re-scan, no database, no
 * background work; ~20 MB RAM at most).
 *
 * The snapshot is kept fresh surgically: [remove] drops deleted files at
 * once; [invalidate] triggers one rebuild (used by pull-to-refresh).
 */
object StorageSnapshot {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow<SnapState>(SnapState.Loading)
    val state: StateFlow<SnapState> = _state.asStateFlow()

    @Volatile
    private var building = false

    /** Fire-and-forget: starts one scan right away (called at app start). */
    fun warmUp() = ensure()

    /** Build the snapshot if missing. Never runs two walks at once. */
    fun ensure() {
        if (_state.value is SnapState.Ready || building) return
        building = true
        scope.launch {
            val entries = ArrayList<SnapEntry>(1 shl 16)
            runCatching {
                StorageAccess.walkStorage(maxFiles = 150_000) { f ->
                    val mime = StorageAccess.guessMime(f.name)
                    val ext = f.name.substringAfterLast('.', "")
                    entries.add(
                        SnapEntry(
                            name = f.name,
                            path = f.absolutePath,
                            size = f.length(),
                            dateModified = f.lastModified(),
                            mimeType = mime,
                            category = FileClassifier.classify(f.name, mime, ext)
                        )
                    )
                }
            }
            _state.value = SnapState.Ready(entries)
            building = false
        }
    }

    /** Full rebuild (pull-to-refresh / big changes). */
    fun invalidate() {
        _state.value = SnapState.Loading
        building = false
        ensure()
    }

    /** Instant surgical update after a delete — no rescan needed. */
    fun remove(path: String) {
        val cur = _state.value
        if (cur is SnapState.Ready) {
            _state.value = SnapState.Ready(cur.entries.filterNot { it.path == path })
        }
    }

    /** Suspend until the snapshot is ready; returns the entries. */
    suspend fun awaitReady(): List<SnapEntry> {
        ensure()
        val s = _state.first { it is SnapState.Ready }
        return (s as SnapState.Ready).entries
    }

    /** Instant name search over the snapshot. */
    fun searchNames(query: String, limit: Int = 1000): List<SnapEntry> {
        val cur = _state.value as? SnapState.Ready ?: return emptyList()
        val q = TextNormalizer.normalize(query.trim())
        if (q.isBlank()) return emptyList()
        return cur.entries.asSequence()
            .mapNotNull { e ->
                val n = TextNormalizer.normalize(e.name)
                val idx = n.indexOf(q)
                if (idx < 0) return@mapNotNull null
                val score = when {
                    idx == 0 -> 3.0
                    n.getOrNull(idx - 1) == ' ' || n.getOrNull(idx - 1) == '-' || n.getOrNull(idx - 1) == '_' -> 2.0
                    else -> 1.0
                }
                e to score
            }
            .sortedWith(compareByDescending<Pair<SnapEntry, Double>> { it.second }
                .thenByDescending { it.first.dateModified })
            .take(limit)
            .map { it.first }
            .toList()
    }

    /** Instant category filter over the snapshot. */
    fun byCategory(category: FileCategory, limit: Int = 500): List<SnapEntry> {
        val cur = _state.value as? SnapState.Ready ?: return emptyList()
        return cur.entries.asSequence()
            .filter { it.category == category }
            .sortedByDescending { it.dateModified }
            .take(limit)
            .toList()
    }

    /** Instant per-category counts. */
    fun counts(): List<CategoryCount> {
        val cur = _state.value as? SnapState.Ready ?: return emptyList()
        val map = HashMap<FileCategory, Pair<Int, Long>>()
        for (e in cur.entries) {
            val (c, s) = map[e.category] ?: Pair(0, 0L)
            map[e.category] = Pair(c + 1, s + e.size)
        }
        return FileCategory.entries.map { cat ->
            val (c, s) = map[cat] ?: Pair(0, 0L)
            CategoryCount(cat.name, c, s)
        }
    }

    /** Instant most-recent files. */
    fun recent(limit: Int): List<SnapEntry> {
        val cur = _state.value as? SnapState.Ready ?: return emptyList()
        return cur.entries.sortedByDescending { it.dateModified }.take(limit)
    }
}
