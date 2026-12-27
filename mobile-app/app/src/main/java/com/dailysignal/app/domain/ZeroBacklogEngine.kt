package com.dailysignal.app.domain

import com.dailysignal.app.data.model.LearningTrack
import java.time.LocalDate

/**
 * Pure-Kotlin zero-backlog state machine enforcing docs/SPEC.md Section 6.2.
 *
 * Invariants:
 * 1. Checking off a lesson today NEVER immediately advances `currentIndex`.
 * 2. Advancement happens strictly on date rollover (`today > completedOnDate`).
 * 3. Missed/skipped days NEVER stack into a backlog queue.
 * 4. Same-day check/uncheck cleanly undoes completion (`completedOnDate = null`).
 * 5. Paused tracks never advance on date rollover.
 */
object ZeroBacklogEngine {

    fun evaluateDateRollover(
        tracks: List<LearningTrack>,
        lastEvaluatedDate: String?,
        today: String,
    ): List<LearningTrack> {
        val todayDate = runCatching { LocalDate.parse(today) }.getOrNull() ?: return tracks
        if (lastEvaluatedDate != null) {
            val lastDate = runCatching { LocalDate.parse(lastEvaluatedDate) }.getOrNull()
            if (lastDate != null && !todayDate.isAfter(lastDate)) {
                return tracks
            }
        }

        return tracks.map { track ->
            if (track.isPaused || track.lessons.isEmpty()) {
                return@map track
            }
            val completedRaw = track.completedOnDate
            if (completedRaw == null) {
                // Skipped day(s): hold the exact same lesson. Zero backlog created.
                track
            } else {
                val completedDate = runCatching { LocalDate.parse(completedRaw) }.getOrNull()
                if (completedDate != null && completedDate.isBefore(todayDate)) {
                    if (track.currentIndex < track.lessons.lastIndex) {
                        track.copy(
                            currentIndex = track.currentIndex + 1,
                            completedOnDate = null,
                        )
                    } else {
                        // Already finished the final lesson; stay safely on lastIndex.
                        track
                    }
                } else {
                    track
                }
            }
        }
    }

    fun toggleLessonCompleteToday(track: LearningTrack, today: String): LearningTrack {
        return if (track.completedOnDate == today) {
            track.copy(completedOnDate = null)
        } else {
            track.copy(completedOnDate = today)
        }
    }

    fun toggleTrackPaused(track: LearningTrack): LearningTrack {
        return track.copy(isPaused = !track.isPaused)
    }

    /** Voluntary forward navigation when the user wants to read the next lesson immediately. */
    fun advanceToNextLesson(track: LearningTrack): LearningTrack {
        if (track.lessons.isEmpty() || track.currentIndex >= track.lessons.lastIndex) {
            return track
        }
        return track.copy(
            currentIndex = track.currentIndex + 1,
            completedOnDate = null,
        )
    }

    /** Voluntary backward navigation to revisit the previous lesson in the series. */
    fun goToPreviousLesson(track: LearningTrack): LearningTrack {
        if (track.lessons.isEmpty() || track.currentIndex <= 0) {
            return track
        }
        return track.copy(
            currentIndex = track.currentIndex - 1,
            completedOnDate = null,
        )
    }

    fun isCompletedToday(track: LearningTrack, today: String): Boolean {
        return track.completedOnDate == today
    }

    fun isAllLessonsCompleted(track: LearningTrack): Boolean {
        return track.lessons.isNotEmpty() &&
            track.currentIndex >= track.lessons.lastIndex &&
            track.completedOnDate != null
    }

    fun completedLessonCount(track: LearningTrack): Int {
        if (track.lessons.isEmpty()) return 0
        val bonus = if (track.completedOnDate != null) 1 else 0
        return (track.currentIndex + bonus).coerceIn(0, track.lessons.size)
    }

    fun progressFraction(track: LearningTrack): Float {
        if (track.lessons.isEmpty()) return 0f
        return completedLessonCount(track).toFloat() / track.lessons.size.toFloat()
    }
}
