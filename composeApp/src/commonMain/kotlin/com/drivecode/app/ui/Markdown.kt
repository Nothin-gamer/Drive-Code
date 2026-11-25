package com.drivecode.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

sealed interface MdBlock {
    data class Paragraph(val text: String) : MdBlock
    data class Heading(val level: Int, val text: String) : MdBlock
    data class Code(val language: String, val code: String) : MdBlock
    data class ListItem(val marker: String, val text: String, val depth: Int) : MdBlock
    data class Quote(val text: String) : MdBlock
    data object Divider : MdBlock
}

private val listRegex = Regex("^(\\s*)([-*+]|\\d{1,3}[.)])\\s+(.*)$")

fun parseMarkdown(source: String): List<MdBlock> {
    val blocks = mutableListOf<MdBlock>()
    val paragraph = StringBuilder()
    val code = StringBuilder()
    var inCode = false
    var language = ""

    fun flushParagraph() {
        if (paragraph.isNotBlank()) blocks += MdBlock.Paragraph(paragraph.toString().trim())
        paragraph.clear()
    }

    source.replace("\r\n", "\n").split('\n').forEach { line ->
        if (inCode) {
            if (line.trimStart().startsWith("```")) {
                blocks += MdBlock.Code(language, code.toString().trimEnd('\n'))
                code.clear()
                inCode = false
                language = ""
            } else {
                code.append(line).append('\n')
            }
            return@forEach
        }

        val trimmed = line.trimStart()
        when {
            trimmed.startsWith("```") -> {
                flushParagraph()
                inCode = true
                language = trimmed.removePrefix("```").trim()
            }

            trimmed.isEmpty() -> flushParagraph()

            trimmed.startsWith("#") -> {
                flushParagraph()
                val level = trimmed.takeWhile { it == '#' }.length.coerceIn(1, 6)
                blocks += MdBlock.Heading(level, trimmed.drop(level).trim())
            }

            trimmed == "---" || trimmed == "***" || trimmed == "___" -> {
                flushParagraph()
                blocks += MdBlock.Divider
            }

            trimmed.startsWith(">") -> {
                flushParagraph()
                blocks += MdBlock.Quote(trimmed.removePrefix(">").trim())
            }

            listRegex.matches(trimmed) -> {
                flushParagraph()
                val match = listRegex.matchEntire(trimmed)!!
                val indent = (line.length - trimmed.length) / 2
                blocks += MdBlock.ListItem(
                    marker = match.groupValues[2],
                    text = match.groupValues[3],
                    depth = indent,
                )
            }

            else -> {
                if (paragraph.isNotEmpty()) paragraph.append(' ')
                paragraph.append(trimmed)
            }
        }
    }

    if (inCode && code.isNotEmpty()) blocks += MdBlock.Code(language, code.toString().trimEnd('\n'))
    flushParagraph()
    return blocks
}

@Composable
fun MarkdownText(text: String, modifier: Modifier = Modifier) {
    val blocks = remember(text) { parseMarkdown(text) }
    SelectionContainer {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            blocks.forEach { block ->
                when (block) {
                    is MdBlock.Paragraph -> Text(
                        text = inlineMarkdown(block.text),
                        style = MaterialTheme.typography.bodyLarge,
                        color = TextPrimary,
                    )

                    is MdBlock.Heading -> Text(
                        text = inlineMarkdown(block.text),
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = when (block.level) {
                            1 -> 22.sp
                            2 -> 19.sp
                            3 -> 17.sp
                            else -> 16.sp
                        },
                        lineHeight = 28.sp,
                        modifier = Modifier.padding(top = 4.dp),
                    )

                    is MdBlock.ListItem -> Row(
                        modifier = Modifier.padding(start = (block.depth * 14).dp),
                        verticalAlignment = androidx.compose.ui.Alignment.Top,
                    ) {
                        Text(
                            text = if (block.marker.first().isDigit()) block.marker else "•",
                            color = TextMuted,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.width(20.dp),
                        )
                        Text(
                            text = inlineMarkdown(block.text),
                            color = TextPrimary,
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }

                    is MdBlock.Quote -> Row(
                        Modifier
                            .height(IntrinsicSize.Min)
                            .padding(vertical = 2.dp)
                    ) {
                        Box(
                            Modifier
                                .width(3.dp)
                                .fillMaxHeight()
                                .background(Accent.copy(alpha = 0.4f))
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = inlineMarkdown(block.text),
                            color = TextMuted,
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }

                    is MdBlock.Code -> CodeBlock(block.language, block.code)

                    MdBlock.Divider -> HorizontalDivider(color = Outline)
                }
            }
        }
    }
}

fun inlineMarkdown(text: String): AnnotatedString = buildAnnotatedString {
    var i = 0
    val length = text.length
    while (i < length) {
        when {
            text.startsWith("**", i) -> {
                val end = text.indexOf("**", i + 2)
                if (end > i + 1) {
                    pushStyle(SpanStyle(fontWeight = FontWeight.SemiBold))
                    append(text.substring(i + 2, end))
                    pop()
                    i = end + 2
                } else {
                    append("**")
                    i += 2
                }
            }

            text[i] == '`' -> {
                val end = text.indexOf('`', i + 1)
                if (end > i) {
                    pushStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            background = SurfaceRaised,
                            color = CodeString,
                        )
                    )
                    append(text.substring(i + 1, end))
                    pop()
                    i = end + 1
                } else {
                    append('`')
                    i++
                }
            }

            text[i] == '*' -> {
                val end = text.indexOf('*', i + 1)
                if (end > i + 1) {
                    pushStyle(SpanStyle(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic))
                    append(text.substring(i + 1, end))
                    pop()
                    i = end + 1
                } else {
                    append('*')
                    i++
                }
            }

            text[i] == '[' -> {
                val labelEnd = text.indexOf(']', i + 1)
                val urlEnd = if (labelEnd > 0) text.indexOf(')', labelEnd) else -1
                if (labelEnd > i + 1 && urlEnd > labelEnd && text[labelEnd + 1] == '(') {
                    pushStyle(
                        SpanStyle(
                            color = MaterialThemeInline.link,
                            textDecoration = TextDecoration.Underline,
                        )
                    )
                    append(text.substring(i + 1, labelEnd))
                    pop()
                    i = urlEnd + 1
                } else {
                    append('[')
                    i++
                }
            }

            else -> {
                append(text[i])
                i++
            }
        }
    }
}

