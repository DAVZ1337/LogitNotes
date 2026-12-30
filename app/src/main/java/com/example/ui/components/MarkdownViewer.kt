package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.NOTE_LINK
import com.example.data.shownText
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.EmeraldDark
import com.example.ui.theme.EmeraldLight
import com.example.ui.theme.EmeraldPrimary
import com.example.ui.theme.RoseError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val INLINE_IMAGE_REGEX = Regex("""!\[([^\]]*)\]\(attachment://([^)]+)\)""")

/** What the links between notes do. */
class NoteLinks(val exists: (String) -> Boolean, val open: (String) -> Unit)

private val LocalNoteLinks = compositionLocalOf<NoteLinks?> { null }

@Composable
private fun inlineMarkdown(text: String): AnnotatedString = parseInlineMarkdown(text, LocalNoteLinks.current)

@Composable
fun MarkdownViewer(
    markdownText: String,
    noteLinks: NoteLinks?,
    modifier: Modifier = Modifier,
    onCheckboxToggle: ((lineIndex: Int, isChecked: Boolean) -> Unit)? = null,
    imageLoader: (suspend (String) -> ByteArray?)? = null,
    onImageClick: ((ByteArray, String) -> Unit)? = null
) = CompositionLocalProvider(LocalNoteLinks provides noteLinks) {
    MarkdownViewer(markdownText, modifier, onCheckboxToggle, imageLoader, onImageClick)
}

@Composable
private fun MarkdownViewer(
    markdownText: String,
    modifier: Modifier,
    onCheckboxToggle: ((lineIndex: Int, isChecked: Boolean) -> Unit)?,
    imageLoader: (suspend (String) -> ByteArray?)?,
    onImageClick: ((ByteArray, String) -> Unit)?
) {
    val lines = markdownText.lines()
    var inCodeBlock = false
    val codeBlockBuilder = StringBuilder()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (markdownText.isBlank()) {
            Text(
                text = stringResource(R.string.markdown_empty_hint),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                fontStyle = FontStyle.Italic
            )
            return@Column
        }

        lines.forEachIndexed { index, line ->
            val trimmed = line.trim()

            // Code Block boundaries (```)
            if (trimmed.startsWith("```")) {
                if (inCodeBlock) {
                    // End code block
                    CodeBlock(code = codeBlockBuilder.toString().trimEnd())
                    codeBlockBuilder.clear()
                    inCodeBlock = false
                } else {
                    inCodeBlock = true
                }
                return@forEachIndexed
            }

            if (inCodeBlock) {
                codeBlockBuilder.append(line).append("\n")
                return@forEachIndexed
            }

            // Horizontal Rule
            if (trimmed == "---" || trimmed == "***" || trimmed == "___") {
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 12.dp),
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                )
                return@forEachIndexed
            }

            // Embedded encrypted image: ![caption](attachment://id)
            val imgMatch = INLINE_IMAGE_REGEX.matchEntire(trimmed)
            if (imgMatch != null && imageLoader != null) {
                val caption = imgMatch.groupValues[1]
                val attachmentId = imgMatch.groupValues[2]
                EmbeddedAttachmentImage(
                    attachmentId = attachmentId,
                    caption = caption,
                    imageLoader = imageLoader,
                    onImageClick = onImageClick
                )
                return@forEachIndexed
            }

            // Headings
            when {
                trimmed.startsWith("#### ") -> {
                    Text(
                        text = inlineMarkdown(trimmed.removePrefix("#### ")),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        ),
                        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
                    )
                }
                trimmed.startsWith("### ") -> {
                    Text(
                        text = inlineMarkdown(trimmed.removePrefix("### ")),
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        ),
                        modifier = Modifier.padding(top = 10.dp, bottom = 4.dp)
                    )
                }
                trimmed.startsWith("## ") -> {
                    Text(
                        text = inlineMarkdown(trimmed.removePrefix("## ")),
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        ),
                        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp)
                    )
                }
                trimmed.startsWith("# ") -> {
                    Text(
                        text = inlineMarkdown(trimmed.removePrefix("# ")),
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.onBackground
                        ),
                        modifier = Modifier.padding(top = 16.dp, bottom = 6.dp)
                    )
                }
                // Checklists
                trimmed.startsWith("- [ ] ") || trimmed.startsWith("* [ ] ") -> {
                    val taskText = trimmed.removePrefix("- [ ] ").removePrefix("* [ ] ")
                    ChecklistItem(
                        checked = false,
                        text = taskText,
                        onToggle = { onCheckboxToggle?.invoke(index, true) }
                    )
                }
                trimmed.startsWith("- [x] ") || trimmed.startsWith("* [x] ") ||
                        trimmed.startsWith("- [X] ") || trimmed.startsWith("* [X] ") -> {
                    val taskText = trimmed.substring(6)
                    ChecklistItem(
                        checked = true,
                        text = taskText,
                        onToggle = { onCheckboxToggle?.invoke(index, false) }
                    )
                }
                // Bullet points
                trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
                    Row(
                        modifier = Modifier.padding(start = 8.dp, top = 2.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = "•",
                            style = MaterialTheme.typography.bodyLarge.copy(
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold
                            ),
                            modifier = Modifier.padding(end = 8.dp)
                        )
                        Text(
                            text = inlineMarkdown(trimmed.substring(2)),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }
                // Numbered lists
                trimmed.matches(Regex("^\\d+\\.\\s.*")) -> {
                    val dotIdx = trimmed.indexOf('.')
                    val num = trimmed.substring(0, dotIdx + 1)
                    val content = trimmed.substring(dotIdx + 1).trim()
                    Row(
                        modifier = Modifier.padding(start = 8.dp, top = 2.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = num,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                color = MaterialTheme.colorScheme.secondary,
                                fontWeight = FontWeight.Medium
                            ),
                            modifier = Modifier.padding(end = 8.dp)
                        )
                        Text(
                            text = inlineMarkdown(content),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }
                // Blockquotes
                trimmed.startsWith("> ") -> {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        shape = RoundedCornerShape(topEnd = 8.dp, bottomEnd = 8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(4.dp)
                                    .height(28.dp)
                                    .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp))
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = inlineMarkdown(trimmed.removePrefix("> ")),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontStyle = FontStyle.Italic,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            )
                        }
                    }
                }
                // Regular Paragraph
                trimmed.isNotEmpty() -> {
                    Text(
                        text = inlineMarkdown(line),
                        style = MaterialTheme.typography.bodyLarge.copy(
                            lineHeight = 24.sp
                        ),
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.padding(vertical = 2.dp)
                    )
                }
                else -> {
                    Spacer(modifier = Modifier.height(6.dp))
                }
            }
        }

        if (inCodeBlock && codeBlockBuilder.isNotEmpty()) {
            CodeBlock(code = codeBlockBuilder.toString().trimEnd())
        }
    }
}

