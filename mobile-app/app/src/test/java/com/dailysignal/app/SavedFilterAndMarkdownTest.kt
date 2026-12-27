package com.dailysignal.app

import com.dailysignal.app.data.model.SavedFilter
import com.dailysignal.app.data.model.SavedItem
import com.dailysignal.app.data.model.SavedItemType
import com.dailysignal.app.domain.SavedFilterEngine
import com.dailysignal.app.ui.reader.MarkdownBlock
import com.dailysignal.app.ui.reader.VerbatimMarkdownParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SavedFilterAndMarkdownTest {

    @Test
    fun filterSavedItemsByCategory() {
        val items = listOf(
            SavedItem("1", SavedItemType.ARTICLE, "A", sourceName = "S", canonicalUrl = "https://a"),
            SavedItem("2", SavedItemType.AI_PICK, "B", sourceName = "S", canonicalUrl = "https://b"),
            SavedItem("3", SavedItemType.LESSON, "C", sourceName = "S", canonicalUrl = "https://c"),
        )
        assertEquals(3, SavedFilterEngine.filterSavedItems(items, SavedFilter.ALL).size)
        assertEquals(
            listOf("1"),
            SavedFilterEngine.filterSavedItems(items, SavedFilter.ARTICLES).map { it.id },
        )
        assertEquals(
            listOf("2"),
            SavedFilterEngine.filterSavedItems(items, SavedFilter.AI_PICKS).map { it.id },
        )
        assertEquals(
            listOf("3"),
            SavedFilterEngine.filterSavedItems(items, SavedFilter.LESSONS).map { it.id },
        )
    }

    @Test
    fun markdownParserPreservesHeadingsCodeMathAndTables() {
        val md = """
            # KV Cache

            Intro paragraph explaining memory blocks.

            ```python
            def alloc():
                return 1
            ```

            $$
            \text{KV} = 2 \times B \times L
            $$

            | Mode | Cost |
            | --- | --- |
            | FP16 | 2B |
        """.trimIndent()

        val blocks = VerbatimMarkdownParser.parse(md)
        assertTrue(blocks.any { it is MarkdownBlock.Heading && it.text == "KV Cache" })
        assertTrue(blocks.any { it is MarkdownBlock.Paragraph })
        assertTrue(blocks.any { it is MarkdownBlock.CodeBlock && it.language == "python" })
        assertTrue(blocks.any { it is MarkdownBlock.MathBlock })
        assertTrue(blocks.any { it is MarkdownBlock.TableBlock && it.rows.size == 1 })
    }
}
