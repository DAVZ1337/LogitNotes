package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import com.example.model.Note
import com.example.model.NoteAttachment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class NotePdfExporter(
    private val context: Context,
    private val fileManager: VaultFileManager
) {
    private val exportDir: File
        get() = File(context.cacheDir, "exports").apply {
            if (!exists()) mkdirs()
        }

    companion object {
        // A4 in PostScript points (72 dpi)
        private const val PAGE_WIDTH = 595
        private const val PAGE_HEIGHT = 842
        private const val MARGIN_H = 44f
        private const val MARGIN_TOP = 48f
        private const val MARGIN_BOTTOM = 50f
        private val CONTENT_WIDTH = (PAGE_WIDTH - MARGIN_H * 2f).toInt()
        private val IMAGE_EMBED_REGEX = Regex("""!\[([^\]]*)\]\(attachment://([^)]+)\)""")
    }

    suspend fun exportNoteToPdf(
        note: Note,
        attachments: List<NoteAttachment>,
        loadAttachmentBytes: suspend (String) -> ByteArray?
    ): File? = withContext(Dispatchers.IO) {
        val pdfDocument = PdfDocument()
        val safeTitle = fileManager.sanitizeFileName(note.title).ifBlank { "note" }
        val outFile = File(exportDir, "$safeTitle.pdf")
        val dateStr = SimpleDateFormat("dd MMM yyyy · HH:mm", Locale.getDefault()).format(Date(note.updatedAt))

        var pageNumber = 1
        var currentPage = pdfDocument.startPage(
            PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
        )
        var canvas = currentPage.canvas
        var y = MARGIN_TOP

        val renderedAttachmentIds = mutableSetOf<String>()

        fun drawFooter() {
            val footerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#8A8377")
                textSize = 9f
                typeface = Typeface.create(Typeface.SERIF, Typeface.NORMAL)
            }
            val label = "LogitNotes · $pageNumber"
            val tw = footerPaint.measureText(label)
            canvas.drawText(label, (PAGE_WIDTH - tw) / 2f, PAGE_HEIGHT - 24f, footerPaint)
        }

        fun newPage() {
            drawFooter()
            pdfDocument.finishPage(currentPage)
            pageNumber++
            currentPage = pdfDocument.startPage(
                PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
            )
            canvas = currentPage.canvas
            y = MARGIN_TOP
        }

        fun ensureSpace(neededHeight: Float) {
            if (y + neededHeight > PAGE_HEIGHT - MARGIN_BOTTOM) {
                newPage()
            }
        }

        fun drawFormattedText(
            spanned: CharSequence,
            textSize: Float,
            color: Int,
            typeface: Typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL),
            indentPx: Float = 0f,
            lineSpacingMult: Float = 1.28f,
            extraBottom: Float = 5f,
            widthOverride: Int = (CONTENT_WIDTH - indentPx.toInt()).coerceAtLeast(100)
        ) {
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                this.textSize = textSize
                this.color = color
                this.typeface = typeface
            }
            val layout = StaticLayout.Builder
                .obtain(spanned, 0, spanned.length, paint, widthOverride)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(0f, lineSpacingMult)
                .setIncludePad(false)
                .build()

            ensureSpace(layout.height.toFloat().coerceAtMost(PAGE_HEIGHT - MARGIN_TOP - MARGIN_BOTTOM))
            canvas.save()
            canvas.translate(MARGIN_H + indentPx, y)
            layout.draw(canvas)
            canvas.restore()
            y += layout.height + extraBottom
        }

        fun drawImageBytes(bytes: ByteArray, caption: String?) {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOpts)
            if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return

            val maxDecodeSide = 1200
            var sampleSize = 1
            while (boundsOpts.outWidth / sampleSize > maxDecodeSide || boundsOpts.outHeight / sampleSize > maxDecodeSide) {
                sampleSize *= 2
            }
            val bmp = BitmapFactory.decodeByteArray(
                bytes, 0, bytes.size,
                BitmapFactory.Options().apply { inSampleSize = sampleSize }
            ) ?: return

            try {
                val maxW = CONTENT_WIDTH.toFloat()
                val maxH = 380f
                val ratio = minOf(maxW / bmp.width.toFloat(), maxH / bmp.height.toFloat(), 1f)
                val drawW = bmp.width * ratio
                val drawH = bmp.height * ratio
                val captionSpace = if (!caption.isNullOrBlank()) 22f else 0f

                ensureSpace(drawH + captionSpace + 14f)

                val left = MARGIN_H + (maxW - drawW) / 2f
                val destRect = RectF(left, y, left + drawW, y + drawH)
                val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    color = Color.parseColor("#E0DBD1")
                    strokeWidth = 1f
                }
                canvas.drawBitmap(bmp, null, destRect, Paint(Paint.FILTER_BITMAP_FLAG))
                canvas.drawRoundRect(destRect, 4f, 4f, borderPaint)
                y += drawH + 6f

                if (!caption.isNullOrBlank()) {
                    drawFormattedText(
                        spanned = caption,
                        textSize = 9.5f,
                        color = Color.parseColor("#6E685E"),
                        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.ITALIC),
                        extraBottom = 10f
                    )
                } else {
                    y += 8f
                }
            } finally {
                bmp.recycle()
            }
        }

        try {
            // Header block
            drawFormattedText(
                spanned = note.title.ifBlank { "Untitled" },
                textSize = 23f,
                color = Color.parseColor("#1E1E1C"),
                typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD),
                lineSpacingMult = 1.15f,
                extraBottom = 6f
            )

            val metaParts = mutableListOf<String>()
            if (note.folder.isNotBlank()) metaParts.add("📁 ${note.folder}")
            metaParts.add(dateStr)
            if (note.tags.isNotEmpty()) metaParts.add(note.tags.joinToString(" ") { "#$it" })
            drawFormattedText(
                spanned = metaParts.joinToString("   ·   "),
                textSize = 9.5f,
                color = Color.parseColor("#6B665D"),
                extraBottom = 10f
            )

            val dividerPaint = Paint().apply {
                color = Color.parseColor("#DDD7CC")
                strokeWidth = 1f
            }
            canvas.drawLine(MARGIN_H, y, PAGE_WIDTH - MARGIN_H, y, dividerPaint)
            y += 16f

            // Body lines
            val lines = note.content.lines()
            var inCodeBlock = false
            val codeBuilder = StringBuilder()

            fun flushCodeBlock() {
                val code = codeBuilder.toString().trimEnd()
                codeBuilder.clear()
                if (code.isEmpty()) return
                val codePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    textSize = 9.5f
                    color = Color.parseColor("#0F3D2E")
                    typeface = Typeface.MONOSPACE
                }
                val layout = StaticLayout.Builder
                    .obtain(code, 0, code.length, codePaint, CONTENT_WIDTH - 20)
                    .setLineSpacing(0f, 1.25f)
                    .setIncludePad(false)
                    .build()
                val blockH = layout.height + 16f
                ensureSpace(blockH + 6f)
                val bgRect = RectF(MARGIN_H, y, PAGE_WIDTH - MARGIN_H, y + blockH)
                val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F1EFEA") }
                val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    color = Color.parseColor("#DFDBD2")
                    strokeWidth = 0.8f
                }
                canvas.drawRoundRect(bgRect, 6f, 6f, bgPaint)
                canvas.drawRoundRect(bgRect, 6f, 6f, strokePaint)
                canvas.save()
                canvas.translate(MARGIN_H + 10f, y + 8f)
                layout.draw(canvas)
                canvas.restore()
                y += blockH + 8f
            }

            for (rawLine in lines) {
                val trimmed = rawLine.trim()
                if (trimmed.startsWith("```")) {
                    if (inCodeBlock) {
                        flushCodeBlock()
                        inCodeBlock = false
                    } else {
                        inCodeBlock = true
                    }
                    continue
                }
                if (inCodeBlock) {
                    codeBuilder.append(rawLine).append('\n')
                    continue
                }

                // Embedded image syntax: ![caption](attachment://id)
                val imgMatch = IMAGE_EMBED_REGEX.find(trimmed)
                if (imgMatch != null && trimmed == imgMatch.value) {
                    val caption = imgMatch.groupValues[1].takeIf { it.isNotBlank() && it != "image" }
                    val attId = imgMatch.groupValues[2]
                    val bytes = loadAttachmentBytes(attId)
                    if (bytes != null) {
                        renderedAttachmentIds.add(attId)
                        drawImageBytes(bytes, caption)
                    }
                    continue
                }

                when {
                    trimmed == "---" || trimmed == "***" || trimmed == "___" -> {
                        ensureSpace(16f)
                        y += 6f
                        canvas.drawLine(MARGIN_H, y, PAGE_WIDTH - MARGIN_H, y, dividerPaint)
                        y += 10f
                    }
                    trimmed.startsWith("#### ") -> {
                        y += 4f
                        drawFormattedText(
                            spanned = parseInlineToSpannable(trimmed.removePrefix("#### ")),
                            textSize = 12.5f,
                            color = Color.parseColor("#1D4B3D"),
                            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD),
                            extraBottom = 4f
                        )
                    }
                    trimmed.startsWith("### ") -> {
                        y += 6f
                        drawFormattedText(
                            spanned = parseInlineToSpannable(trimmed.removePrefix("### ")),
                            textSize = 14f,
                            color = Color.parseColor("#1D4B3D"),
                            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD),
                            extraBottom = 5f
                        )
                    }
                    trimmed.startsWith("## ") -> {
                        y += 8f
                        drawFormattedText(
                            spanned = parseInlineToSpannable(trimmed.removePrefix("## ")),
                            textSize = 16f,
                            color = Color.parseColor("#1E1E1C"),
                            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD),
                            extraBottom = 6f
                        )
                    }
                    trimmed.startsWith("# ") -> {
                        y += 10f
                        drawFormattedText(
                            spanned = parseInlineToSpannable(trimmed.removePrefix("# ")),
                            textSize = 19f,
                            color = Color.parseColor("#1E1E1C"),
                            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD),
                            extraBottom = 7f
                        )
                    }
                    trimmed.startsWith("- [ ] ") || trimmed.startsWith("* [ ] ") -> {
                        val sp = parseInlineToSpannable("☐  " + trimmed.substring(6))
                        drawFormattedText(sp, 11.2f, Color.parseColor("#2A2825"), indentPx = 8f, extraBottom = 4f)
                    }
                    trimmed.startsWith("- [x] ") || trimmed.startsWith("* [x] ") ||
                            trimmed.startsWith("- [X] ") || trimmed.startsWith("* [X] ") -> {
                        val sp = SpannableStringBuilder("☑  " + trimmed.substring(6))
                        sp.setSpan(StrikethroughSpan(), 3, sp.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        sp.setSpan(ForegroundColorSpan(Color.parseColor("#7D786F")), 0, sp.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        drawFormattedText(sp, 11.2f, Color.parseColor("#7D786F"), indentPx = 8f, extraBottom = 4f)
                    }
                    trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
                        val sp = parseInlineToSpannable("•  " + trimmed.substring(2))
                        drawFormattedText(sp, 11.2f, Color.parseColor("#2A2825"), indentPx = 10f, extraBottom = 4f)
                    }
                    trimmed.matches(Regex("^\\d+\\.\\s.*")) -> {
                        val sp = parseInlineToSpannable(trimmed)
                        drawFormattedText(sp, 11.2f, Color.parseColor("#2A2825"), indentPx = 10f, extraBottom = 4f)
                    }
                    trimmed.startsWith("> ") -> {
                        val quoteText = parseInlineToSpannable(trimmed.removePrefix("> "))
                        val quotePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                            textSize = 11f
                            color = Color.parseColor("#544F47")
                            typeface = Typeface.create(Typeface.SERIF, Typeface.ITALIC)
                        }
                        val layout = StaticLayout.Builder
                            .obtain(quoteText, 0, quoteText.length, quotePaint, CONTENT_WIDTH - 22)
                            .setLineSpacing(0f, 1.25f)
                            .setIncludePad(false)
                            .build()
                        val boxH = layout.height + 10f
                        ensureSpace(boxH + 6f)
                        val barPaint = Paint().apply { color = Color.parseColor("#2B6E5B") }
                        val bgPaint = Paint().apply { color = Color.parseColor("#F5F2EC") }
                        canvas.drawRect(MARGIN_H, y, PAGE_WIDTH - MARGIN_H, y + boxH, bgPaint)
                        canvas.drawRect(MARGIN_H, y, MARGIN_H + 3.5f, y + boxH, barPaint)
                        canvas.save()
                        canvas.translate(MARGIN_H + 14f, y + 5f)
                        layout.draw(canvas)
                        canvas.restore()
                        y += boxH + 6f
                    }
                    trimmed.isNotEmpty() -> {
                        drawFormattedText(
                            spanned = parseInlineToSpannable(rawLine),
                            textSize = 11.2f,
                            color = Color.parseColor("#2A2825"),
                            extraBottom = 5f
                        )
                    }
                    else -> {
                        y += 7f
                    }
                }
            }
            if (inCodeBlock && codeBuilder.isNotEmpty()) {
                flushCodeBlock()
            }

            // Append any image attachments that weren't embedded inline
            val unembeddedImages = attachments.filter {
                it.mimeType.startsWith("image/") && it.id !in renderedAttachmentIds
            }
            if (unembeddedImages.isNotEmpty()) {
                y += 12f
                ensureSpace(40f)
                canvas.drawLine(MARGIN_H, y, PAGE_WIDTH - MARGIN_H, y, dividerPaint)
                y += 12f
                for (att in unembeddedImages) {
                    val bytes = loadAttachmentBytes(att.id) ?: continue
                    drawImageBytes(bytes, att.fileName)
                }
            }

            drawFooter()
            pdfDocument.finishPage(currentPage)

            FileOutputStream(outFile).use { fos ->
                pdfDocument.writeTo(fos)
            }
            outFile
        } catch (e: Exception) {
            e.printStackTrace()
            null
        } finally {
            pdfDocument.close()
        }
    }

    private fun parseInlineToSpannable(text: String): SpannableStringBuilder {
        val out = SpannableStringBuilder()
        var i = 0
        while (i < text.length) {
            // On paper a link to another note is only its text
            val link = if (text.startsWith("[[", i)) NOTE_LINK.matchAt(text, i) else null
            if (link != null) {
                out.append(shownText(link))
                i = link.range.last + 1
                continue
            }
            when {
                text[i] == '`' -> {
                    val end = text.indexOf('`', i + 1)
                    if (end != -1) {
                        val start = out.length
                        out.append(text.substring(i + 1, end))
                        out.setSpan(TypefaceSpan("monospace"), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        out.setSpan(BackgroundColorSpan(Color.parseColor("#ECE8E0")), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        out.setSpan(RelativeSizeSpan(0.92f), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        i = end + 1
                    } else {
                        out.append(text[i])
                        i++
                    }
                }
                text.startsWith("**", i) -> {
                    val end = text.indexOf("**", i + 2)
                    if (end != -1) {
                        val start = out.length
                        out.append(text.substring(i + 2, end))
                        out.setSpan(StyleSpan(Typeface.BOLD), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        i = end + 2
                    } else {
                        out.append("**")
                        i += 2
                    }
                }
                text.startsWith("~~", i) -> {
                    val end = text.indexOf("~~", i + 2)
                    if (end != -1) {
                        val start = out.length
                        out.append(text.substring(i + 2, end))
                        out.setSpan(StrikethroughSpan(), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        i = end + 2
                    } else {
                        out.append("~~")
                        i += 2
                    }
                }
                text.startsWith("==", i) -> {
                    val end = text.indexOf("==", i + 2)
                    if (end != -1) {
                        val start = out.length
                        out.append(text.substring(i + 2, end))
                        out.setSpan(BackgroundColorSpan(Color.parseColor("#FEF08A")), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        i = end + 2
                    } else {
                        out.append("==")
                        i += 2
                    }
                }
                text[i] == '[' -> {
                    val closeBracket = text.indexOf(']', i + 1)
                    if (closeBracket != -1 && closeBracket + 1 < text.length && text[closeBracket + 1] == '(') {
                        val closeParen = text.indexOf(')', closeBracket + 2)
                        if (closeParen != -1) {
                            val label = text.substring(i + 1, closeBracket)
                            val start = out.length
                            out.append(label)
                            out.setSpan(ForegroundColorSpan(Color.parseColor("#1D4ED8")), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                            i = closeParen + 1
                        } else {
                            out.append(text[i])
                            i++
                        }
                    } else {
                        out.append(text[i])
                        i++
                    }
                }
                text[i] == '*' -> {
                    val end = text.indexOf('*', i + 1)
                    if (end != -1 && end > i + 1) {
                        val start = out.length
                        out.append(text.substring(i + 1, end))
                        out.setSpan(StyleSpan(Typeface.ITALIC), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        i = end + 1
                    } else {
                        out.append(text[i])
                        i++
                    }
                }
                else -> {
                    out.append(text[i])
                    i++
                }
            }
        }
        return out
    }
}
