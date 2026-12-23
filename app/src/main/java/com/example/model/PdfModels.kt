package com.example.model

enum class PdfDrawTool(
    val defaultColorArgb: Long,
    val defaultWidthRatio: Float,
    val defaultAlpha: Float
) {
    HAND(
        defaultColorArgb = 0xFF1E1E1E,
        defaultWidthRatio = 0.004f,
        defaultAlpha = 1f
    ),
    PEN(
        defaultColorArgb = 0xFF1E1E1E,
        defaultWidthRatio = 0.0055f,
        defaultAlpha = 1f
    ),
    PENCIL(
        defaultColorArgb = 0xFF3F3D39,
        defaultWidthRatio = 0.0035f,
        defaultAlpha = 0.85f
    ),
    HIGHLIGHTER(
        defaultColorArgb = 0xFFFACC15,
        defaultWidthRatio = 0.032f,
        defaultAlpha = 0.36f
    ),
    MARKER(
        defaultColorArgb = 0xFFEF4444,
        defaultWidthRatio = 0.014f,
        defaultAlpha = 0.82f
    ),
    ERASER(
        defaultColorArgb = 0xFF000000,
        defaultWidthRatio = 0.035f,
        defaultAlpha = 1f
    )
}

data class PdfStrokePoint(
    val x: Float, // Normalized [0f..1f] relative to page width
    val y: Float  // Normalized [0f..1f] relative to page height
)

data class PdfStroke(
    val id: String,
    val tool: PdfDrawTool,
    val colorArgb: Long,
    val widthRatio: Float, // Relative to page width for zoom/export consistency
    val alpha: Float,
    val points: List<PdfStrokePoint>
)

data class PdfDocumentItem(
    val id: String,
    val title: String,
    val folder: String = "General",
    val pageCount: Int = 0,
    val fileSizeBytes: Long = 0L,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val hasAnnotations: Boolean = false,
    val isDeleted: Boolean = false,
    val deletedAt: Long? = null
)
