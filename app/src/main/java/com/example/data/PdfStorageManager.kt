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
import kotlinx.coroutines.sync.withLock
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

    // The lock is taken before switching threads so that saves keep the order they were requested in
    private suspend fun <T> withStorage(block: () -> T): T =
        fileManager.storageMutex.withLock { withContext(Dispatchers.IO) { block() } }

    suspend fun loadPdfList(): List<PdfDocumentItem> = withStorage {
        if (!cryptoManager.isUnlocked) return@withStorage emptyList()
        try {
            readIndex()
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }

    /**
     * Reads the index. Throws if it exists but cannot be read, so that callers about to write it
     * never mistake a read error for an empty list. Must run inside [withStorage].
     */
    private fun readIndex(): List<PdfDocumentItem> {
        check(cryptoManager.isUnlocked) { "Vault is locked" }
        val file = indexFile
        val current: List<PdfDocumentItem> = if (!file.exists()) {
            emptyList()
        } else {
            val payload = file.readText(Charsets.UTF_8)
            try {
                decodeIndex(payload)
            } catch (e: Exception) {
                check(cryptoManager.isUnlocked) { "Vault is locked" }
                e.printStackTrace()
                rebuildDamagedIndex(file)
            }
        }
        return mergeIndexesKeptByMove(current).sortedByDescending { it.updatedAt }
    }

    /** Keeps the damaged index aside and lists the documents that are still on disk. */
    private fun rebuildDamagedIndex(file: File): List<PdfDocumentItem> {
        val suffix = ".pdf.enc"
        val rebuilt = pdfsDir.listFiles().orEmpty()
            .filter { it.name.endsWith(suffix) }
            .map {
                val id = it.name.removeSuffix(suffix)
                PdfDocumentItem(
                    id = id,
                    title = "PDF ${id.take(6)}",
                    fileSizeBytes = it.length(),
                    createdAt = it.lastModified(),
                    updatedAt = it.lastModified(),
                    hasAnnotations = annotationsFileFor(id).exists()
                )
            }
        file.copyTo(File(pdfsDir, "index.enc.damaged-${System.currentTimeMillis()}"))
        writeIndex(rebuilt)
        return rebuilt
    }

    /** Recovers entries from an index that was already in the folder when the vault moved to it. */
    private fun mergeIndexesKeptByMove(current: List<PdfDocumentItem>): List<PdfDocumentItem> {
        val kept = pdfsDir.listFiles().orEmpty().filter { it.name.startsWith("index.enc.old-") }
        var merged = current
        for (file in kept) {
            try {
                val known = merged.map { it.id }.toSet()
                val recovered = decodeIndex(file.readText(Charsets.UTF_8))
                    .filter { it.id !in known && pdfFileFor(it.id).exists() }
                merged = merged + recovered
                writeIndex(merged)
                file.delete()
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
        return merged
    }

    /** Applies [change] to the index as one step. If it fails, the index on disk is left as it was. */
    private suspend fun updateIndex(
        change: (List<PdfDocumentItem>) -> List<PdfDocumentItem>
    ): Boolean = withStorage {
        try {
            writeIndex(change(readIndex()))
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    private fun decodeIndex(payload: String): List<PdfDocumentItem> {
        val arr = JSONArray(cryptoManager.decryptString(payload))
        return (0 until arr.length()).map { i ->
            val obj = arr.getJSONObject(i)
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
        }
    }

    suspend fun loadActivePdfList(): List<PdfDocumentItem> = loadPdfList().filterNot { it.isDeleted }

    suspend fun loadTrashedPdfList(): List<PdfDocumentItem> =
        loadPdfList().filter { it.isDeleted }.sortedByDescending { it.deletedAt ?: it.updatedAt }

    private fun writeIndex(items: List<PdfDocumentItem>) {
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
        VaultFileManager.writeAtomically(indexFile, encrypted.toByteArray(Charsets.UTF_8))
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
    ): PdfDocumentItem? = withStorage {
        if (!cryptoManager.isUnlocked || rawBytes.isEmpty()) return@withStorage null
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
            VaultFileManager.writeAtomically(pdfFileFor(id), encryptedBytes)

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

            try {
                writeIndex(listOf(item) + readIndex())
            } catch (e: Exception) {
                pdfFileFor(id).delete()
                tempFile.delete()
                throw e
            }
            item
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    suspend fun getDecryptedTempPdf(pdfId: String): File? = withStorage {
        if (!cryptoManager.isUnlocked) return@withStorage null
        try {
            val tempFile = tempPdfFileFor(pdfId)
            if (tempFile.exists() && tempFile.length() > 0L) {
                return@withStorage tempFile
            }
            val encFile = pdfFileFor(pdfId)
            if (!encFile.exists()) return@withStorage null
            val decryptedBytes = cryptoManager.decryptBytes(encFile.readBytes())
            tempFile.writeBytes(decryptedBytes)
            tempFile
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    suspend fun renamePdf(pdfId: String, newTitle: String): Boolean {
        val clean = newTitle.trim()
        if (clean.isBlank()) return false
        return updateIndex { items ->
            items.map {
                if (it.id == pdfId) it.copy(title = clean, updatedAt = System.currentTimeMillis()) else it
            }
        }
    }

    suspend fun renameFolder(oldFolder: String, newFolder: String): Boolean = updateIndex { items ->
        items.map { if (it.folder.equals(oldFolder, ignoreCase = true)) it.copy(folder = newFolder) else it }
    }

    suspend fun movePdfToTrash(pdfId: String): Boolean = updateIndex { items ->
        items.map {
            if (it.id == pdfId) it.copy(isDeleted = true, deletedAt = System.currentTimeMillis()) else it
        }
    }

    suspend fun restorePdf(pdfId: String): Boolean = updateIndex { items ->
        items.map {
            if (it.id == pdfId) {
                it.copy(isDeleted = false, deletedAt = null, updatedAt = System.currentTimeMillis())
            } else {
                it
            }
        }
    }

    suspend fun permanentlyDeletePdf(pdfId: String): Boolean {
        val removed = updateIndex { items -> items.filterNot { it.id == pdfId } }
        if (removed) withStorage { deleteFilesOf(pdfId) }
        return removed
    }

    suspend fun emptyPdfTrash(): Boolean {
        var trashedIds = emptyList<String>()
        val removed = updateIndex { items ->
            trashedIds = items.filter { it.isDeleted }.map { it.id }
            items.filterNot { it.isDeleted }
        }
        if (removed) withStorage { trashedIds.forEach { deleteFilesOf(it) } }
        return removed
    }

    private fun deleteFilesOf(pdfId: String) {
        pdfFileFor(pdfId).delete()
        annotationsFileFor(pdfId).delete()
        tempPdfFileFor(pdfId).delete()
    }

    suspend fun loadAnnotations(pdfId: String): Map<Int, List<PdfStroke>> = withStorage {
        if (!cryptoManager.isUnlocked) return@withStorage emptyMap()
        val file = annotationsFileFor(pdfId)
        if (!file.exists()) return@withStorage emptyMap()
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
    ) = withStorage {
        if (!cryptoManager.isUnlocked) return@withStorage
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
                VaultFileManager.writeAtomically(
                    annotationsFileFor(pdfId),
                    encrypted.toByteArray(Charsets.UTF_8)
                )
            }

            // Update metadata hasAnnotations flag and updatedAt
            val current = readIndex()
            val hasAny = nonEmpty.isNotEmpty()
            val updated = current.map { item ->
                if (item.id == pdfId) item.copy(
                    hasAnnotations = hasAny,
                    updatedAt = System.currentTimeMillis()
                ) else item
            }
            writeIndex(updated)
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
