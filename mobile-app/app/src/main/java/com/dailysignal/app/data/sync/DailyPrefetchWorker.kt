package com.dailysignal.app.data.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.dailysignal.app.DailySignalApplication
import com.dailysignal.app.domain.EditionSyncController
import com.dailysignal.app.domain.SyncOutcome
import java.time.LocalDate

/**
 * Silent background pre-fetch worker pulling static `daily_edition.json` & `syllabus.json`
 * from GitHub Pages ahead of morning hero reveal.
 */
class DailyPrefetchWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? DailySignalApplication ?: return Result.success()
        val repository = app.repository
        val syncController = app.syncController

        repository.initializeIfNeeded(LocalDate.now().toString())
        val baseUrl = repository.preferences.value.feedBaseUrl
        if (baseUrl.isBlank()) {
            return Result.success()
        }

        return when (
            syncController.syncNow(
                baseUrl = baseUrl,
                timeoutMs = EditionSyncController.BACKGROUND_SYNC_TIMEOUT_MS,
            )
        ) {
            SyncOutcome.SYNCED, SyncOutcome.SKIPPED_NO_URL -> Result.success()
            SyncOutcome.OFFLINE_FALLBACK -> {
                if (runAttemptCount < MAX_RETRY_ATTEMPTS) Result.retry() else Result.success()
            }
        }
    }

    companion object {
        private const val MAX_RETRY_ATTEMPTS = 2
    }
}
