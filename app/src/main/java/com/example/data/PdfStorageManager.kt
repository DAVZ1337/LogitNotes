package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import com.example.model.PdfDocumentItem
import com.example.model.PdfDrawTool
import com.example.model.PdfStroke
import com.example.model.PdfStrokePoint
import com.example.security.CryptoManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

class PdfStorageManager(
    private val context: Context,
    private val cryptoManager: CryptoManager,
    private val fileManager: VaultFileManager
) {
    private val pdfsDir: File
        get() {
            val preferred = File(fileManager.vaultDir, ".pdfs")
            return try {
                if (!preferred.exists()) preferred.mkdirs()
                if (preferred.exists() && preferred.canWrite()) preferred
                else File(context.filesDir, "LogitNotes/.pdfs").apply { if (!exists()) mkdirs() }
            } catch (_: Exception) {
                File(context.filesDir, "LogitNotes/.pdfs").apply { if (!exists()) mkdirs() }
            }
        }

    private val tempDir: File
        get() = File(context.cacheDir, "pdf_temp").apply {
            if (!exists()) mkdirs()
        }

    private val exportDir: File
        get() = File(context.cacheDir, "exports").apply {
            if (!exists()) mkdirs()
        }

    private val indexFile: File
        get() = File(pdfsDir, "index.enc")

    private fun pdfFileFor(id: String): File = File(pdfsDir, "$id.pdf.enc")
    private fun annotationsFileFor(id: String): File = File(pdfsDir, "${id}_ann.enc")
    private fun tempPdfFileFor(id: String): File = File(tempDir, "$id.pdf")

    suspend fun loadPdfList(): List<PdfDocumentItem> = withContext(Dispatchers.IO) {
        if (!cryptoManager.isUnlocked) return@withContext emptyList()
        val file = indexFile
        if (!file.exists()) return@withContext emptyList()
        try {
            val jsonStr = cryptoManager.decryptString(file.readText(Charsets.UTF_8))
            val arr = JSONArray(jsonStr)
            val result = mutableListOf<PdfDocumentItem>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                result.add(
                    PdfDocumentItem(
                        id = obj.getString("id"),
                        title = obj.optString("title", "PDF"),
                        folder = obj.optString("folder", "General"),
                        pageCount = obj.optInt("pageCount", 0),
                        fileSizeBytes = obj.optLong("fileSizeBytes", 0L),
                        createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
                        updatedAt = obj.optLong("updatedAt", System.currentTimeMillis()),
                        hasAnnotations = obj.optBoolean("hasAnnotations", false),
                        isDeleted = obj.optBoolean("isDeleted", false),
                        deletedAt = if (obj.has("deletedAt") && !obj.isNull("deletedAt")) obj.optLong("deletedAt") else null
                    )
                )
            }
            result.sortedByDescending { it.updatedAt }
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }

    suspend fun loadActivePdfList(): List<PdfDocumentItem> = loadPdfList().filterNot { it.isDeleted }

    suspend fun loadTrashedPdfList(): List<PdfDocumentItem> =
        loadPdfList().filter { it.isDeleted }.sortedByDescending { it.deletedAt ?: it.updatedAt }

    private fun savePdfListSync(items: List<PdfDocumentItem>) {
        if (!cryptoManager.isUnlocked) return
        val arr = JSONArray()
        for (item in items) {
            val obj = JSONObject().apply {
                put("id", item.id)
                put("title", item.title)
                put("folder", item.folder)
                put("pageCount", item.pageCount)
                put("fileSizeBytes", item.fileSizeBytes)
                put("createdAt", item.createdAt)
                put("updatedAt", item.updatedAt)
                put("hasAnnotations", item.hasAnnotations)
                put("isDeleted", item.isDeleted)
                if (item.deletedAt != null) put("deletedAt", item.deletedAt)
            }
            arr.put(obj)
        }
        val encrypted = cryptoManager.encryptString(arr.toString())
        indexFile.writeText(encrypted, Charsets.UTF_8)
    }

    fun resolveDisplayName(uri: Uri): String {
        var name: String? = null
        try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        name = cursor.getString(idx)
                    }
                }
            }
        } catch (_: Exception) {}
        val raw = name?.trim()?.ifBlank { null }
            ?: uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { null }
            ?: "Document.pdf"
        return raw.removeSuffix(".pdf").removeSuffix(".PDF").ifBlank { "Document" }
    }

    suspend fun importPdf(uri: Uri, folder: String): PdfDocumentItem? = withContext(Dispatchers.IO) {
        if (!cryptoManager.isUnlocked) return@withContext null
        try {
            val inputStream = context.contentResolver.openInputStream(uri) ?: return@withContext null
            val rawBytes = inputStream.use { it.readBytes() }
            if (rawBytes.isEmpty()) return@withContext null
            val title = resolveDisplayName(uri)
            importPdfBytes(rawBytes, title, folder)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    suspend fun importPdfBytes(
        rawBytes: ByteArray,
        title: String,
        folder: String
    ): PdfDocumentItem? = withContext(Dispatchers.IO) {
        if (!cryptoManager.isUnlocked || rawBytes.isEmpty()) return@withContext null
        try {
            val id = UUID.randomUUID().toString()
            val cleanTitle = title.trim().removeSuffix(".pdf").removeSuffix(".PDF").ifBlank { "Document" }

            val tempFile = tempPdfFileFor(id)
            tempFile.writeBytes(rawBytes)
            val pageCount = try {
                ParcelFileDescriptor.open(tempFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { renderer ->
                        renderer.pageCount
                    }
                }
            } catch (e: Exception) {
                tempFile.delete()
                throw e
            }

            val encryptedBytes = cryptoManager.encryptBytes(rawBytes)
            pdfFileFor(id).writeBytes(encryptedBytes)

            val now = System.currentTimeMillis()
            val item = PdfDocumentItem(
                id = id,
                title = cleanTitle,
                folder = folder.ifBlank { "General" },
                pageCount = pageCount,
                fileSizeBytes = rawBytes.size.toLong(),
                createdAt = now,
                updatedAt = now,
                hasAnnotations = false,
                isDeleted = false,
                deletedAt = null
            )

            val current = loadPdfList().toMutableList()
            current.add(0, item)
            savePdfListSync(current)
            item
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    suspend fun getDecryptedTempPdf(pdfId: String): File? = withContext(Dispatchers.IO) {
        if (!cryptoManager.isUnlocked) return@withContext null
        try {
            val tempFile = tempPdfFileFor(pdfId)
            if (tempFile.exists() && tempFile.length() > 0L) {
                return@withContext tempFile
            }
            val encFile = pdfFileFor(pdfId)
            if (!encFile.exists()) return@withContext null
            val decryptedBytes = cryptoManager.decryptBytes(encFile.readBytes())
            tempFile.writeBytes(decryptedBytes)
            tempFile
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    suspend fun renamePdf(pdfId: String, newTitle: String): List<PdfDocumentItem> = withContext(Dispatchers.IO) {
        val clean = newTitle.trim()
        if (clean.isBlank()) return@withContext loadPdfList()
        val updated = loadPdfList().map { item ->
            if (item.id == pdfId) item.copy(title = clean, updatedAt = System.currentTimeMillis())
            else item
        }
        savePdfListSync(updated)
        updated
    }

    suspend fun renameFolder(oldFolder: String, newFolder: String): List<PdfDocumentItem> = withContext(Dispatchers.IO) {
        val current = loadPdfList()
        var changed = false
        val updated = current.map { item ->
            if (item.folder.equals(oldFolder, ignoreCase = true)) {
                changed = true
                item.copy(folder = newFolder)
            } else {
                item
            }
        }
        if (changed) savePdfListSync(updated)
        updated
    }

    suspend fun deletePdf(pdfId: String): List<PdfDocumentItem> = movePdfToTrash(pdfId)

    suspend fun movePdfToTrash(pdfId: String): List<PdfDocumentItem> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val updated = loadPdfList().map { item ->
            if (item.id == pdfId) item.copy(isDeleted = true, deletedAt = now)
            else item
        }
        savePdfListSync(updated)
        updated
    }

    suspend fun restorePdf(pdfId: String): List<PdfDocumentItem> = withContext(Dispatchers.IO) {
        val updated = loadPdfList().map { item ->
            if (item.id == pdfId) item.copy(isDeleted = false, deletedAt = null, updatedAt = System.currentTimeMillis())
            else item
        }
        savePdfListSync(updated)
        updated
    }

    suspend fun permanentlyDeletePdf(pdfId: String): List<PdfDocumentItem> = withContext(Dispatchers.IO) {
        try { pdfFileFor(pdfId).delete() } catch (_: Exception) {}
        try { annotationsFileFor(pdfId).delete() } catch (_: Exception) {}
        try { tempPdfFileFor(pdfId).delete() } catch (_: Exception) {}
        val updated = loadPdfList().filterNot { it.id == pdfId }
        savePdfListSync(updated)
        updated
    }

    suspend fun emptyPdfTrash(): List<PdfDocumentItem> = withContext(Dispatchers.IO) {
        val all = loadPdfList()
        val toDelete = all.filter { it.isDeleted }
        for (item in toDelete) {
            try { pdfFileFor(item.id).delete() } catch (_: Exception) {}
            try { annotationsFileFor(item.id).delete() } catch (_: Exception) {}
            try { tempPdfFileFor(item.id).delete() } catch (_: Exception) {}
        }
        val remaining = all.filterNot { it.isDeleted }
        savePdfListSync(remaining)
        remaining
    }

    suspend fun reEncryptAllPdfs(
        oldDecryptString: (String) -> String,
        newEncryptString: (String) -> String,
        oldDecryptBytes: (ByteArray) -> ByteArray,
        newEncryptBytes: (ByteArray) -> ByteArray
    ) = withContext(Dispatchers.IO) {
        val dir = pdfsDir
        val files = dir.listFiles() ?: return@withContext
        for (file in files) {
            when {
                file.name == "index.enc" || file.name.endsWith("_ann.enc") -> {
                    val plain = oldDecryptString(file.readText(Charsets.UTF_8))
                    file.writeText(newEncryptString(plain), Charsets.UTF_8)
                }
                file.name.endsWith(".pdf.enc") -> {
                    val plain = oldDecryptBytes(file.readBytes())
                    file.writeBytes(newEncryptBytes(plain))
                }
            }
        }
    }

    suspend fun loadAnnotations(pdfId: String): Map<Int, List<PdfStroke>> = withContext(Dispatchers.IO) {
        if (!cryptoManager.isUnlocked) return@withContext emptyMap()
        val file = annotationsFileFor(pdfId)
        if (!file.exists()) return@withContext emptyMap()
        try {
            val jsonStr = cryptoManager.decryptString(file.readText(Charsets.UTF_8))
            val root = JSONObject(jsonStr)
            val map = mutableMapOf<Int, List<PdfStroke>>()
            val keys = root.keys()
            while (keys.hasNext()) {
                val pageKey = keys.next()
                val pageIndex = pageKey.toIntOrNull() ?: continue
                val strokeArr = root.getJSONArray(pageKey)
                val strokes = mutableListOf<PdfStroke>()
                for (i in 0 until strokeArr.length()) {
                    val sObj = strokeArr.getJSONObject(i)
                    val toolName = sObj.optString("tool", PdfDrawTool.PEN.name)
                    val tool = try { PdfDrawTool.valueOf(toolName) } catch (_: Exception) { PdfDrawTool.PEN }
                    val ptsArr = sObj.getJSONArray("points")
                    val points = ArrayList<PdfStrokePoint>(ptsArr.length() / 2)
                    var j = 0
                    while (j + 1 < ptsArr.length()) {
                        points.add(PdfStrokePoint(ptsArr.getDouble(j).toFloat(), ptsArr.getDouble(j + 1).toFloat()))
                        j += 2
                    }
                    if (points.isNotEmpty()) {
                        strokes.add(
                            PdfStroke(
                                id = sObj.optString("id", UUID.randomUUID().toString()),
                                tool = tool,
                                colorArgb = sObj.optLong("color", tool.defaultColorArgb),
                                widthRatio = sObj.optDouble("width", tool.defaultWidthRatio.toDouble()).toFloat(),
                                alpha = sObj.optDouble("alpha", tool.defaultAlpha.toDouble()).toFloat(),
                                points = points
                            )
                        )
                    }
                }
                if (strokes.isNotEmpty()) {
                    map[pageIndex] = strokes
                }
            }
            map
        } catch (e: Exception) {
            e.printStackTrace()
            emptyMap()
        }
    }

    suspend fun saveAnnotations(
        pdfId: String,
        annotations: Map<Int, List<PdfStroke>>
    ) = withContext(Dispatchers.IO) {
        if (!cryptoManager.isUnlocked) return@withContext
        try {
            val nonEmpty = annotations.filterValues { it.isNotEmpty() }
            if (nonEmpty.isEmpty()) {
                val file = annotationsFileFor(pdfId)
                if (file.exists()) file.delete()
            } else {
                val root = JSONObject()
                for ((pageIdx, strokes) in nonEmpty) {
                    val strokeArr = JSONArray()
                    for (stroke in strokes) {
                        val ptsArr = JSONArray()
                        for (pt in stroke.points) {
                            ptsArr.put(pt.x.toDouble())
                            ptsArr.put(pt.y.toDouble())
                        }
                        val sObj = JSONObject().apply {
                            put("id", stroke.id)
                            put("tool", stroke.tool.name)
                            put("color", stroke.colorArgb)
                            put("width", stroke.widthRatio.toDouble())
                            put("alpha", stroke.alpha.toDouble())
                            put("points", ptsArr)
                        }
                        strokeArr.put(sObj)
                    }
                    root.put(pageIdx.toString(), strokeArr)
                }
                val encrypted = cryptoManager.encryptString(root.toString())
                annotationsFileFor(pdfId).writeText(encrypted, Charsets.UTF_8)
            }

            // Update metadata hasAnnotations flag and updatedAt
            val current = loadPdfList()
            val hasAny = nonEmpty.isNotEmpty()
            val updated = current.map { item ->
                if (item.id == pdfId) item.copy(
                    hasAnnotations = hasAny,
                    updatedAt = System.currentTimeMillis()
                ) else item
            }
            savePdfListSync(updated)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    suspend fun exportAnnotatedPdf(
        pdfItem: PdfDocumentItem,
        annotations: Map<Int, List<PdfStroke>>
    ): File? = withContext(Dispatchers.IO) {
        val tempInput = getDecryptedTempPdf(pdfItem.id) ?: return@withContext null
        val safeTitle = fileManager.sanitizeFileName(pdfItem.title).ifBlank { "document" }
        val outFile = File(exportDir, "${safeTitle}_annotated.pdf")
        val pdfDocument = PdfDocument()

        try {
            ParcelFileDescriptor.open(tempInput, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        strokeJoin = Paint.Join.ROUND
                    }

                    for (pageIndex in 0 until renderer.pageCount) {
                        val page = renderer.openPage(pageIndex)
                        val pageW = page.width
                        val pageH = page.height

                        // Render at ~2x capped at 1600px max dimension for sharp text and bounded memory
                        val maxSide = maxOf(pageW, pageH).coerceAtLeast(1)
                        val renderScale = (1600f / maxSide).coerceIn(1f, 2f)
                        val bmpW = (pageW * renderScale).toInt().coerceAtLeast(1)
                        val bmpH = (pageH * renderScale).toInt().coerceAtLeast(1)

                        val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                        bitmap.eraseColor(Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                        page.close()

                        // Draw user strokes onto the rendered bitmap
                        val pageStrokes = annotations[pageIndex]
                        if (!pageStrokes.isNullOrEmpty()) {
                            val canvas = Canvas(bitmap)
                            for (stroke in pageStrokes) {
                                if (stroke.points.isEmpty()) continue
                                val baseColor = stroke.colorArgb.toInt()
                                paint.color = baseColor
                                paint.alpha = (stroke.alpha * 255f).toInt().coerceIn(0, 255)
                                paint.strokeWidth = (stroke.widthRatio * bmpW).coerceAtLeast(1.5f)
                                paint.strokeCap = if (stroke.tool == PdfDrawTool.HIGHLIGHTER) {
                                    Paint.Cap.SQUARE
                                } else {
                                    Paint.Cap.ROUND
                                }

                                if (stroke.points.size == 1) {
                                    val pt = stroke.points[0]
                                    val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                        style = Paint.Style.FILL
                                        color = baseColor
                                        alpha = paint.alpha
                                    }
                                    canvas.drawCircle(
                                        pt.x * bmpW,
                                        pt.y * bmpH,
                                        paint.strokeWidth / 2f,
                                        dotPaint
                                    )
                                } else {
                                    val path = Path()
                                    val first = stroke.points[0]
                                    path.moveTo(first.x * bmpW, first.y * bmpH)
                                    for (k in 1 until stroke.points.size) {
                                        val prev = stroke.points[k - 1]
                                        val curr = stroke.points[k]
                                        val midX = ((prev.x + curr.x) / 2f) * bmpW
                                        val midY = ((prev.y + curr.y) / 2f) * bmpH
                                        path.quadTo(prev.x * bmpW, prev.y * bmpH, midX, midY)
                                    }
                                    val last = stroke.points.last()
                                    path.lineTo(last.x * bmpW, last.y * bmpH)
                                    canvas.drawPath(path, paint)
                                }
                            }
                        }

                        val pageInfo = PdfDocument.PageInfo.Builder(pageW, pageH, pageIndex + 1).create()
                        val outPage = pdfDocument.startPage(pageInfo)
                        val destRect = android.graphics.Rect(0, 0, pageW, pageH)
                        outPage.canvas.drawBitmap(bitmap, null, destRect, Paint(Paint.FILTER_BITMAP_FLAG))
                        pdfDocument.finishPage(outPage)
                        bitmap.recycle()
                    }
                }
            }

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

    fun clearTempFiles() {
        try {
            tempDir.listFiles()?.forEach { it.delete() }
        } catch (_: Exception) {}
    }

    fun removeTempFile(pdfId: String) {
        try {
            tempPdfFileFor(pdfId).delete()
        } catch (_: Exception) {}
    }
}
