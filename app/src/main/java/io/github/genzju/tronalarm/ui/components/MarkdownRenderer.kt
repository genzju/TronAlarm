package io.github.genzju.tronalarm.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 轻量级零依赖 Markdown AST 模型与解析器（面向 GitHub Release 更新说明渲染）：
 * - 支持标题（# ~ ######）、无序/有序列表及多级缩进、代码块、引用块、分割线；
 * - 支持行内加粗、斜体、粗斜体、删除线、行内代码、链接、反斜杠转义及嵌套组合（如 `**标题（`code`）**`）；
 * - 纯 Kotlin 实现，不依赖 Android 框架，可直接进行 JUnit 单元测试。
 */
sealed interface MarkdownBlock {
    data class Heading(val level: Int, val inlines: List<MarkdownInline>) : MarkdownBlock
    data class Paragraph(val inlines: List<MarkdownInline>) : MarkdownBlock
    data class BulletItem(val indentLevel: Int, val inlines: List<MarkdownInline>) : MarkdownBlock
    data class OrderedItem(val indentLevel: Int, val number: String, val inlines: List<MarkdownInline>) : MarkdownBlock
    data class Blockquote(val lines: List<List<MarkdownInline>>) : MarkdownBlock
    data class CodeBlock(val language: String, val code: String) : MarkdownBlock
    data object HorizontalRule : MarkdownBlock
}

sealed interface MarkdownInline {
    data class Text(val value: String) : MarkdownInline
    data object LineBreak : MarkdownInline
    data class Code(val value: String) : MarkdownInline
    data class Bold(val children: List<MarkdownInline>) : MarkdownInline
    data class Italic(val children: List<MarkdownInline>) : MarkdownInline
    data class BoldItalic(val children: List<MarkdownInline>) : MarkdownInline
    data class Strikethrough(val children: List<MarkdownInline>) : MarkdownInline
    data class Link(val label: List<MarkdownInline>, val url: String) : MarkdownInline
}

object MarkdownParser {
    private val HTML_COMMENT_REGEX = Regex("""<!--[\s\S]*?-->""")
    private val HEADING_REGEX = Regex("""^\s{0,3}(#{1,6})\s+(.+?)\s*#*\s*$""")
    private val HR_REGEX = Regex("""^\s{0,3}(?:([-*_])\s*){3,}$""")
    private val FENCE_REGEX = Regex("""^\s{0,3}(`{3,}|~{3,})(.*)$""")
    private val BULLET_REGEX = Regex("""^(\s*)[-*+]\s+(.*)$""")
    private val ORDERED_REGEX = Regex("""^(\s*)(\d{1,4})[.)]\s+(.*)$""")
    private val QUOTE_REGEX = Regex("""^\s{0,3}>\s?(.*)$""")

