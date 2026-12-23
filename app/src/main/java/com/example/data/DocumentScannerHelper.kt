package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.media.ExifInterface
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.roundToInt

enum class ScanFilter {
    ORIGINAL,
    ENHANCED_COLOR,
    BLACK_WHITE,
    GRAYSCALE
}

data class ScannedPage(
    val id: String,
    val sourceFile: File,
    val filter: ScanFilter = ScanFilter.ENHANCED_COLOR,
    val rotationDegrees: Int = 0,
    val brightness: Float = 0.08f, // -0.5..0.5
    val contrast: Float = 1.35f    // 0.6..2.2
)

object DocumentScannerHelper {

    fun loadDownsampledBitmap(
        context: Context,
        uri: Uri,
        maxSide: Int = 1800
    ): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (bounds.outWidth / sample > maxSide || bounds.outHeight / sample > maxSide) {
                sample *= 2
            }
            val raw = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            } ?: return null

            val exifRotation = try {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    readExifRotation(ExifInterface(stream))
                } ?: 0
            } catch (_: Exception) {
                0
            }
            if (exifRotation != 0) {
                val rotated = rotateBitmap(raw, exifRotation.toFloat())
                if (rotated !== raw) raw.recycle()
                rotated
            } else {
                raw
            }
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    fun loadDownsampledBitmap(file: File, maxSide: Int = 1600): Bitmap? {
        if (!file.exists()) return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (bounds.outWidth / sample > maxSide || bounds.outHeight / sample > maxSide) {
                sample *= 2
            }
            val raw = BitmapFactory.decodeFile(
                file.absolutePath,
                BitmapFactory.Options().apply { inSampleSize = sample }
            ) ?: return null
            val exifRotation = try {
                readExifRotation(ExifInterface(file.absolutePath))
            } catch (_: Exception) {
                0
            }
            if (exifRotation != 0) {
                val rotated = rotateBitmap(raw, exifRotation.toFloat())
                if (rotated !== raw) raw.recycle()
                rotated
            } else {
                raw
            }
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    private fun readExifRotation(exif: ExifInterface): Int {
        return when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270 -> 270
            else -> 0
        }
    }

    fun rotateBitmap(source: Bitmap, degrees: Float): Bitmap {
        if (degrees % 360f == 0f) return source
        val matrix = Matrix().apply { postRotate(degrees) }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }

    fun applyScanFilter(
        source: Bitmap,
        filter: ScanFilter,
        brightness: Float = 0.08f,
        contrast: Float = 1.35f,
        rotationDegrees: Int = 0
    ): Bitmap {
        val working = if (rotationDegrees % 360 != 0) {
            rotateBitmap(source, rotationDegrees.toFloat())
        } else {
            source
        }

        val w = working.width
        val h = working.height
        val output = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        val safeContrast = contrast.coerceIn(0.5f, 2.5f)
        val translate = (-0.5f * safeContrast + 0.5f + brightness.coerceIn(-0.6f, 0.6f)) * 255f

        when (filter) {
            ScanFilter.ORIGINAL -> {
                canvas.drawBitmap(working, 0f, 0f, null)
            }
            ScanFilter.ENHANCED_COLOR -> {
                // Boost contrast & clarity, lightly reduce dull paper tint
                val cm = ColorMatrix(
                    floatArrayOf(
                        safeContrast, 0f, 0f, 0f, translate,
                        0f, safeContrast, 0f, 0f, translate,
                        0f, 0f, safeContrast, 0f, translate,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
                val sat = ColorMatrix().apply { setSaturation(1.18f) }
                cm.preConcat(sat)
                paint.colorFilter = ColorMatrixColorFilter(cm)
                canvas.drawBitmap(working, 0f, 0f, paint)
            }
            ScanFilter.GRAYSCALE -> {
                val gray = ColorMatrix().apply { setSaturation(0f) }
                val cm = ColorMatrix(
                    floatArrayOf(
                        safeContrast, 0f, 0f, 0f, translate,
                        0f, safeContrast, 0f, 0f, translate,
                        0f, 0f, safeContrast, 0f, translate,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
                cm.preConcat(gray)
                paint.colorFilter = ColorMatrixColorFilter(cm)
                canvas.drawBitmap(working, 0f, 0f, paint)
            }
            ScanFilter.BLACK_WHITE -> {
                // Adaptive crisp document threshold with soft white paper normalization
                val pixels = IntArray(w * h)
                working.getPixels(pixels, 0, w, 0, 0, w, h)
                val thresholdBias = (brightness * 120f).roundToInt()
                // Sample mean luminance quickly
                var sumLum = 0L
                val step = maxOf(1, pixels.size / 10_000)
                var count = 0
                var idx = 0
                while (idx < pixels.size) {
                    val p = pixels[idx]
                    val lum = (Color.red(p) * 299 + Color.green(p) * 587 + Color.blue(p) * 114) / 1000
                    sumLum += lum
                    count++
                    idx += step
                }
                val meanLum = if (count > 0) (sumLum / count).toInt() else 128
                val cutoff = (meanLum - 18 - thresholdBias).coerceIn(55, 220)
                val sharp = (safeContrast * 3.2f).coerceIn(2.0f, 6.0f)

                for (i in pixels.indices) {
                    val p = pixels[i]
                    val lum = (Color.red(p) * 299 + Color.green(p) * 587 + Color.blue(p) * 114) / 1000
                    val adjusted = ((lum - cutoff) * sharp + 190f).roundToInt().coerceIn(0, 255)
                    val finalVal = when {
                        adjusted > 210 -> 255
                        adjusted < 35 -> 18
                        else -> adjusted
                    }
                    pixels[i] = Color.rgb(finalVal, finalVal, finalVal)
                }
                output.setPixels(pixels, 0, w, 0, 0, w, h)
            }
        }

        if (working !== source && !working.isRecycled) {
            working.recycle()
        }
        return output
    }

    suspend fun buildPdfFromScannedPages(pages: List<ScannedPage>): ByteArray? = withContext(Dispatchers.IO) {
        if (pages.isEmpty()) return@withContext null
        val pdfDocument = PdfDocument()
        try {
            pages.forEachIndexed { index, scannedPage ->
                val raw = loadDownsampledBitmap(scannedPage.sourceFile, maxSide = 1600) ?: return@forEachIndexed
                val enhanced = applyScanFilter(
                    source = raw,
                    filter = scannedPage.filter,
                    brightness = scannedPage.brightness,
                    contrast = scannedPage.contrast,
                    rotationDegrees = scannedPage.rotationDegrees
                )
                if (enhanced !== raw && !raw.isRecycled) raw.recycle()

                // A4 proportional page at 72 dpi (595 x 842 portrait or landscape)
                val isLandscape = enhanced.width > enhanced.height
                val pageW = if (isLandscape) 842 else 595
                val pageH = if (isLandscape) 595 else 842

                val pageInfo = PdfDocument.PageInfo.Builder(pageW, pageH, index + 1).create()
                val page = pdfDocument.startPage(pageInfo)
                page.canvas.drawColor(Color.WHITE)

                val margin = 18
                val availW = (pageW - margin * 2).toFloat()
                val availH = (pageH - margin * 2).toFloat()
                val scale = minOf(availW / enhanced.width.toFloat(), availH / enhanced.height.toFloat())
                val drawW = (enhanced.width * scale).roundToInt()
                val drawH = (enhanced.height * scale).roundToInt()
                val left = (pageW - drawW) / 2
                val top = (pageH - drawH) / 2
                page.canvas.drawBitmap(
                    enhanced,
                    null,
                    Rect(left, top, left + drawW, top + drawH),
                    Paint(Paint.FILTER_BITMAP_FLAG)
                )
                pdfDocument.finishPage(page)
                enhanced.recycle()
            }

            if (pdfDocument.pages.isEmpty()) return@withContext null
            ByteArrayOutputStream().use { out ->
                pdfDocument.writeTo(out)
                out.toByteArray()
            }
        } catch (e: Exception) {
            e.printStackTrace()
            null
        } finally {
            pdfDocument.close()
        }
    }
}
