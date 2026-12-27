package com.dailysignal.app

import android.app.Application
import com.dailysignal.app.data.local.LocalSignalRepository
import com.dailysignal.app.data.remote.HttpStaticFeedFetcher
import com.dailysignal.app.data.sync.PrefetchScheduler
import com.dailysignal.app.domain.EditionSyncController

class DailySignalApplication : Application() {

    val repository: LocalSignalRepository by lazy {
        LocalSignalRepository(this)
    }

    val syncController: EditionSyncController by lazy {
        EditionSyncController(repository, HttpStaticFeedFetcher())
    }

    override fun onCreate() {
        super.onCreate()
        PrefetchScheduler.schedulePeriodicPrefetch(this)
    }
}
