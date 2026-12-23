package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.pdf.PdfDocument
import com.example.model.CanvasBackground
import com.example.model.NoteCanvasData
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

class CanvasStorageManager(
    private val context: Context,
    private val cryptoManager: CryptoManager,
    private val fileManager: VaultFileManager
) {
    private val canvasDir: File
        get() {
            val preferred = File(fileManager.vaultDir, ".canvases")
            return try {
                if (!preferred.exists()) preferred.mkdirs()
                if (preferred.exists() && preferred.canWrite()) preferred
                else File(context.filesDir, "LogitNotes/.canvases").apply { if (!exists()) mkdirs() }
            } catch (_: Exception) {
                File(context.filesDir, "LogitNotes/.canvases").apply { if (!exists()) mkdirs() }
            }
        }

    private val exportDir: File
        get() = File(context.cacheDir, "exports").apply {
            if (!exists()) mkdirs()
        }

    private fun canvasFileFor(noteId: String): File = File(canvasDir, "${noteId}_canvas.enc")

    fun hasCanvas(noteId: String): Boolean {
        val file = canvasFileFor(noteId)
        return file.exists() && file.length() > 0L
    }

    suspend fun loadCanvas(noteId: String): NoteCanvasData = withContext(Dispatchers.IO) {
        if (!cryptoManager.isUnlocked) return@withContext NoteCanvasData(noteId = noteId)
        val file = canvasFileFor(noteId)
        if (!file.exists()) return@withContext NoteCanvasData(noteId = noteId)
        try {
            val jsonStr = cryptoManager.decryptString(file.readText(Charsets.UTF_8))
            decodeCanvasJson(noteId, jsonStr)
        } catch (e: Exception) {
            e.printStackTrace()
            NoteCanvasData(noteId = noteId)
        }
    }

    suspend fun saveCanvas(data: NoteCanvasData) = withContext(Dispatchers.IO) {
        if (!cryptoManager.isUnlocked) return@withContext
        try {
            val file = canvasFileFor(data.noteId)
            if (data.strokes.isEmpty() && data.background == CanvasBackground.DOTS) {
                if (file.exists()) file.delete()
                return@withContext
            }
            val json = encodeCanvasJson(data)
            val encrypted = cryptoManager.encryptString(json)
            file.writeText(encrypted, Charsets.UTF_8)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    suspend fun deleteCanvas(noteId: String) = withContext(Dispatchers.IO) {
        try {
            val file = canvasFileFor(noteId)
            if (file.exists()) file.delete()
        } catch (_: Exception) {}
    }

    suspend fun reEncryptAllCanvases(
        oldDecryptString: (String) -> String,
        newEncryptString: (String) -> String
    ) = withContext(Dispatchers.IO) {
        val files = canvasDir.listFiles() ?: return@withContext
        for (file in files) {
            if (file.name.endsWith("_canvas.enc")) {
                val plain = oldDecryptString(file.readText(Charsets.UTF_8))
                file.writeText(newEncryptString(plain), Charsets.UTF_8)
            }
        }
    }

    suspend fun exportCanvasAsPng(data: NoteCanvasData, title: String): File? = withContext(Dispatchers.IO) {
        val bitmap = renderCanvasToBitmap(data) ?: return@withContext null
        try {
            val safe = fileManager.sanitizeFileName(title).ifBlank { "canvas" }
            val outFile = File(exportDir, "${safe}_canvas.png")
            FileOutputStream(outFile).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
            }
            outFile
        } catch (e: Exception) {
            e.printStackTrace()
            null
        } finally {
            bitmap.recycle()
        }
    }

    suspend fun exportCanvasAsPdf(data: NoteCanvasData, title: String): File? = withContext(Dispatchers.IO) {
        val bitmap = renderCanvasToBitmap(data) ?: return@withContext null
        val pdfDocument = PdfDocument()
        try {
            val safe = fileManager.sanitizeFileName(title).ifBlank { "canvas" }
            val outFile = File(exportDir, "${safe}_canvas.pdf")
            val pageInfo = PdfDocument.PageInfo.Builder(bitmap.width, bitmap.height, 1).create()
            val page = pdfDocument.startPage(pageInfo)
            page.canvas.drawBitmap(bitmap, 0f, 0f, null)
            pdfDocument.finishPage(page)
            FileOutputStream(outFile).use { fos ->
                pdfDocument.writeTo(fos)
            }
            outFile
        } catch (e: Exception) {
            e.printStackTrace()
            null
        } finally {
            pdfDocument.close()
            bitmap.recycle()
        }
    }

    private fun renderCanvasToBitmap(data: NoteCanvasData): Bitmap? {
        if (data.strokes.isEmpty()) return null
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        for (stroke in data.strokes) {
            val pad = stroke.widthRatio.coerceAtLeast(4f)
            for (pt in stroke.points) {
                if (pt.x - pad < minX) minX = pt.x - pad
                if (pt.y - pad < minY) minY = pt.y - pad
                if (pt.x + pad > maxX) maxX = pt.x + pad
                if (pt.y + pad > maxY) maxY = pt.y + pad
            }
        }
        val margin = 64f
        val contentW = (maxX - minX + margin * 2f).coerceAtLeast(400f)
        val contentH = (maxY - minY + margin * 2f).coerceAtLeast(400f)
        val maxSide = 2048f
        val scale = if (maxOf(contentW, contentH) > maxSide) maxSide / maxOf(contentW, contentH) else 1f
        val bmpW = (contentW * scale).toInt().coerceAtLeast(1)
        val bmpH = (contentH * scale).toInt().coerceAtLeast(1)

        val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.parseColor("#FAF8F4"))

        // Subtle background pattern
        val patternPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#DCD6CA")
            strokeWidth = 1.5f
        }
        val spacing = 40f * scale
        when (data.background) {
            CanvasBackground.DOTS -> {
                var x = spacing / 2f
                while (x < bmpW) {
                    var y = spacing / 2f
                    while (y < bmpH) {
                        canvas.drawCircle(x, y, 2f, patternPaint)
                        y += spacing
                    }
                    x += spacing
                }
            }
            CanvasBackground.LINES -> {
                var y = spacing
                while (y < bmpH) {
                    canvas.drawLine(0f, y, bmpW.toFloat(), y, patternPaint)
                    y += spacing
                }
            }
            CanvasBackground.GRID -> {
                var x = spacing
                while (x < bmpW) {
                    canvas.drawLine(x, 0f, x, bmpH.toFloat(), patternPaint)
                    x += spacing
                }
                var y = spacing
                while (y < bmpH) {
                    canvas.drawLine(0f, y, bmpW.toFloat(), y, patternPaint)
                    y += spacing
                }
            }
            CanvasBackground.BLANK -> {}
        }

        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
        }
        for (stroke in data.strokes) {
            if (stroke.points.isEmpty()) continue
            val baseColor = stroke.colorArgb.toInt()
            strokePaint.color = baseColor
            strokePaint.alpha = (stroke.alpha * 255f).toInt().coerceIn(0, 255)
            strokePaint.strokeWidth = (stroke.widthRatio * scale).coerceAtLeast(1.5f)
            strokePaint.strokeCap = if (stroke.tool == PdfDrawTool.HIGHLIGHTER) Paint.Cap.SQUARE else Paint.Cap.ROUND

            fun toX(wx: Float) = (wx - minX + margin) * scale
            fun toY(wy: Float) = (wy - minY + margin) * scale

            if (stroke.points.size == 1) {
                val p = stroke.points[0]
                val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.FILL
                    color = baseColor
                    alpha = strokePaint.alpha
                }
                canvas.drawCircle(toX(p.x), toY(p.y), strokePaint.strokeWidth / 2f, dotPaint)
            } else {
                val path = Path()
                path.moveTo(toX(stroke.points[0].x), toY(stroke.points[0].y))
                for (i in 1 until stroke.points.size) {
                    val prev = stroke.points[i - 1]
                    val curr = stroke.points[i]
                    val midX = toX((prev.x + curr.x) / 2f)
                    val midY = toY((prev.y + curr.y) / 2f)
                    path.quadTo(toX(prev.x), toY(prev.y), midX, midY)
                }
                val last = stroke.points.last()
                path.lineTo(toX(last.x), toY(last.y))
                canvas.drawPath(path, strokePaint)
            }
        }
        return bitmap
    }

    companion object {
        fun encodeCanvasJson(data: NoteCanvasData): String {
            val root = JSONObject().apply {
                put("noteId", data.noteId)
                put("background", data.background.name)
                put("updatedAt", data.updatedAt)
                val strokesArr = JSONArray()
                for (stroke in data.strokes) {
                    val ptsArr = JSONArray()
                    for (pt in stroke.points) {
                        ptsArr.put(pt.x.toDouble())
                        ptsArr.put(pt.y.toDouble())
                    }
                    strokesArr.put(JSONObject().apply {
                        put("id", stroke.id)
                        put("tool", stroke.tool.name)
                        put("color", stroke.colorArgb)
                        put("width", stroke.widthRatio.toDouble())
                        put("alpha", stroke.alpha.toDouble())
                        put("points", ptsArr)
                    })
                }
                put("strokes", strokesArr)
            }
            return root.toString()
        }

        fun decodeCanvasJson(noteId: String, jsonStr: String): NoteCanvasData {
            val root = JSONObject(jsonStr)
            val bgName = root.optString("background", CanvasBackground.DOTS.name)
            val bg = try { CanvasBackground.valueOf(bgName) } catch (_: Exception) { CanvasBackground.DOTS }
            val updatedAt = root.optLong("updatedAt", System.currentTimeMillis())
            val strokes = mutableListOf<PdfStroke>()
            val strokesArr = root.optJSONArray("strokes") ?: JSONArray()
            for (i in 0 until strokesArr.length()) {
                val obj = strokesArr.getJSONObject(i)
                val toolName = obj.optString("tool", PdfDrawTool.PEN.name)
                val tool = try { PdfDrawTool.valueOf(toolName) } catch (_: Exception) { PdfDrawTool.PEN }
                val ptsArr = obj.getJSONArray("points")
                val points = ArrayList<PdfStrokePoint>(ptsArr.length() / 2)
                var j = 0
                while (j + 1 < ptsArr.length()) {
                    points.add(PdfStrokePoint(ptsArr.getDouble(j).toFloat(), ptsArr.getDouble(j + 1).toFloat()))
                    j += 2
                }
                if (points.isNotEmpty()) {
                    strokes.add(
                        PdfStroke(
                            id = obj.optString("id", UUID.randomUUID().toString()),
                            tool = tool,
                            colorArgb = obj.optLong("color", tool.defaultColorArgb),
                            widthRatio = obj.optDouble("width", 4.0).toFloat(),
                            alpha = obj.optDouble("alpha", tool.defaultAlpha.toDouble()).toFloat(),
                            points = points
                        )
                    )
                }
            }
            return NoteCanvasData(
                noteId = noteId,
                background = bg,
                strokes = strokes,
                updatedAt = updatedAt
            )
        }
    }
}
