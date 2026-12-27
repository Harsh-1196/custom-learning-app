package com.dailysignal.app

import com.dailysignal.app.data.model.LearningTrack
import com.dailysignal.app.data.model.LessonItem
import com.dailysignal.app.domain.ZeroBacklogEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ZeroBacklogEngineTest {

    private fun sampleTrack(
        count: Int = 4,
        currentIndex: Int = 0,
        completedOnDate: String? = null,
        isPaused: Boolean = false,
    ): LearningTrack {
        val lessons = (0 until count).map { idx ->
            LessonItem(
                id = "lesson-$idx",
                trackId = "llm-inference",
                orderIndex = idx,
                title = "Lesson ${idx + 1}",
                sourceUrl = "https://example.org/lesson-$idx",
                verbatimBodyMd = "# Lesson ${idx + 1}\n\nVerbatim body.",
                contentSha256 = "0".repeat(64),
                readTimeMin = 5,
            )
        }
        return LearningTrack(
            id = "llm-inference",
            title = "LLM Inference Engineering",
            sourceRepoOrUrl = "https://github.com/amitshekhariitbhu/llm-inference-engineering",
            currentIndex = currentIndex,
            completedOnDate = completedOnDate,
            isPaused = isPaused,
            lessons = lessons,
        )
    }

    @Test
    fun rolloverAdvancesOnlyWhenPreviousDayCompleted() {
        val tracks = listOf(sampleTrack(currentIndex = 1, completedOnDate = "2026-12-26"))
        val rolled = ZeroBacklogEngine.evaluateDateRollover(
            tracks = tracks,
            lastEvaluatedDate = "2026-12-26",
            today = "2026-12-27",
        )
        assertEquals(2, rolled.first().currentIndex)
        assertNull(rolled.first().completedOnDate)
    }

    @Test
    fun skippedDaysNeverStackBacklog() {
        val tracks = listOf(sampleTrack(currentIndex = 1, completedOnDate = null))
        val rolled = ZeroBacklogEngine.evaluateDateRollover(
            tracks = tracks,
            lastEvaluatedDate = "2026-12-22",
            today = "2026-12-27",
        )
        assertEquals(1, rolled.first().currentIndex)
        assertNull(rolled.first().completedOnDate)
    }

    @Test
    fun sameDayCheckDoesNotAdvanceAndUncheckUndoes() {
        val initial = sampleTrack(currentIndex = 0, completedOnDate = null)
        val checked = ZeroBacklogEngine.toggleLessonCompleteToday(initial, "2026-12-27")
        assertEquals(0, checked.currentIndex)
        assertEquals("2026-12-27", checked.completedOnDate)
        assertTrue(ZeroBacklogEngine.isCompletedToday(checked, "2026-12-27"))

        // Same-day rollover evaluation must not advance
        val sameDay = ZeroBacklogEngine.evaluateDateRollover(
            tracks = listOf(checked),
            lastEvaluatedDate = "2026-12-27",
            today = "2026-12-27",
        )
        assertEquals(0, sameDay.first().currentIndex)

        // Same-day undo clears completion cleanly
        val unchecked = ZeroBacklogEngine.toggleLessonCompleteToday(checked, "2026-12-27")
        assertEquals(0, unchecked.currentIndex)
        assertNull(unchecked.completedOnDate)
        assertFalse(ZeroBacklogEngine.isCompletedToday(unchecked, "2026-12-27"))
    }

    @Test
    fun pausedTrackDoesNotAdvanceOnRollover() {
        val paused = sampleTrack(
            currentIndex = 1,
            completedOnDate = "2026-12-26",
            isPaused = true,
        )
        val rolled = ZeroBacklogEngine.evaluateDateRollover(
            tracks = listOf(paused),
            lastEvaluatedDate = "2026-12-26",
            today = "2026-12-27",
        )
        assertEquals(1, rolled.first().currentIndex)
        assertEquals("2026-12-26", rolled.first().completedOnDate)
    }

    @Test
    fun finalLessonStaysWithinBounds() {
        val done = sampleTrack(count = 3, currentIndex = 2, completedOnDate = "2026-12-26")
        val rolled = ZeroBacklogEngine.evaluateDateRollover(
            tracks = listOf(done),
            lastEvaluatedDate = "2026-12-26",
            today = "2026-12-27",
        )
        assertEquals(2, rolled.first().currentIndex)
        assertTrue(ZeroBacklogEngine.isAllLessonsCompleted(rolled.first()))
        assertEquals(1f, ZeroBacklogEngine.progressFraction(rolled.first()), 0.001f)
    }

    @Test
    fun voluntaryNextAndPreviousNavigationRespectsBounds() {
        val start = sampleTrack(count = 3, currentIndex = 0, completedOnDate = "2026-12-27")
        val next = ZeroBacklogEngine.advanceToNextLesson(start)
        assertEquals(1, next.currentIndex)
        assertNull(next.completedOnDate)

        val end = ZeroBacklogEngine.advanceToNextLesson(next)
        assertEquals(2, end.currentIndex)
        // Clamped safely at final lesson
        assertEquals(2, ZeroBacklogEngine.advanceToNextLesson(end).currentIndex)

        val back = ZeroBacklogEngine.goToPreviousLesson(end)
        assertEquals(1, back.currentIndex)
        val backToStart = ZeroBacklogEngine.goToPreviousLesson(back)
        assertEquals(0, backToStart.currentIndex)
        // Clamped safely at index 0
        assertEquals(0, ZeroBacklogEngine.goToPreviousLesson(backToStart).currentIndex)
    }
}
