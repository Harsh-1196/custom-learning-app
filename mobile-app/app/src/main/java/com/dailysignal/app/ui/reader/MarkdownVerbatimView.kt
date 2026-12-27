package com.dailysignal.app.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dailysignal.app.data.model.ReaderFontSize
import com.dailysignal.app.ui.theme.CodeTextStyle
import com.dailysignal.app.ui.theme.DailySignalTheme

sealed interface MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock
    data class Paragraph(val text: String) : MarkdownBlock
    data class CodeBlock(val language: String, val code: String) : MarkdownBlock
    data class MathBlock(val latex: String) : MarkdownBlock
    data class TableBlock(val headers: List<String>, val rows: List<List<String>>) : MarkdownBlock
    data class BulletList(val items: List<String>) : MarkdownBlock
}

/** Deterministic Markdown block parser preserving full verbatim code, math, and tables. */
object VerbatimMarkdownParser {
    private val fenceRegex = Regex("""^ {0,3}(`{3,}|~{3,})(.*)$""")
    private val headingRegex = Regex("""^(#{1,6})\s+(.*)$""")
    private val bulletRegex = Regex("""^[-*]\s+(.*)$""")
    private val orderedRegex = Regex("""^\d+\.\s+(.*)$""")
    private val tableSepRegex = Regex("""^\|?\s*:?-{2,}:?\s*(\|\s*:?-{2,}:?\s*)+\|?$""")

    fun parse(markdown: String): List<MarkdownBlock> {
        val lines = markdown.replace("\r\n", "\n").lines()
        val blocks = mutableListOf<MarkdownBlock>()
        var i = 0

        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()
            if (trimmed.isEmpty()) {
                i++
                continue
            }

            // Fenced code block
            val fenceMatch = fenceRegex.matchEntire(line)
            if (fenceMatch != null) {
                val fence = fenceMatch.groupValues[1]
                val info = fenceMatch.groupValues[2].trim()
                val isInlineBacktick = fence[0] == '`' && info.contains('`')
                if (!isInlineBacktick) {
                    val codeLines = mutableListOf<String>()
                    i++
                    while (i < lines.size) {
                        val endMatch = fenceRegex.matchEntire(lines[i])
                        if (endMatch != null &&
                            endMatch.groupValues[1][0] == fence[0] &&
                            endMatch.groupValues[1].length >= fence.length &&
                            endMatch.groupValues[2].trim().isEmpty()
                        ) {
                            i++
                            break
                        }
                        codeLines.add(lines[i])
                        i++
                    }
                    blocks.add(MarkdownBlock.CodeBlock(info, codeLines.joinToString("\n")))
                    continue
                }
            }

            // Display math block $$ ... $$
            if (trimmed.startsWith("$$")) {
                if (trimmed.endsWith("$$") && trimmed.length > 4) {
                    blocks.add(MarkdownBlock.MathBlock(trimmed.removeSurrounding("$$").trim()))
                    i++
                    continue
                }
                val mathLines = mutableListOf<String>()
                i++
                while (i < lines.size && !lines[i].trim().endsWith("$$")) {
                    mathLines.add(lines[i])
                    i++
                }
                if (i < lines.size) i++
                blocks.add(MarkdownBlock.MathBlock(mathLines.joinToString("\n").trim()))
                continue
            }

            // Heading
            val headingMatch = headingRegex.matchEntire(trimmed)
            if (headingMatch != null) {
                blocks.add(
                    MarkdownBlock.Heading(
                        level = headingMatch.groupValues[1].length,
                        text = headingMatch.groupValues[2].trim(),
                    ),
                )
                i++
                continue
            }

            // Table
            if (trimmed.contains("|") && i + 1 < lines.size && tableSepRegex.matches(lines[i + 1].trim())) {
                val headers = splitTableRow(trimmed)
                i += 2
                val rows = mutableListOf<List<String>>()
                while (i < lines.size && lines[i].trim().contains("|") && lines[i].trim().isNotEmpty()) {
                    rows.add(splitTableRow(lines[i].trim()))
                    i++
                }
                blocks.add(MarkdownBlock.TableBlock(headers, rows))
                continue
            }

            // List (unordered or ordered)
            if (bulletRegex.matches(trimmed) || orderedRegex.matches(trimmed)) {
                val items = mutableListOf<String>()
                while (i < lines.size) {
                    val itemTrim = lines[i].trim()
                    val bm = bulletRegex.matchEntire(itemTrim)
                    val om = orderedRegex.matchEntire(itemTrim)
                    when {
                        bm != null -> items.add("• ${bm.groupValues[1].trim()}")
                        om != null -> items.add(itemTrim)
                        else -> break
                    }
                    i++
                }
                blocks.add(MarkdownBlock.BulletList(items))
                continue
            }

            // Paragraph
            val paraLines = mutableListOf(trimmed)
            i++
            while (i < lines.size) {
                val next = lines[i].trim()
                val startsTable = next.contains("|") &&
                    i + 1 < lines.size &&
                    tableSepRegex.matches(lines[i + 1].trim())
                if (next.isEmpty() ||
                    headingRegex.matches(next) ||
                    fenceRegex.matches(lines[i]) ||
                    next.startsWith("$$") ||
                    bulletRegex.matches(next) ||
                    orderedRegex.matches(next) ||
                    startsTable
                ) {
                    break
                }
                paraLines.add(next)
                i++
            }
            blocks.add(MarkdownBlock.Paragraph(paraLines.joinToString(" ")))
        }
        return blocks
    }

    private fun splitTableRow(row: String): List<String> {
        return row.trim().trim('|').split("|").map { it.trim() }
    }
}