@Composable
fun CodeBlock(language: String, code: String) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)

    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(CodeBg)
            .border(1.dp, Outline, shape)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(Surface)
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        ) {
            Text(
                text = language.ifBlank { "code" }.lowercase(),
                color = TextMuted,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = if (copied) "copied" else "copy",
                color = if (copied) Accent else TextMuted,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                modifier = Modifier.clickable {
                    clipboard.setText(AnnotatedString(code))
                    copied = true
                },
            )
        }
        Box(
            Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Text(
                text = highlight(code, language),
                fontFamily = FontFamily.Monospace,
                fontSize = 12.5.sp,
                lineHeight = 19.sp,
                softWrap = false,
            )
        }
    }
}

private val keywords = setOf(
    "fun", "val", "var", "class", "object", "interface", "enum", "sealed", "data", "companion",
    "if", "else", "when", "for", "while", "do", "return", "break", "continue", "import", "package",
    "suspend", "private", "public", "internal", "protected", "override", "open", "abstract", "final",
    "try", "catch", "finally", "throw", "throws", "is", "as", "in", "out", "null", "true", "false",
    "this", "super", "typealias", "const", "lateinit", "by", "where", "init", "get", "set", "inline",
    "def", "lambda", "None", "True", "False", "pass", "elif", "async", "await", "yield", "from",
    "let", "const", "function", "export", "default", "new", "typeof", "extends", "implements",
    "struct", "fn", "pub", "use", "mut", "impl", "trait", "match", "mod", "crate", "self",
    "static", "void", "int", "long", "double", "float", "char", "boolean", "byte", "short",
    "switch", "case", "default", "instanceof", "delete", "var", "echo", "fi", "then", "done",
    "select", "insert", "update", "delete", "where", "join", "group", "order", "null", "and", "or",
)

fun highlight(code: String, language: String): AnnotatedString = buildAnnotatedString {
    var i = 0
    val length = code.length

    fun lineStart(index: Int): Boolean =
        index == 0 || code[index - 1] == '\n'

    while (i < length) {
        val c = code[i]
        when {
            c == '/' && i + 1 < length && code[i + 1] == '/' -> {
                val start = i
                while (i < length && code[i] != '\n') i++
                pushStyle(SpanStyle(color = CodeComment))
                append(code.substring(start, i))
                pop()
            }

            c == '/' && i + 1 < length && code[i + 1] == '*' -> {
                val start = i
                i += 2
                while (i + 1 < length && !(code[i] == '*' && code[i + 1] == '/')) i++
                i = (i + 2).coerceAtMost(length)
                pushStyle(SpanStyle(color = CodeComment))
                append(code.substring(start, i))
                pop()
            }

            c == '#' && (lineStart(i) || code[i - 1].isWhitespace()) -> {
                val start = i
                while (i < length && code[i] != '\n') i++
                pushStyle(SpanStyle(color = CodeComment))
                append(code.substring(start, i))
                pop()
            }

            c == '"' || c == '\'' -> {
                val quote = c
                val start = i
                i++
                while (i < length) {
                    if (code[i] == '\\') {
                        i = (i + 2).coerceAtMost(length)
                        continue
                    }
                    if (code[i] == quote) {
                        i++
                        break
                    }
                    if (code[i] == '\n') break
                    i++
                }
                pushStyle(SpanStyle(color = CodeString))
                append(code.substring(start, i))
                pop()
            }

            c.isDigit() -> {
                val start = i
                while (i < length && (code[i].isLetterOrDigit() || code[i] == '.' || code[i] == '_')) i++
                pushStyle(SpanStyle(color = CodeNumber))
                append(code.substring(start, i))
                pop()
            }

            c.isLetter() || c == '_' || c == '@' -> {
                val start = i
                if (c == '@') i++
                while (i < length && (code[i].isLetterOrDigit() || code[i] == '_')) i++
                val word = code.substring(start, i)
                val color = when {
                    word.startsWith("@") -> CodeType
                    word in keywords -> CodeKeyword
                    word.firstOrNull()?.isUpperCase() == true -> CodeType
                    else -> CodePlain
                }
                pushStyle(SpanStyle(color = color))
                append(word)
                pop()
            }

            else -> {
                append(c)
                i++
            }
        }
    }
}

private object MaterialThemeInline {
    val link: Color get() = androidx.compose.ui.graphics.Color(0xFF8FA6FF)
}