    fun parse(rawMarkdown: String): List<MarkdownBlock> {
        if (rawMarkdown.isBlank()) return emptyList()
        val normalized = rawMarkdown
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            .replace(HTML_COMMENT_REGEX, "")
        val lines = normalized.split("\n")
        val blocks = mutableListOf<MarkdownBlock>()
        var i = 0

        while (i < lines.size) {
            val line = lines[i]
            if (line.isBlank()) {
                i++
                continue
            }

            // 1. 围栏代码块 ``` / ~~~
            val fenceMatch = FENCE_REGEX.matchEntire(line)
            if (fenceMatch != null) {
                val fenceChars = fenceMatch.groupValues[1]
                val fenceChar = fenceChars[0]
                val fenceLen = fenceChars.length
                val lang = fenceMatch.groupValues[2].trim()
                val codeLines = mutableListOf<String>()
                i++
                while (i < lines.size) {
                    val trimmed = lines[i].trim()
                    if (trimmed.length >= fenceLen && trimmed.all { it == fenceChar }) {
                        i++
                        break
                    }
                    codeLines += lines[i]
                    i++
                }
                blocks += MarkdownBlock.CodeBlock(language = lang, code = codeLines.joinToString("\n"))
                continue
            }

            // 2. 分割线 --- / *** / ___
            if (HR_REGEX.matches(line)) {
                blocks += MarkdownBlock.HorizontalRule
                i++
                continue
            }

            // 3. ATX 标题 # ~ ######
            val headingMatch = HEADING_REGEX.matchEntire(line)
            if (headingMatch != null) {
                val level = headingMatch.groupValues[1].length
                val content = headingMatch.groupValues[2].trim()
                blocks += MarkdownBlock.Heading(level = level, inlines = parseInlines(content))
                i++
                continue
            }

            // 4. 引用块 > ...
            if (QUOTE_REGEX.matches(line)) {
                val quoteLines = mutableListOf<List<MarkdownInline>>()
                while (i < lines.size) {
                    val qm = QUOTE_REGEX.matchEntire(lines[i]) ?: break
                    val qContent = qm.groupValues[1].trim()
                    if (qContent.isNotEmpty()) {
                        quoteLines += parseInlines(qContent)
                    }
                    i++
                }
                if (quoteLines.isNotEmpty()) {
                    blocks += MarkdownBlock.Blockquote(quoteLines)
                }
                continue
            }

            // 5. 无序列表项 - / * / +
            val bulletMatch = BULLET_REGEX.matchEntire(line)
            if (bulletMatch != null) {
                val leadingWidth = visualIndentWidth(bulletMatch.groupValues[1])
                val indentLevel = (leadingWidth / 2).coerceAtMost(3)
                val itemText = StringBuilder(bulletMatch.groupValues[2].trim())
                i++
                while (i < lines.size && isListContinuationLine(lines[i])) {
                    itemText.append("\n").append(lines[i].trim())
                    i++
                }
                blocks += MarkdownBlock.BulletItem(
                    indentLevel = indentLevel,
                    inlines = parseMultilineInlines(itemText.toString())
                )
                continue
            }

            // 6. 有序列表项 1. / 1)
            val orderedMatch = ORDERED_REGEX.matchEntire(line)
            if (orderedMatch != null) {
                val leadingWidth = visualIndentWidth(orderedMatch.groupValues[1])
                val indentLevel = (leadingWidth / 2).coerceAtMost(3)
                val number = orderedMatch.groupValues[2]
                val itemText = StringBuilder(orderedMatch.groupValues[3].trim())
                i++
                while (i < lines.size && isListContinuationLine(lines[i])) {
                    itemText.append("\n").append(lines[i].trim())
                    i++
                }
                blocks += MarkdownBlock.OrderedItem(
                    indentLevel = indentLevel,
                    number = number,
                    inlines = parseMultilineInlines(itemText.toString())
                )
                continue
            }

            // 7. 普通段落（保留 GitHub Releases 单换行语义）
            val paraLines = mutableListOf<String>()
            while (i < lines.size && !isBlockBoundary(lines[i])) {
                paraLines += lines[i].trim()
                i++
            }
            if (paraLines.isNotEmpty()) {
                blocks += MarkdownBlock.Paragraph(parseMultilineInlines(paraLines.joinToString("\n")))
            }
        }

        return blocks
    }

    private fun visualIndentWidth(whitespace: String): Int {
        var width = 0
        for (ch in whitespace) {
            width += if (ch == '\t') 4 else 1
        }
        return width
    }

    private fun isBlockBoundary(line: String): Boolean {
        if (line.isBlank()) return true
        if (FENCE_REGEX.matches(line)) return true
        if (HR_REGEX.matches(line)) return true
        if (HEADING_REGEX.matches(line)) return true
        if (QUOTE_REGEX.matches(line)) return true
        if (BULLET_REGEX.matches(line)) return true
        if (ORDERED_REGEX.matches(line)) return true
        return false
    }

    private fun isListContinuationLine(line: String): Boolean {
        if (line.isBlank()) return false
        if (!line.startsWith("  ") && !line.startsWith("\t")) return false
        return !isBlockBoundary(line)
    }

