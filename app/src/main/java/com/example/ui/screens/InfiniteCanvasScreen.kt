package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CenterFocusWeak
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.model.CanvasBackground
import com.example.model.NoteCanvasData
import com.example.model.PdfDrawTool
import com.example.model.PdfStroke
import com.example.model.PdfStrokePoint
import com.example.ui.VaultViewModel
import com.example.ui.components.PdfDrawingToolbar
import com.example.ui.theme.RoseError
import kotlinx.coroutines.delay
import java.util.UUID
import kotlin.math.floor
import kotlin.math.hypot

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InfiniteCanvasScreen(
    noteId: String,
    viewModel: VaultViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val noteTitle by viewModel.noteTitle.collectAsState()
    val isExporting by viewModel.isExporting.collectAsState()

    val strokes = remember(noteId) { mutableStateListOf<PdfStroke>() }
    val redoStack = remember(noteId) { mutableStateListOf<PdfStroke>() }
    var activeStrokePoints by remember { mutableStateOf<List<PdfStrokePoint>>(emptyList()) }
    var backgroundPattern by remember(noteId) { mutableStateOf(CanvasBackground.DOTS) }
    var dirtyVersion by remember { mutableIntStateOf(0) }
    var isLoaded by remember(noteId) { mutableStateOf(false) }

    // Camera transform: screen = world * scale + pan
    var scale by remember { mutableFloatStateOf(1f) }
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }

    // Drawing tools (same rich palette & toolset as PDF annotator!)
    var activeTool by remember { mutableStateOf(PdfDrawTool.PEN) }
    val toolColors = remember {
        mutableStateMapOf(
            PdfDrawTool.PEN to PdfDrawTool.PEN.defaultColorArgb,
            PdfDrawTool.PENCIL to PdfDrawTool.PENCIL.defaultColorArgb,
            PdfDrawTool.HIGHLIGHTER to PdfDrawTool.HIGHLIGHTER.defaultColorArgb,
            PdfDrawTool.MARKER to PdfDrawTool.MARKER.defaultColorArgb
        )
    }
    val toolWidths = remember {
        mutableStateMapOf(
            PdfDrawTool.PEN to 0.0055f,
            PdfDrawTool.PENCIL to 0.0035f,
            PdfDrawTool.HIGHLIGHTER to 0.032f,
            PdfDrawTool.MARKER to 0.014f
        )
    }
    var showStylePanel by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }
    var showExportMenu by remember { mutableStateOf(false) }
    var showBgMenu by remember { mutableStateOf(false) }

    val activeColorArgb = toolColors[activeTool] ?: activeTool.defaultColorArgb
    val activeWidthRatio = toolWidths[activeTool] ?: activeTool.defaultWidthRatio
    // Convert normalized toolbar slider ratio into world pixel stroke width
    fun ratioToWorldWidth(ratio: Float): Float = (ratio * 780f).coerceIn(1.5f, 48f)

    val latestTool by rememberUpdatedState(activeTool)
    val latestColorArgb by rememberUpdatedState(activeColorArgb)
    val latestWorldWidth by rememberUpdatedState(ratioToWorldWidth(activeWidthRatio))
    val latestScale by rememberUpdatedState(scale)
    val latestPanX by rememberUpdatedState(panX)
    val latestPanY by rememberUpdatedState(panY)

    fun currentDataSnapshot(): NoteCanvasData {
        return NoteCanvasData(
            noteId = noteId,
            background = backgroundPattern,
            strokes = strokes.toList(),
            updatedAt = System.currentTimeMillis()
        )
    }

    fun saveNow() {
        if (isLoaded && dirtyVersion > 0) {
            viewModel.saveNoteCanvas(currentDataSnapshot())
        }
    }

    // Load saved encrypted canvas for this note
    LaunchedEffect(noteId) {
        val loaded = viewModel.loadNoteCanvas(noteId)
        strokes.clear()
        strokes.addAll(loaded.strokes)
        redoStack.clear()
        backgroundPattern = loaded.background
        isLoaded = true
    }

    // Debounced auto-save
    LaunchedEffect(dirtyVersion) {
        if (isLoaded && dirtyVersion > 0) {
            delay(500)
            viewModel.saveNoteCanvas(currentDataSnapshot())
        }
    }

    // Save on lifecycle pause/stop and dispose
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, noteId) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                saveNow()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            saveNow()
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    BackHandler {
        saveNow()
        viewModel.refreshCurrentNoteCanvasFlag(noteId)
        viewModel.navigateTo(VaultViewModel.Screen.NoteDetail(noteId))
    }

    // Warm paper background color that stays comfortable for drawing
    val paperBgColor = Color(0xFFFAF8F4)
    val patternColor = Color(0xFFD9D3C7)

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.canvas_screen_title),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Serif
                        )
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            saveNow()
                            viewModel.refreshCurrentNoteCanvasFlag(noteId)
                            viewModel.navigateTo(VaultViewModel.Screen.NoteDetail(noteId))
                        },
                        modifier = Modifier.testTag("canvas_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back)
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            scale = 1f
                            panX = 0f
                            panY = 0f
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Default.CenterFocusWeak,
                            contentDescription = stringResource(R.string.canvas_reset_view)
                        )
                    }
                    Box {
                        IconButton(onClick = { showBgMenu = true }) {
                            Icon(
                                imageVector = Icons.Default.GridOn,
                                contentDescription = stringResource(R.string.canvas_background_label)
                            )
                        }
                        DropdownMenu(
                            expanded = showBgMenu,
                            onDismissRequest = { showBgMenu = false }
                        ) {
                            listOf(
                                CanvasBackground.BLANK to stringResource(R.string.canvas_bg_blank),
                                CanvasBackground.DOTS to stringResource(R.string.canvas_bg_dots),
                                CanvasBackground.LINES to stringResource(R.string.canvas_bg_lines),
                                CanvasBackground.GRID to stringResource(R.string.canvas_bg_grid)
                            ).forEach { (bg, label) ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = label,
                                            fontWeight = if (backgroundPattern == bg) FontWeight.Bold else FontWeight.Normal
                                        )
                                    },
                                    onClick = {
                                        backgroundPattern = bg
                                        dirtyVersion++
                                        showBgMenu = false
                                    }
                                )
                            }
                        }
                    }
                    Box {
                        IconButton(
                            onClick = { showExportMenu = true },
                            enabled = !isExporting && strokes.isNotEmpty()
                        ) {
                            if (isExporting) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Share,
                                    contentDescription = stringResource(R.string.canvas_export_share)
                                )
                            }
                        }
                        DropdownMenu(
                            expanded = showExportMenu,
                            onDismissRequest = { showExportMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.canvas_export_png)) },
                                onClick = {
                                    showExportMenu = false
                                    viewModel.exportCanvas(context, currentDataSnapshot(), noteTitle, asPdf = false)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.canvas_export_pdf)) },
                                onClick = {
                                    showExportMenu = false
                                    viewModel.exportCanvas(context, currentDataSnapshot(), noteTitle, asPdf = true)
                                }
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .clipToBounds()
                .background(paperBgColor)
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(noteId) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val tool = latestTool
                            val centerX = size.width / 2f
                            val centerY = size.height / 2f

                            fun screenToWorld(pos: Offset): PdfStrokePoint {
                                val wx = (pos.x - centerX - latestPanX) / latestScale
                                val wy = (pos.y - centerY - latestPanY) / latestScale
                                return PdfStrokePoint(wx, wy)
                            }

                            if (tool == PdfDrawTool.HAND) {
                                do {
                                    val event = awaitPointerEvent()
                                    val zoomChange = event.calculateZoom()
                                    val panChange = event.calculatePan()
                                    val centroid = event.calculateCentroid()
                                    val newScale = (scale * zoomChange).coerceIn(0.2f, 5f)
                                    if (centroid != Offset.Unspecified && zoomChange != 1f) {
                                        val cx = centroid.x - centerX
                                        val cy = centroid.y - centerY
                                        panX = cx - (cx - panX) * (newScale / scale)
                                        panY = cy - (cy - panY) * (newScale / scale)
                                    }
                                    scale = newScale
                                    panX += panChange.x
                                    panY += panChange.y
                                    event.changes.forEach { it.consume() }
                                } while (event.changes.any { it.pressed })
                            } else {
                                var isMultiTouch = false
                                val startPt = screenToWorld(down.position)
                                if (tool == PdfDrawTool.ERASER) {
                                    val eraseRadiusWorld = 28f / latestScale.coerceAtLeast(0.2f)
                                    val removedAny = strokes.removeAll { worldStrokeHits(it, startPt, eraseRadiusWorld) }
                                    if (removedAny) dirtyVersion++
                                } else {
                                    activeStrokePoints = listOf(startPt)
                                }

                                var lastEvent = awaitPointerEvent()
                                while (lastEvent.changes.any { it.pressed }) {
                                    val pressedCount = lastEvent.changes.count { it.pressed }
                                    if (pressedCount >= 2) {
                                        if (!isMultiTouch) {
                                            isMultiTouch = true
                                            activeStrokePoints = emptyList()
                                        }
                                        val zoomChange = lastEvent.calculateZoom()
                                        val panChange = lastEvent.calculatePan()
                                        val centroid = lastEvent.calculateCentroid()
                                        val newScale = (scale * zoomChange).coerceIn(0.2f, 5f)
                                        if (centroid != Offset.Unspecified && zoomChange != 1f) {
                                            val cx = centroid.x - centerX
                                            val cy = centroid.y - centerY
                                            panX = cx - (cx - panX) * (newScale / scale)
                                            panY = cy - (cy - panY) * (newScale / scale)
                                        }
                                        scale = newScale
                                        panX += panChange.x
                                        panY += panChange.y
                                        lastEvent.changes.forEach { it.consume() }
                                    } else if (!isMultiTouch) {
                                        val change = lastEvent.changes.firstOrNull { it.pressed }
                                        if (change != null) {
                                            val worldPt = screenToWorld(change.position)
                                            if (tool == PdfDrawTool.ERASER) {
                                                val eraseRadiusWorld = 28f / latestScale.coerceAtLeast(0.2f)
                                                val removedAny = strokes.removeAll { worldStrokeHits(it, worldPt, eraseRadiusWorld) }
                                                if (removedAny) dirtyVersion++
                                            } else {
                                                val prev = activeStrokePoints.lastOrNull()
                                                val minDist = 1.5f / latestScale.coerceAtLeast(0.2f)
                                                if (prev == null || hypot(worldPt.x - prev.x, worldPt.y - prev.y) > minDist) {
                                                    activeStrokePoints = activeStrokePoints + worldPt
                                                }
                                            }
                                            change.consume()
                                        }
                                    }
                                    lastEvent = awaitPointerEvent()
                                }

                                if (!isMultiTouch && tool != PdfDrawTool.ERASER && activeStrokePoints.isNotEmpty()) {
                                    strokes.add(
                                        PdfStroke(
                                            id = UUID.randomUUID().toString(),
                                            tool = tool,
                                            colorArgb = latestColorArgb,
                                            widthRatio = latestWorldWidth,
                                            alpha = tool.defaultAlpha,
                                            points = activeStrokePoints
                                        )
                                    )
                                    redoStack.clear()
                                    activeStrokePoints = emptyList()
                                    dirtyVersion++
                                } else {
                                    activeStrokePoints = emptyList()
                                }
                            }
                        }
                    }
            ) {
                val centerX = size.width / 2f
                val centerY = size.height / 2f

                drawInfinitePattern(
                    pattern = backgroundPattern,
                    color = patternColor,
                    scale = scale,
                    panX = panX,
                    panY = panY,
                    centerX = centerX,
                    centerY = centerY
                )

                for (stroke in strokes) {
                    drawWorldStroke(stroke, scale, panX, panY, centerX, centerY)
                }

                if (activeStrokePoints.isNotEmpty() &&
                    activeTool != PdfDrawTool.HAND &&
                    activeTool != PdfDrawTool.ERASER
                ) {
                    drawWorldStroke(
                        stroke = PdfStroke(
                            id = "active",
                            tool = activeTool,
                            colorArgb = activeColorArgb,
                            widthRatio = ratioToWorldWidth(activeWidthRatio),
                            alpha = activeTool.defaultAlpha,
                            points = activeStrokePoints
                        ),
                        scale = scale,
                        panX = panX,
                        panY = panY,
                        centerX = centerX,
                        centerY = centerY
                    )
                }
            }

            // Reused Floating Drawing Toolbar
            PdfDrawingToolbar(
                activeTool = activeTool,
                activeColorArgb = activeColorArgb,
                activeWidthRatio = activeWidthRatio,
                showStylePanel = showStylePanel,
                canUndo = strokes.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
                hasStrokesOnPage = strokes.isNotEmpty(),
                onSelectTool = { tool ->
                    if (tool == activeTool && tool != PdfDrawTool.HAND && tool != PdfDrawTool.ERASER) {
                        showStylePanel = !showStylePanel
                    } else {
                        activeTool = tool
                        if (tool == PdfDrawTool.HAND || tool == PdfDrawTool.ERASER) {
                            showStylePanel = false
                        }
                    }
                },
                onSelectColor = { argb ->
                    if (activeTool in toolColors) toolColors[activeTool] = argb
                },
                onChangeWidthRatio = { w ->
                    if (activeTool in toolWidths) toolWidths[activeTool] = w
                },
                onToggleStylePanel = { showStylePanel = !showStylePanel },
                onUndo = {
                    if (strokes.isNotEmpty()) {
                        redoStack.add(strokes.removeAt(strokes.lastIndex))
                        dirtyVersion++
                    }
                },
                onRedo = {
                    if (redoStack.isNotEmpty()) {
                        strokes.add(redoStack.removeAt(redoStack.lastIndex))
                        dirtyVersion++
                    }
                },
                onRequestClearPage = { showClearDialog = true },
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text(stringResource(R.string.canvas_clear_title)) },
            text = { Text(stringResource(R.string.canvas_clear_message)) },
            confirmButton = {
                Button(
                    onClick = {
                        strokes.clear()
                        redoStack.clear()
                        dirtyVersion++
                        showClearDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = RoseError)
                ) {
                    Text(stringResource(R.string.action_clear), color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

private fun DrawScope.drawInfinitePattern(
    pattern: CanvasBackground,
    color: Color,
    scale: Float,
    panX: Float,
    panY: Float,
    centerX: Float,
    centerY: Float
) {
    if (pattern == CanvasBackground.BLANK) return
    val baseWorldSpacing = 48f
    var screenStep = baseWorldSpacing * scale
    while (screenStep < 22f) screenStep *= 2f
    while (screenStep > 140f) screenStep /= 2f

    val offsetX = ((centerX + panX) % screenStep + screenStep) % screenStep
    val offsetY = ((centerY + panY) % screenStep + screenStep) % screenStep

    when (pattern) {
        CanvasBackground.DOTS -> {
            val radius = (1.8f * scale).coerceIn(1.2f, 3.2f)
            var x = offsetX
            while (x < size.width) {
                var y = offsetY
                while (y < size.height) {
                    drawCircle(color = color, radius = radius, center = Offset(x, y))
                    y += screenStep
                }
                x += screenStep
            }
        }
        CanvasBackground.LINES -> {
            var y = offsetY
            while (y < size.height) {
                drawLine(color = color, start = Offset(0f, y), end = Offset(size.width, y), strokeWidth = 1.2f)
                y += screenStep
            }
        }
        CanvasBackground.GRID -> {
            var x = offsetX
            while (x < size.width) {
                drawLine(color = color, start = Offset(x, 0f), end = Offset(x, size.height), strokeWidth = 1.2f)
                x += screenStep
            }
            var y = offsetY
            while (y < size.height) {
                drawLine(color = color, start = Offset(0f, y), end = Offset(size.width, y), strokeWidth = 1.2f)
                y += screenStep
            }
        }
        CanvasBackground.BLANK -> {}
    }
    // Keep unused warning clean on floor import
    floor(0f)
}

private fun DrawScope.drawWorldStroke(
    stroke: PdfStroke,
    scale: Float,
    panX: Float,
    panY: Float,
    centerX: Float,
    centerY: Float
) {
    if (stroke.points.isEmpty()) return
    fun sx(wx: Float) = wx * scale + centerX + panX
    fun sy(wy: Float) = wy * scale + centerY + panY

    val color = Color(stroke.colorArgb).copy(alpha = stroke.alpha)
    val strokePx = (stroke.widthRatio * scale).coerceAtLeast(1.2f)
    val cap = if (stroke.tool == PdfDrawTool.HIGHLIGHTER) StrokeCap.Square else StrokeCap.Round

    if (stroke.points.size == 1) {
        val pt = stroke.points[0]
        drawCircle(color = color, radius = strokePx / 2f, center = Offset(sx(pt.x), sy(pt.y)))
        return
    }

    val path = Path().apply {
        val first = stroke.points[0]
        moveTo(sx(first.x), sy(first.y))
        for (i in 1 until stroke.points.size) {
            val prev = stroke.points[i - 1]
            val curr = stroke.points[i]
            quadraticTo(sx(prev.x), sy(prev.y), sx((prev.x + curr.x) / 2f), sy((prev.y + curr.y) / 2f))
        }
        val last = stroke.points.last()
        lineTo(sx(last.x), sy(last.y))
    }

    drawPath(
        path = path,
        color = color,
        style = Stroke(width = strokePx, cap = cap, join = StrokeJoin.Round)
    )
}

private fun worldStrokeHits(
    stroke: PdfStroke,
    target: PdfStrokePoint,
    eraseRadiusWorld: Float
): Boolean {
    val hitRadius = eraseRadiusWorld + stroke.widthRatio / 2f
    val pts = stroke.points
    if (pts.isEmpty()) return false
    if (pts.size == 1) {
        return hypot(pts[0].x - target.x, pts[0].y - target.y) <= hitRadius
    }
    for (i in 1 until pts.size) {
        val a = pts[i - 1]
        val b = pts[i]
        val abx = b.x - a.x
        val aby = b.y - a.y
        val lenSq = abx * abx + aby * aby
        val t = if (lenSq <= 1e-6f) 0f else {
            (((target.x - a.x) * abx + (target.y - a.y) * aby) / lenSq).coerceIn(0f, 1f)
        }
        val projX = a.x + t * abx
        val projY = a.y + t * aby
        if (hypot(target.x - projX, target.y - projY) <= hitRadius) return true
    }
    return false
}
