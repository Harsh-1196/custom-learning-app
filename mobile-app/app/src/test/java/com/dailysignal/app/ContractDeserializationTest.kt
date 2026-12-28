package com.dailysignal.app

import com.dailysignal.app.data.model.ArticleSlot
import com.dailysignal.app.data.model.DailyEdition
import com.dailysignal.app.data.model.SignalJson
import com.dailysignal.app.data.model.SyllabusBundle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ContractDeserializationTest {

    @Test
    fun seedDailyEditionMatchesSharedContract() {
        val file = File("src/main/assets/seeds/daily_edition.json")
        assertTrue("Expected seed daily_edition.json at ${file.absolutePath}", file.exists())
        val edition = SignalJson.decodeFromString(DailyEdition.serializer(), file.readText())
        assertEquals("1.2.0", edition.schemaVersion)
        assertEquals(3, edition.articles.size)
        assertEquals(
            setOf(ArticleSlot.TECH_HISTORY, ArticleSlot.AI_ENG, ArticleSlot.STARTUP_PROD),
            edition.articles.map { it.slot }.toSet(),
        )
        edition.articles.forEach { article ->
            assertEquals(64, article.contentSha256.length)
            assertTrue(article.leadExcerpt.isNotBlank())
            assertTrue("Excerpt must not contain GIF banner", !article.leadExcerpt.contains(".gif", ignoreCase = true))
            assertTrue("Deep read must be <= 15 min: ${article.readTimeMin}", article.readTimeMin in 1..15)
            if (article.slot == ArticleSlot.STARTUP_PROD) {
                assertNotNull(article.takeawayNote)
            } else {
                assertNull(article.takeawayNote)
            }
        }
        assertTrue(edition.quickReads.size <= 3)
        edition.quickReads.forEach { q ->
            assertEquals(64, q.contentSha256.length)
            assertTrue("Quick read must be < 7 min: ${q.readTimeMin}", q.readTimeMin in 1..6)
        }
        assertTrue(edition.aiPicks.size in 2..3)
    }

    @Test
    fun seedSyllabusMatchesSharedContract() {
        val file = File("src/main/assets/seeds/syllabus.json")
        assertTrue("Expected seed syllabus.json at ${file.absolutePath}", file.exists())
        val syllabus = SignalJson.decodeFromString(SyllabusBundle.serializer(), file.readText())
        assertEquals(
            setOf("llm-inference", "agentic-ai", "economics"),
            syllabus.tracks.map { it.id }.toSet(),
        )
        syllabus.tracks.forEach { track ->
            assertTrue(track.lessons.isNotEmpty())
            assertEquals(
                (0 until track.lessons.size).toList(),
                track.lessons.map { it.orderIndex },
            )
            track.lessons.forEach { lesson ->
                assertEquals(64, lesson.contentSha256.length)
                assertTrue(lesson.sourceUrl.startsWith("https://") || lesson.sourceUrl.startsWith("http://"))
            }
        }
        val byId = syllabus.tracks.associateBy { it.id }
        assertEquals("Autoregressive Models", byId["llm-inference"]?.lessons?.first()?.title)
        assertTrue(byId["agentic-ai"]?.lessons?.first()?.title?.contains("Welcome to the course") == true)
        assertTrue(byId["economics"]?.lessons?.first()?.title?.contains("capitalist revolution") == true)
    }

    @Test
    fun docsSitePublishedArtifactsMatchSharedContract() {
        val editionFile = File("../../docs-site/daily_edition.json")
        val syllabusFile = File("../../docs-site/syllabus.json")
        if (editionFile.exists()) {
            val edition = SignalJson.decodeFromString(DailyEdition.serializer(), editionFile.readText())
            assertEquals(3, edition.articles.size)
            assertTrue(edition.aiPicks.size in 2..3)
        }
        if (syllabusFile.exists()) {
            val syllabus = SignalJson.decodeFromString(SyllabusBundle.serializer(), syllabusFile.readText())
            assertEquals(
                setOf("llm-inference", "agentic-ai", "economics"),
                syllabus.tracks.map { it.id }.toSet(),
            )
        }
    }
}