@Composable
fun MarkdownVerbatimView(
    markdown: String,
    fontSize: ReaderFontSize,
    modifier: Modifier = Modifier,
) {
    val colors = DailySignalTheme.colors
    val blocks = remember(markdown) { VerbatimMarkdownParser.parse(markdown) }
    val bodySp = fontSize.bodySp.sp
    val lineHeightSp = (fontSize.bodySp * 1.65f).sp

    SelectionContainer {
        Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            blocks.forEach { block ->
                when (block) {
                    is MarkdownBlock.Heading -> {
                        val headingSize = when (block.level) {
                            1 -> (fontSize.bodySp + 6f).sp
                            2 -> (fontSize.bodySp + 3f).sp
                            else -> (fontSize.bodySp + 1f).sp
                        }
                        Text(
                            text = block.text,
                            color = colors.inkPrimary,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = headingSize,
                                lineHeight = headingSize * 1.3f,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }

                    is MarkdownBlock.Paragraph -> {
                        Text(
                            text = block.text,
                            color = colors.inkPrimary,
                            fontSize = bodySp,
                            lineHeight = lineHeightSp,
                        )
                    }

                    is MarkdownBlock.BulletList -> {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            block.items.forEach { item ->
                                Text(
                                    text = item,
                                    color = colors.inkPrimary,
                                    fontSize = bodySp,
                                    lineHeight = lineHeightSp,
                                    modifier = Modifier.padding(start = 6.dp),
                                )
                            }
                        }
                    }

                    is MarkdownBlock.CodeBlock -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.codeBg)
                                .border(1.dp, colors.border, RoundedCornerShape(10.dp)),
                        ) {
                            if (block.language.isNotBlank()) {
                                Text(
                                    text = block.language.uppercase(),
                                    color = colors.inkSecondary,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(
                                        start = 12.dp,
                                        top = 8.dp,
                                        end = 12.dp,
                                    ),
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(12.dp),
                            ) {
                                Text(
                                    text = block.code,
                                    color = colors.inkPrimary,
                                    style = CodeTextStyle,
                                    softWrap = false,
                                )
                            }
                        }
                    }

                    is MarkdownBlock.MathBlock -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.surfaceSubtle)
                                .border(1.dp, colors.border, RoundedCornerShape(10.dp))
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                        ) {
                            Text(
                                text = block.latex,
                                color = colors.inkPrimary,
                                style = CodeTextStyle.copy(fontStyle = FontStyle.Italic),
                                softWrap = false,
                            )
                        }
                    }

                    is MarkdownBlock.TableBlock -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .clip(RoundedCornerShape(8.dp))
                                .border(1.dp, colors.border, RoundedCornerShape(8.dp)),
                        ) {
                            Row(
                                modifier = Modifier
                                    .background(colors.surfaceSubtle)
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                            ) {
                                block.headers.forEach { h ->
                                    Text(
                                        text = h,
                                        color = colors.inkPrimary,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                        modifier = Modifier
                                            .widthIn(min = 100.dp)
                                            .padding(end = 12.dp),
                                    )
                                }
                            }
                            block.rows.forEach { row ->
                                Row(
                                    modifier = Modifier
                                        .border(0.5.dp, colors.border)
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                ) {
                                    row.forEach { cell ->
                                        Text(
                                            text = cell,
                                            color = colors.inkPrimary,
                                            style = MaterialTheme.typography.bodySmall,
                                            modifier = Modifier
                                                .widthIn(min = 100.dp)
                                                .padding(end = 12.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