@Composable
private fun ChecklistItem(
    checked: Boolean,
    text: String,
    onToggle: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable { onToggle() }
            .padding(vertical = 4.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (checked) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank,
            contentDescription = stringResource(if (checked) R.string.cd_completed else R.string.cd_pending),
            tint = if (checked) EmeraldPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = inlineMarkdown(text),
            style = MaterialTheme.typography.bodyLarge.copy(
                textDecoration = if (checked) TextDecoration.LineThrough else TextDecoration.None,
                color = if (checked) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                else MaterialTheme.colorScheme.onBackground
            )
        )
    }
}

@Composable
private fun CodeBlock(code: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .background(Color(0xFF0F172A), RoundedCornerShape(8.dp))
            .padding(12.dp)
    ) {
        Text(
            text = code,
            style = TextStyle(
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp,
                color = EmeraldLight
            )
        )
    }
}

@Composable
private fun EmbeddedAttachmentImage(
    attachmentId: String,
    caption: String,
    imageLoader: suspend (String) -> ByteArray?,
    onImageClick: ((ByteArray, String) -> Unit)?
) {
    var rawBytes by remember(attachmentId) { mutableStateOf<ByteArray?>(null) }
    var bitmap by remember(attachmentId) { mutableStateOf<Bitmap?>(null) }
    var isLoading by remember(attachmentId) { mutableStateOf(true) }

    LaunchedEffect(attachmentId) {
        isLoading = true
        val result = withContext(Dispatchers.IO) {
            val bytes = imageLoader(attachmentId) ?: return@withContext null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            val maxSide = 1280
            while (bounds.outWidth / sample > maxSide || bounds.outHeight / sample > maxSide) {
                sample *= 2
            }
            val bmp = BitmapFactory.decodeByteArray(
                bytes, 0, bytes.size,
                BitmapFactory.Options().apply { inSampleSize = sample }
            )
            if (bmp != null) Pair(bytes, bmp) else null
        }
        rawBytes = result?.first
        bitmap = result?.second
        isLoading = false
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = rawBytes != null && onImageClick != null) {
                rawBytes?.let { onImageClick?.invoke(it, caption.ifBlank { "Image" }) }
            },
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            when {
                isLoading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                    }
                }
                bitmap != null -> {
                    Image(
                        bitmap = bitmap!!.asImageBitmap(),
                        contentDescription = caption.ifBlank { "Note image" },
                        contentScale = ContentScale.FillWidth,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp)
                            .clip(RoundedCornerShape(14.dp))
                    )
                }
                else -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(80.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.BrokenImage,
                            contentDescription = caption.ifBlank { "Image" },
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            if (caption.isNotBlank() && caption != "image") {
                Text(
                    text = caption,
                    style = MaterialTheme.typography.labelSmall.copy(fontStyle = FontStyle.Italic),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
    }
}

/**
 * Parses inline formatting: **bold**, *italic*, `code`, #tag, ~~strikethrough~~, ==highlight==, [link](url), [[note]]
 */
fun parseInlineMarkdown(text: String, noteLinks: NoteLinks? = null): AnnotatedString {
    // Links also work inside bold, italic, strikethrough and highlight
    fun inside(from: Int, to: Int): AnnotatedString = text.substring(from, to).let {
        if ("[[" in it) parseInlineMarkdown(it, noteLinks) else AnnotatedString(it)
    }
    return buildAnnotatedString {
        var i = 0
        while (i < text.length) {
            val noteLink = if (text.startsWith("[[", i)) NOTE_LINK.matchAt(text, i) else null
            if (noteLink != null) {
                val title = noteLink.groupValues[1].trim()
                if (noteLinks == null) {
                    append(shownText(noteLink))
                } else {
                    val style = SpanStyle(
                        color = if (noteLinks.exists(title)) EmeraldDark else RoseError,
                        textDecoration = TextDecoration.Underline,
                        fontWeight = FontWeight.Medium
                    )
                    withLink(LinkAnnotation.Clickable(title, TextLinkStyles(style)) { noteLinks.open(title) }) {
                        append(shownText(noteLink))
                    }
                }
                i = noteLink.range.last + 1
                continue
            }
            when {
                // Inline Code: `code`
                text[i] == '`' -> {
                    val end = text.indexOf('`', i + 1)
                    if (end != -1) {
                        pushStyle(
                            SpanStyle(
                                fontFamily = FontFamily.Monospace,
                                background = Color(0x33334155),
                                color = EmeraldLight
                            )
                        )
                        append(text.substring(i + 1, end))
                        pop()
                        i = end + 1
                    } else {
                        append(text[i])
                        i++
                    }
                }
                // Bold: **bold**
                text.startsWith("**", i) -> {
                    val end = text.indexOf("**", i + 2)
                    if (end != -1) {
                        pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                        append(inside(i + 2, end))
                        pop()
                        i = end + 2
                    } else {
                        append("**")
                        i += 2
                    }
                }
                // Strikethrough: ~~strike~~
                text.startsWith("~~", i) -> {
                    val end = text.indexOf("~~", i + 2)
                    if (end != -1) {
                        pushStyle(SpanStyle(textDecoration = TextDecoration.LineThrough))
                        append(inside(i + 2, end))
                        pop()
                        i = end + 2
                    } else {
                        append("~~")
                        i += 2
                    }
                }
                // Highlight: ==highlight==
                text.startsWith("==", i) -> {
                    val end = text.indexOf("==", i + 2)
                    if (end != -1) {
                        pushStyle(
                            SpanStyle(
                                background = Color(0xCCFEF08A),
                                color = Color(0xFF1E1E1C)
                            )
                        )
                        append(inside(i + 2, end))
                        pop()
                        i = end + 2
                    } else {
                        append("==")
                        i += 2
                    }
                }
                // Markdown Link: [label](url)
                text[i] == '[' -> {
                    val closeBracket = text.indexOf(']', i + 1)
                    if (closeBracket != -1 && closeBracket + 1 < text.length && text[closeBracket + 1] == '(') {
                        val closeParen = text.indexOf(')', closeBracket + 2)
                        if (closeParen != -1) {
                            val label = text.substring(i + 1, closeBracket)
                            pushStyle(
                                SpanStyle(
                                    color = CyanAccent,
                                    textDecoration = TextDecoration.Underline,
                                    fontWeight = FontWeight.Medium
                                )
                            )
                            append(label)
                            pop()
                            i = closeParen + 1
                        } else {
                            append(text[i])
                            i++
                        }
                    } else {
                        append(text[i])
                        i++
                    }
                }
                // Italic: *italic*
                text[i] == '*' -> {
                    val end = text.indexOf('*', i + 1)
                    if (end != -1 && end > i + 1) {
                        pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                        append(inside(i + 1, end))
                        pop()
                        i = end + 1
                    } else {
                        append(text[i])
                        i++
                    }
                }
                // Markdown Tag: #tag
                text[i] == '#' && (i == 0 || text[i - 1].isWhitespace()) -> {
                    val end = text.indexOfAny(charArrayOf(' ', '\n', '\t', ',', '.'), i + 1).takeIf { it != -1 } ?: text.length
                    val tagWord = text.substring(i, end)
                    if (tagWord.length > 1 && !tagWord.startsWith("##")) {
                        pushStyle(
                            SpanStyle(
                                color = CyanAccent,
                                fontWeight = FontWeight.SemiBold
                            )
                        )
                        append(tagWord)
                        pop()
                        i = end
                    } else {
                        append(text[i])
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
}