    private fun parseMultilineInlines(text: String): List<MarkdownInline> {
        val parts = text.split("\n")
        if (parts.size == 1) return parseInlines(parts[0])
        val result = mutableListOf<MarkdownInline>()
        parts.forEachIndexed { idx, part ->
            if (idx > 0) result += MarkdownInline.LineBreak
            result += parseInlines(part)
        }
        return result
    }

    fun parseInlines(text: String): List<MarkdownInline> {
        if (text.isEmpty()) return emptyList()
        val nodes = mutableListOf<MarkdownInline>()
        val plain = StringBuilder()

        fun flushPlain() {
            if (plain.isNotEmpty()) {
                nodes += MarkdownInline.Text(plain.toString())
                plain.clear()
            }
        }

        var i = 0
        val n = text.length
        while (i < n) {
            val ch = text[i]

            // 1. 反斜杠转义
            if (ch == '\\' && i + 1 < n && text[i + 1] in ESCAPABLE_CHARS) {
                plain.append(text[i + 1])
                i += 2
                continue
            }

            // 2. 行内代码 `code` 或 ``code``
            if (ch == '`') {
                var tickCount = 0
                while (i + tickCount < n && text[i + tickCount] == '`') tickCount++
                val delimiter = "`".repeat(tickCount)
                val closeIdx = findClosingBackticks(text, i + tickCount, tickCount)
                if (closeIdx >= 0) {
                    flushPlain()
                    var codeText = text.substring(i + tickCount, closeIdx)
                    if (codeText.length >= 2 && codeText.startsWith(' ') && codeText.endsWith(' ') && codeText.any { it != ' ' }) {
                        codeText = codeText.substring(1, codeText.length - 1)
                    }
                    nodes += MarkdownInline.Code(codeText)
                    i = closeIdx + delimiter.length
                    continue
                } else {
                    plain.append(delimiter)
                    i += tickCount
                    continue
                }
            }

            // 3. 链接 [label](url)
            if (ch == '[') {
                val linkResult = tryParseLink(text, i)
                if (linkResult != null) {
                    flushPlain()
                    nodes += MarkdownInline.Link(
                        label = parseInlines(linkResult.label),
                        url = linkResult.url
                    )
                    i = linkResult.nextIndex
                    continue
                }
            }

            // 4. 粗斜体 ***...***
            if (text.startsWith("***", i)) {
                val closeIdx = findClosingDelimiter(text, i + 3, "***")
                if (closeIdx > i + 3) {
                    flushPlain()
                    nodes += MarkdownInline.BoldItalic(parseInlines(text.substring(i + 3, closeIdx)))
                    i = closeIdx + 3
                    continue
                }
            }

            // 5. 加粗 **...** 或 __...__
            if (text.startsWith("**", i)) {
                val closeIdx = findClosingDelimiter(text, i + 2, "**")
                if (closeIdx > i + 2) {
                    flushPlain()
                    nodes += MarkdownInline.Bold(parseInlines(text.substring(i + 2, closeIdx)))
                    i = closeIdx + 2
                    continue
                }
            }
            if (text.startsWith("__", i) && isWordBoundaryBefore(text, i)) {
                val closeIdx = findClosingDelimiter(text, i + 2, "__", requireBoundaryAfter = true)
                if (closeIdx > i + 2) {
                    flushPlain()
                    nodes += MarkdownInline.Bold(parseInlines(text.substring(i + 2, closeIdx)))
                    i = closeIdx + 2
                    continue
                }
            }

            // 6. 删除线 ~~...~~
            if (text.startsWith("~~", i)) {
                val closeIdx = findClosingDelimiter(text, i + 2, "~~")
                if (closeIdx > i + 2) {
                    flushPlain()
                    nodes += MarkdownInline.Strikethrough(parseInlines(text.substring(i + 2, closeIdx)))
                    i = closeIdx + 2
                    continue
                }
            }

            // 7. 斜体 *...* 或 _..._（避免误切 snake_case 标识符）
            if (ch == '*' && i + 1 < n && !text[i + 1].isWhitespace() && text[i + 1] != '*') {
                val closeIdx = findClosingSingleDelimiter(text, i + 1, '*')
                if (closeIdx > i + 1) {
                    flushPlain()
                    nodes += MarkdownInline.Italic(parseInlines(text.substring(i + 1, closeIdx)))
                    i = closeIdx + 1
                    continue
                }
            }
            if (ch == '_' && isWordBoundaryBefore(text, i) && i + 1 < n && !text[i + 1].isWhitespace() && text[i + 1] != '_') {
                val closeIdx = findClosingSingleDelimiter(text, i + 1, '_', requireBoundaryAfter = true)
                if (closeIdx > i + 1) {
                    flushPlain()
                    nodes += MarkdownInline.Italic(parseInlines(text.substring(i + 1, closeIdx)))
                    i = closeIdx + 1
                    continue
                }
            }

            plain.append(ch)
            i++
        }

        flushPlain()
        return nodes
    }

