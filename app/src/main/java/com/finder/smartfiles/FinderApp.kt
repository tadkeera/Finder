package com.finder.smartfiles

import android.app.Application
import com.finder.smartfiles.core.util.StorageSnapshot
import com.finder.smartfiles.data.AppContainer

class FinderApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // Build ONE in-memory snapshot at startup so every list/search is instant.
        StorageSnapshot.warmUp()
    }
}
