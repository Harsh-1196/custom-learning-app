package com.dailysignal.app.domain

import com.dailysignal.app.data.local.SignalRepository
import com.dailysignal.app.data.model.EditionStatus
import com.dailysignal.app.data.remote.FeedFetcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

enum class SyncOutcome {
    SYNCED,
    OFFLINE_FALLBACK,
    SKIPPED_NO_URL,
}

/**
 * Coordinates static JSON pre-fetch with strict timeout and silent fallback.
 *
 * Implements docs/SPEC.md Section 6.1:
 * - Instant Hero Reveal (<100ms, 0 network calls) when today's edition is already READY.
 * - Hard 3-second timeout when unready/stale, falling back silently to cached/evergreen data.
 */
class EditionSyncController(
    private val repository: SignalRepository,
    private val fetcher: FeedFetcher,
) {

    suspend fun syncNow(
        baseUrl: String,
        timeoutMs: Long = LIVE_FALLBACK_TIMEOUT_MS,
    ): SyncOutcome {
        val trimmed = baseUrl.trim()
        if (trimmed.isEmpty()) return SyncOutcome.SKIPPED_NO_URL

        val safeTimeoutMs = timeoutMs.coerceAtLeast(100L)
        val deadlineMs = System.currentTimeMillis() + safeTimeoutMs

        val fetchedEdition = try {
            withTimeoutOrNull(safeTimeoutMs) {
                fetcher.fetchDailyEdition(trimmed, safeTimeoutMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        } ?: return SyncOutcome.OFFLINE_FALLBACK

        // Persist the valid edition immediately so a slow syllabus fetch never discards it.
        repository.upsertEdition(fetchedEdition)
        repository.updatePreferences { it.copy(lastSyncEpochMs = System.currentTimeMillis()) }

        val remainingMs = (deadlineMs - System.currentTimeMillis()).coerceAtLeast(0L)
        if (remainingMs >= 250L) {
            val fetchedPool = try {
                withTimeoutOrNull(remainingMs) {
                    fetcher.fetchEditionsPool(trimmed, remainingMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }
            fetchedPool?.let { pool -> repository.upsertEditionsPool(pool) }
        }

        val remainingForSyllabusMs = (deadlineMs - System.currentTimeMillis()).coerceAtLeast(0L)
        if (remainingForSyllabusMs >= 250L) {
            val fetchedSyllabus = try {
                withTimeoutOrNull(remainingForSyllabusMs) {
                    fetcher.fetchSyllabus(trimmed, remainingForSyllabusMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }
            fetchedSyllabus?.let { syllabus -> repository.upsertSyllabus(syllabus) }
        }
        return SyncOutcome.SYNCED
    }

    /**
     * Refresh the remote pool & syllabus in the background WITHOUT overwriting the user's
     * currently visible rotated edition on the same day.
     */
    suspend fun syncPoolIfNewer(
        baseUrl: String,
        timeoutMs: Long = LIVE_FALLBACK_TIMEOUT_MS,
    ): SyncOutcome {
        val trimmed = baseUrl.trim()
        if (trimmed.isEmpty()) return SyncOutcome.SKIPPED_NO_URL

        val safeTimeoutMs = timeoutMs.coerceAtLeast(100L)
        val deadlineMs = System.currentTimeMillis() + safeTimeoutMs
        val fetchedPool = try {
            withTimeoutOrNull(safeTimeoutMs) {
                fetcher.fetchEditionsPool(trimmed, safeTimeoutMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        } ?: return SyncOutcome.OFFLINE_FALLBACK

        if (fetchedPool.dateKey != repository.currentPoolDateKey()) {
            repository.upsertEditionsPool(fetchedPool)
        }
        repository.updatePreferences { it.copy(lastSyncEpochMs = System.currentTimeMillis()) }

        val remainingMs = (deadlineMs - System.currentTimeMillis()).coerceAtLeast(0L)
        if (remainingMs >= 250L) {
            val fetchedSyllabus = try {
                withTimeoutOrNull(remainingMs) {
                    fetcher.fetchSyllabus(trimmed, remainingMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }
            fetchedSyllabus?.let { syllabus -> repository.upsertSyllabus(syllabus) }
        }
        return SyncOutcome.SYNCED
    }

    suspend fun revealOrFetchWithFallback(
        today: String,
        baseUrl: String,
        timeoutMs: Long = LIVE_FALLBACK_TIMEOUT_MS,
    ): SyncOutcome {
        val current = repository.edition.value
        val hasBaseUrl = baseUrl.trim().isNotEmpty()
        // Instant Hero Reveal (<100ms, 0 network calls) when today's edition is READY
        // or when no remote feed URL is configured.
        if (current != null &&
            current.dateKey == today &&
            (current.status == EditionStatus.READY || !hasBaseUrl)
        ) {
            repository.revealTodayEdition()
            return SyncOutcome.SYNCED
        }

        // Unready or stale: attempt fast bounded sync with hard 3-second ceiling.
        val outcome = syncNow(baseUrl, timeoutMs = timeoutMs)
        // Always reveal cleanly using updated, cached, or evergreen local data.
        repository.revealTodayEdition()
        return outcome
    }

    companion object {
        const val LIVE_FALLBACK_TIMEOUT_MS = 3_000L
        const val BACKGROUND_SYNC_TIMEOUT_MS = 8_000L
    }
}