    private data class ParsedLink(val label: String, val url: String, val nextIndex: Int)

    private fun tryParseLink(text: String, start: Int): ParsedLink? {
        val n = text.length
        var i = start + 1
        var bracketDepth = 1
        while (i < n && bracketDepth > 0) {
            when (text[i]) {
                '\\' -> i += 2
                '`' -> {
                    var tc = 0
                    while (i + tc < n && text[i + tc] == '`') tc++
                    val close = findClosingBackticks(text, i + tc, tc)
                    i = if (close >= 0) close + tc else i + tc
                }
                '[' -> {
                    bracketDepth++
                    i++
                }
                ']' -> {
                    bracketDepth--
                    if (bracketDepth == 0) break
                    i++
                }
                else -> i++
            }
        }
        if (bracketDepth != 0 || i >= n || i + 1 >= n || text[i + 1] != '(') return null
        val label = text.substring(start + 1, i)
        var j = i + 2
        var parenDepth = 1
        while (j < n && parenDepth > 0) {
            when (text[j]) {
                '\\' -> j += 2
                '(' -> {
                    parenDepth++
                    j++
                }
                ')' -> {
                    parenDepth--
                    if (parenDepth == 0) break
                    j++
                }
                else -> j++
            }
        }
        if (parenDepth != 0 || j >= n) return null
        val url = text.substring(i + 2, j).trim()
        if (url.isEmpty()) return null
        return ParsedLink(label = label, url = url, nextIndex = j + 1)
    }

    private fun findClosingBackticks(text: String, from: Int, tickCount: Int): Int {
        val n = text.length
        var i = from
        while (i < n) {
            if (text[i] == '`') {
                var run = 0
                while (i + run < n && text[i + run] == '`') run++
                if (run == tickCount) return i
                i += run
            } else {
                i++
            }
        }
        return -1
    }

    private fun findClosingDelimiter(
        text: String,
        from: Int,
        delimiter: String,
        requireBoundaryAfter: Boolean = false
    ): Int {
        val n = text.length
        val dLen = delimiter.length
        var i = from
        while (i <= n - dLen) {
            val ch = text[i]
            if (ch == '\\') {
                i += 2
                continue
            }
            // 跳过内部行内代码段，避免 `**` 提前闭合外层加粗
            if (ch == '`') {
                var tc = 0
                while (i + tc < n && text[i + tc] == '`') tc++
                val close = findClosingBackticks(text, i + tc, tc)
                i = if (close >= 0) close + tc else i + tc
                continue
            }
            if (text.startsWith(delimiter, i) && i > from && !text[i - 1].isWhitespace()) {
                if (!requireBoundaryAfter || isWordBoundaryAfter(text, i + dLen)) {
                    return i
                }
            }
            i++
        }
        return -1
    }

