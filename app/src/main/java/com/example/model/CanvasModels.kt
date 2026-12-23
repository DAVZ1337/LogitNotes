package com.example.model

enum class CanvasBackground {
    BLANK,
    DOTS,
    LINES,
    GRID
}

data class NoteCanvasData(
    val noteId: String,
    val background: CanvasBackground = CanvasBackground.DOTS,
    val strokes: List<PdfStroke> = emptyList(),
    val updatedAt: Long = System.currentTimeMillis()
)
