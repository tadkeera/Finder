package com.finder.smartfiles

import android.app.Application
import com.finder.smartfiles.data.AppContainer
import com.finder.smartfiles.indexing.IndexingWorker

class FinderApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // Battery-conscious periodic incremental indexing (every 6h).
        IndexingWorker.schedulePeriodic(this)
    }
}