    private fun findClosingSingleDelimiter(
        text: String,
        from: Int,
        delimiter: Char,
        requireBoundaryAfter: Boolean = false
    ): Int {
        val n = text.length
        var i = from
        while (i < n) {
            val ch = text[i]
            if (ch == '\\') {
                i += 2
                continue
            }
            if (ch == '`') {
                var tc = 0
                while (i + tc < n && text[i + tc] == '`') tc++
                val close = findClosingBackticks(text, i + tc, tc)
                i = if (close >= 0) close + tc else i + tc
                continue
            }
            if (ch == delimiter && i > from && !text[i - 1].isWhitespace()) {
                val isDouble = (i + 1 < n && text[i + 1] == delimiter)
                if (!isDouble && (!requireBoundaryAfter || isWordBoundaryAfter(text, i + 1))) {
                    return i
                }
            }
            i++
        }
        return -1
    }

    private fun isWordBoundaryBefore(text: String, idx: Int): Boolean {
        if (idx <= 0) return true
        val prev = text[idx - 1]
        return !prev.isLetterOrDigit()
    }

    private fun isWordBoundaryAfter(text: String, afterIdx: Int): Boolean {
        if (afterIdx >= text.length) return true
        val next = text[afterIdx]
        return !next.isLetterOrDigit()
    }

    private val ESCAPABLE_CHARS = setOf('\\', '`', '*', '_', '{', '}', '[', ']', '(', ')', '#', '+', '-', '.', '!', '~')
}

/**
 * 原生 Compose Material 3 Markdown 渲染组件（用于应用内版本更新说明等场景）
 */
