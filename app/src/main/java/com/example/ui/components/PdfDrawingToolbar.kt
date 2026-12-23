package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.BorderColor
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.PdfDrawTool
import com.example.ui.theme.RoseError

val InkPalette: List<Long> = listOf(
    0xFF1E1E1E, // Charcoal Black
    0xFF2563EB, // Royal Blue
    0xFFDC2626, // Crimson Red
    0xFF059669, // Emerald Green
    0xFFD97706, // Warm Amber
    0xFF7C3AED, // Purple
    0xFFEC4899  // Pink
)

val HighlighterPalette: List<Long> = listOf(
    0xFFFACC15, // Yellow
    0xFF4ADE80, // Mint Green
    0xFF60A5FA, // Sky Blue
    0xFFF472B6, // Soft Pink
    0xFFFB923C, // Orange
    0xFFC084FC  // Lavender
)

@Composable
fun PdfDrawingToolbar(
    activeTool: PdfDrawTool,
    activeColorArgb: Long,
    activeWidthRatio: Float,
    showStylePanel: Boolean,
    canUndo: Boolean,
    canRedo: Boolean,
    hasStrokesOnPage: Boolean,
    onSelectTool: (PdfDrawTool) -> Unit,
    onSelectColor: (Long) -> Unit,
    onChangeWidthRatio: (Float) -> Unit,
    onToggleStylePanel: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onRequestClearPage: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = if (activeTool == PdfDrawTool.HIGHLIGHTER) HighlighterPalette else InkPalette
    val isDrawingTool = activeTool != PdfDrawTool.HAND && activeTool != PdfDrawTool.ERASER

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Expandable color & stroke thickness panel
        AnimatedVisibility(
            visible = showStylePanel && isDrawingTool,
            enter = fadeIn() + slideInVertically(initialOffsetY = { it / 2 }),
            exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 2 })
        ) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                shadowElevation = 6.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Color Swatches
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        palette.forEach { argb ->
                            val swatchColor = Color(argb)
                            val isSelected = activeColorArgb == argb
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(swatchColor)
                                    .border(
                                        width = if (isSelected) 2.5.dp else 1.dp,
                                        color = if (isSelected) MaterialTheme.colorScheme.onSurface else Color.Black.copy(alpha = 0.18f),
                                        shape = CircleShape
                                    )
                                    .clickable { onSelectColor(argb) },
                                contentAlignment = Alignment.Center
                            ) {
                                if (isSelected) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(Color.White)
                                    )
                                }
                            }
                        }
                    }

                    // Stroke thickness slider + preview dot
                    val minW = if (activeTool == PdfDrawTool.HIGHLIGHTER) 0.018f else 0.002f
                    val maxW = if (activeTool == PdfDrawTool.HIGHLIGHTER) 0.055f else 0.028f
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.pdf_stroke_size),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Slider(
                            value = activeWidthRatio.coerceIn(minW, maxW),
                            onValueChange = onChangeWidthRatio,
                            valueRange = minW..maxW,
                            modifier = Modifier.weight(1f),
                            colors = SliderDefaults.colors(
                                thumbColor = Color(activeColorArgb),
                                activeTrackColor = Color(activeColorArgb)
                            )
                        )
                        val previewDp = ((activeWidthRatio - minW) / (maxW - minW) * 16f + 6f).dp
                        Box(
                            modifier = Modifier.size(26.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(previewDp)
                                    .clip(CircleShape)
                                    .background(
                                        Color(activeColorArgb).copy(
                                            alpha = if (activeTool == PdfDrawTool.HIGHLIGHTER) 0.5f else 1f
                                        )
                                    )
                            )
                        }
                    }
                }
            }
        }

        // Main Floating Tool Dock
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            shadowElevation = 8.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                // Row 1: Primary Tools (Hand, Pen, Pencil, Highlighter, Marker, Eraser)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ToolChipButton(
                        icon = Icons.Default.PanTool,
                        label = stringResource(R.string.pdf_tool_hand),
                        selected = activeTool == PdfDrawTool.HAND,
                        accentColor = MaterialTheme.colorScheme.primary,
                        testTag = "pdf_tool_hand",
                        onClick = { onSelectTool(PdfDrawTool.HAND) }
                    )
                    ToolChipButton(
                        icon = Icons.Default.Create,
                        label = stringResource(R.string.pdf_tool_pen),
                        selected = activeTool == PdfDrawTool.PEN,
                        accentColor = Color(activeColorArgb),
                        testTag = "pdf_tool_pen",
                        onClick = { onSelectTool(PdfDrawTool.PEN) }
                    )
                    ToolChipButton(
                        icon = Icons.Default.Draw,
                        label = stringResource(R.string.pdf_tool_pencil),
                        selected = activeTool == PdfDrawTool.PENCIL,
                        accentColor = Color(activeColorArgb),
                        testTag = "pdf_tool_pencil",
                        onClick = { onSelectTool(PdfDrawTool.PENCIL) }
                    )
                    ToolChipButton(
                        icon = Icons.Default.BorderColor,
                        label = stringResource(R.string.pdf_tool_highlighter),
                        selected = activeTool == PdfDrawTool.HIGHLIGHTER,
                        accentColor = Color(if (activeTool == PdfDrawTool.HIGHLIGHTER) activeColorArgb else 0xFFFACC15),
                        testTag = "pdf_tool_highlighter",
                        onClick = { onSelectTool(PdfDrawTool.HIGHLIGHTER) }
                    )
                    ToolChipButton(
                        icon = Icons.Default.Brush,
                        label = stringResource(R.string.pdf_tool_marker),
                        selected = activeTool == PdfDrawTool.MARKER,
                        accentColor = Color(activeColorArgb),
                        testTag = "pdf_tool_marker",
                        onClick = { onSelectTool(PdfDrawTool.MARKER) }
                    )
                    ToolChipButton(
                        icon = Icons.Default.AutoFixHigh,
                        label = stringResource(R.string.pdf_tool_eraser),
                        selected = activeTool == PdfDrawTool.ERASER,
                        accentColor = RoseError,
                        testTag = "pdf_tool_eraser",
                        onClick = { onSelectTool(PdfDrawTool.ERASER) }
                    )
                }

                Spacer(modifier = Modifier.height(2.dp))

                // Row 2: Style Toggle + Color Indicator + Undo / Redo / Clear Page
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Quick color & size button
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(enabled = isDrawingTool) { onToggleStylePanel() }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isDrawingTool) Color(activeColorArgb)
                                    else MaterialTheme.colorScheme.outline
                                )
                                .border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f), CircleShape)
                        )
                        Icon(
                            imageVector = Icons.Default.Tune,
                            contentDescription = stringResource(R.string.pdf_tool_style),
                            tint = if (isDrawingTool) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = stringResource(R.string.pdf_tool_style),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            color = if (isDrawingTool) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = onUndo,
                            enabled = canUndo,
                            modifier = Modifier.testTag("pdf_undo_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Undo,
                                contentDescription = stringResource(R.string.pdf_undo),
                                tint = if (canUndo) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        IconButton(
                            onClick = onRedo,
                            enabled = canRedo,
                            modifier = Modifier.testTag("pdf_redo_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Redo,
                                contentDescription = stringResource(R.string.pdf_redo),
                                tint = if (canRedo) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        IconButton(
                            onClick = onRequestClearPage,
                            enabled = hasStrokesOnPage,
                            modifier = Modifier.testTag("pdf_clear_page_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.CleaningServices,
                                contentDescription = stringResource(R.string.pdf_clear_page),
                                tint = if (hasStrokesOnPage) RoseError.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolChipButton(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    accentColor: Color,
    testTag: String,
    onClick: () -> Unit
) {
    val bgColor = if (selected) {
        accentColor.copy(alpha = 0.16f)
    } else {
        Color.Transparent
    }
    val borderColor = if (selected) accentColor.copy(alpha = 0.7f) else Color.Transparent
    val iconTint = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant

    Column(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(14.dp))
            .background(bgColor)
            .border(1.dp, borderColor, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .testTag(testTag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = iconTint,
            modifier = Modifier.size(19.dp)
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            ),
            color = iconTint,
            maxLines = 1
        )
    }
}