@Composable
fun MarkdownNotesContent(
    markdown: String,
    modifier: Modifier = Modifier,
    baseFontSize: TextUnit = 12.sp,
    baseLineHeight: TextUnit = 18.sp,
    onLinkClick: ((String) -> Unit)? = null
) {
    val blocks = remember(markdown) { MarkdownParser.parse(markdown) }
    val colorScheme = MaterialTheme.colorScheme
    val bodyColor = colorScheme.onSurfaceVariant
    val headingColor = colorScheme.onSurface
    val strongColor = colorScheme.onSurface
    val codeColor = colorScheme.primary
    val codeBgColor = colorScheme.surfaceVariant.copy(alpha = 0.72f)
    val linkColor = colorScheme.primary
    val quoteBarColor = colorScheme.primary.copy(alpha = 0.55f)
    val quoteBgColor = colorScheme.surfaceVariant.copy(alpha = 0.35f)
    val dividerColor = colorScheme.outlineVariant.copy(alpha = 0.7f)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        blocks.forEachIndexed { index, block ->
            when (block) {
                is MarkdownBlock.Heading -> {
                    if (index > 0) {
                        Spacer(modifier = Modifier.height(if (block.level <= 2) 4.dp else 2.dp))
                    }
                    val (hSize, hLine, hWeight) = when (block.level) {
                        1 -> Triple(15.sp, 21.sp, FontWeight.Bold)
                        2 -> Triple(14.sp, 20.sp, FontWeight.Bold)
                        3 -> Triple(13.sp, 19.sp, FontWeight.SemiBold)
                        else -> Triple(12.5.sp, 18.sp, FontWeight.SemiBold)
                    }
                    val annotated = remember(block.inlines, headingColor, codeColor, codeBgColor, linkColor, hSize) {
                        buildInlineAnnotatedString(
                            inlines = block.inlines,
                            strongColor = headingColor,
                            codeColor = codeColor,
                            codeBgColor = codeBgColor,
                            linkColor = linkColor,
                            codeFontSize = (hSize.value - 0.5f).sp
                        )
                    }
                    MarkdownAnnotatedText(
                        annotated = annotated,
                        color = headingColor,
                        fontSize = hSize,
                        lineHeight = hLine,
                        fontWeight = hWeight,
                        onLinkClick = onLinkClick
                    )
                    if (block.level <= 2) {
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = dividerColor
                        )
                    }
                }

                is MarkdownBlock.Paragraph -> {
                    val annotated = remember(block.inlines, strongColor, codeColor, codeBgColor, linkColor, baseFontSize) {
                        buildInlineAnnotatedString(
                            inlines = block.inlines,
                            strongColor = strongColor,
                            codeColor = codeColor,
                            codeBgColor = codeBgColor,
                            linkColor = linkColor,
                            codeFontSize = (baseFontSize.value - 0.5f).sp
                        )
                    }
                    MarkdownAnnotatedText(
                        annotated = annotated,
                        color = bodyColor,
                        fontSize = baseFontSize,
                        lineHeight = baseLineHeight,
                        fontWeight = FontWeight.Normal,
                        onLinkClick = onLinkClick
                    )
                }

                is MarkdownBlock.BulletItem -> {
                    val annotated = remember(block.inlines, strongColor, codeColor, codeBgColor, linkColor, baseFontSize) {
                        buildInlineAnnotatedString(
                            inlines = block.inlines,
                            strongColor = strongColor,
                            codeColor = codeColor,
                            codeBgColor = codeBgColor,
                            linkColor = linkColor,
                            codeFontSize = (baseFontSize.value - 0.5f).sp
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = (block.indentLevel * 12).dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        val bulletModifier = Modifier
                            .padding(top = 7.dp)
                            .size(4.5.dp)
                        if (block.indentLevel == 0) {
                            Box(
                                modifier = bulletModifier
                                    .clip(CircleShape)
                                    .background(colorScheme.primary.copy(alpha = 0.8f))
                            )
                        } else {
                            Box(
                                modifier = bulletModifier
                                    .clip(CircleShape)
                                    .border(1.dp, bodyColor.copy(alpha = 0.75f), CircleShape)
                            )
                        }
                        MarkdownAnnotatedText(
                            annotated = annotated,
                            color = bodyColor,
                            fontSize = baseFontSize,
                            lineHeight = baseLineHeight,
                            fontWeight = FontWeight.Normal,
                            onLinkClick = onLinkClick,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                is MarkdownBlock.OrderedItem -> {
                    val annotated = remember(block.inlines, strongColor, codeColor, codeBgColor, linkColor, baseFontSize) {
                        buildInlineAnnotatedString(
                            inlines = block.inlines,
                            strongColor = strongColor,
                            codeColor = codeColor,
                            codeBgColor = codeBgColor,
                            linkColor = linkColor,
                            codeFontSize = (baseFontSize.value - 0.5f).sp
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = (block.indentLevel * 12).dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = "${block.number}.",
                            fontSize = baseFontSize,
                            lineHeight = baseLineHeight,
                            fontWeight = FontWeight.SemiBold,
                            color = colorScheme.primary
                        )
                        MarkdownAnnotatedText(
                            annotated = annotated,
                            color = bodyColor,
                            fontSize = baseFontSize,
                            lineHeight = baseLineHeight,
                            fontWeight = FontWeight.Normal,
                            onLinkClick = onLinkClick,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                is MarkdownBlock.Blockquote -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min)
                            .clip(RoundedCornerShape(6.dp))
                            .background(quoteBgColor)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .fillMaxHeight()
                                .background(quoteBarColor)
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            block.lines.forEach { qLine ->
                                val annotated = remember(qLine, strongColor, codeColor, codeBgColor, linkColor, baseFontSize) {
                                    buildInlineAnnotatedString(
                                        inlines = qLine,
                                        strongColor = strongColor,
                                        codeColor = codeColor,
                                        codeBgColor = codeBgColor,
                                        linkColor = linkColor,
                                        codeFontSize = (baseFontSize.value - 0.5f).sp
                                    )
                                }
                                MarkdownAnnotatedText(
                                    annotated = annotated,
                                    color = bodyColor,
                                    fontSize = baseFontSize,
                                    lineHeight = baseLineHeight,
                                    fontWeight = FontWeight.Normal,
                                    onLinkClick = onLinkClick
                                )
                            }
                        }
                    }
                }

                is MarkdownBlock.CodeBlock -> {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = codeBgColor,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = block.code,
                            fontFamily = FontFamily.Monospace,
                            fontSize = (baseFontSize.value - 1f).sp,
                            lineHeight = (baseLineHeight.value - 2f).sp,
                            color = headingColor,
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        )
                    }
                }

                MarkdownBlock.HorizontalRule -> {
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 4.dp),
                        thickness = 0.8.dp,
                        color = dividerColor
                    )
                }
            }
        }
    }
}

private const val LINK_ANNOTATION_TAG = "MD_URL"

private fun buildInlineAnnotatedString(
    inlines: List<MarkdownInline>,
    strongColor: Color,
    codeColor: Color,
    codeBgColor: Color,
    linkColor: Color,
    codeFontSize: TextUnit
): AnnotatedString = buildAnnotatedString {
    fun appendNodes(nodes: List<MarkdownInline>) {
        for (node in nodes) {
            when (node) {
                is MarkdownInline.Text -> append(node.value)
                MarkdownInline.LineBreak -> append("\n")
                is MarkdownInline.Code -> {
                    withStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = codeFontSize,
                            color = codeColor,
                            background = codeBgColor
                        )
                    ) {
                        append("\u2009")
                        append(node.value)
                        append("\u2009")
                    }
                }
                is MarkdownInline.Bold -> {
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = strongColor)) {
                        appendNodes(node.children)
                    }
                }
                is MarkdownInline.Italic -> {
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                        appendNodes(node.children)
                    }
                }
                is MarkdownInline.BoldItalic -> {
                    withStyle(
                        SpanStyle(
                            fontWeight = FontWeight.SemiBold,
                            fontStyle = FontStyle.Italic,
                            color = strongColor
                        )
                    ) {
                        appendNodes(node.children)
                    }
                }
                is MarkdownInline.Strikethrough -> {
                    withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) {
                        appendNodes(node.children)
                    }
                }
                is MarkdownInline.Link -> {
                    pushStringAnnotation(tag = LINK_ANNOTATION_TAG, annotation = node.url)
                    withStyle(
                        SpanStyle(
                            color = linkColor,
                            textDecoration = TextDecoration.Underline,
                            fontWeight = FontWeight.Medium
                        )
                    ) {
                        appendNodes(node.label)
                    }
                    pop()
                }
            }
        }
    }
    appendNodes(inlines)
}

@Composable
private fun MarkdownAnnotatedText(
    annotated: AnnotatedString,
    color: Color,
    fontSize: TextUnit,
    lineHeight: TextUnit,
    fontWeight: FontWeight,
    onLinkClick: ((String) -> Unit)?,
    modifier: Modifier = Modifier
) {
    val hasLinks = remember(annotated) {
        annotated.getStringAnnotations(LINK_ANNOTATION_TAG, 0, annotated.length).isNotEmpty()
    }
    if (!hasLinks || onLinkClick == null) {
        Text(
            text = annotated,
            color = color,
            fontSize = fontSize,
            lineHeight = lineHeight,
            fontWeight = fontWeight,
            modifier = modifier
        )
    } else {
        var layoutResult by remember(annotated) { mutableStateOf<TextLayoutResult?>(null) }
        Text(
            text = annotated,
            color = color,
            fontSize = fontSize,
            lineHeight = lineHeight,
            fontWeight = fontWeight,
            onTextLayout = { layoutResult = it },
            modifier = modifier.pointerInput(annotated, onLinkClick) {
                detectTapGestures { offset ->
                    val layout = layoutResult ?: return@detectTapGestures
                    val pos = layout.getOffsetForPosition(offset)
                    val url = annotated
                        .getStringAnnotations(LINK_ANNOTATION_TAG, pos, pos)
                        .firstOrNull()
                        ?.item
                        ?.trim()
                        ?: return@detectTapGestures
                    if (url.startsWith("https://", ignoreCase = true) ||
                        url.startsWith("http://", ignoreCase = true)
                    ) {
                        onLinkClick(url)
                    }
                }
            }
        )
    }
}
