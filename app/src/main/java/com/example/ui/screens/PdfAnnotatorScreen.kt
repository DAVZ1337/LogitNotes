package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ZoomOutMap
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.model.PdfDrawTool
import com.example.model.PdfStroke
import com.example.model.PdfStrokePoint
import com.example.ui.VaultViewModel
import com.example.ui.components.PdfDrawingToolbar
import com.example.ui.theme.RoseError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.math.hypot

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfAnnotatorScreen(
    pdfId: String,
    viewModel: VaultViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pdfDocs by viewModel.pdfDocuments.collectAsState()
    val pdfItem = remember(pdfDocs, pdfId) { pdfDocs.firstOrNull { it.id == pdfId } }
    val isExporting by viewModel.isExporting.collectAsState()

    var pdfFile by remember(pdfId) { mutableStateOf<File?>(null) }
    var pageCount by remember(pdfId) { mutableIntStateOf(pdfItem?.pageCount ?: 0) }
    var currentPageIndex by remember(pdfId) { mutableIntStateOf(0) }
    var pageBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var pageAspectRatio by remember { mutableFloatStateOf(0.707f) } // A4 fallback
    var isLoading by remember(pdfId) { mutableStateOf(true) }
    var loadError by remember(pdfId) { mutableStateOf(false) }

    // Per-page stroke annotations (normalized 0..1 coordinates)
    val annotationsMap = remember(pdfId) { mutableStateMapOf<Int, List<PdfStroke>>() }
    val redoMap = remember(pdfId) { mutableStateMapOf<Int, List<PdfStroke>>() }
    var activeStrokePoints by remember { mutableStateOf<List<PdfStrokePoint>>(emptyList()) }
    var dirtySaveVersion by remember { mutableIntStateOf(0) }

    // Drawing tool state (default to PEN so users can draw right away!)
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
            PdfDrawTool.PEN to PdfDrawTool.PEN.defaultWidthRatio,
            PdfDrawTool.PENCIL to PdfDrawTool.PENCIL.defaultWidthRatio,
            PdfDrawTool.HIGHLIGHTER to PdfDrawTool.HIGHLIGHTER.defaultWidthRatio,
            PdfDrawTool.MARKER to PdfDrawTool.MARKER.defaultWidthRatio
        )
    }
    var showStylePanel by remember { mutableStateOf(false) }

    // Zoom & pan state
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    // Dialog states
    var showClearPageDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var renameInput by remember { mutableStateOf("") }
    var isDeletedLocally by remember { mutableStateOf(false) }
    var showExportMenu by remember { mutableStateOf(false) }

    val savePdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.writePendingPdfToUri(context, uri)
        } else {
            viewModel.clearPendingPdfSave()
        }
    }

    val activeColorArgb = toolColors[activeTool] ?: activeTool.defaultColorArgb
    val activeWidthRatio = toolWidths[activeTool] ?: activeTool.defaultWidthRatio

    // Keep updated references for pointerInput
    val latestTool by rememberUpdatedState(activeTool)
    val latestColorArgb by rememberUpdatedState(activeColorArgb)
    val latestWidthRatio by rememberUpdatedState(activeWidthRatio)
    val latestPageIndex by rememberUpdatedState(currentPageIndex)
    val latestScale by rememberUpdatedState(scale)

    fun saveNow() {
        if (!isDeletedLocally && dirtySaveVersion > 0) {
            val snapshot = annotationsMap.toMap()
            viewModel.savePdfAnnotations(pdfId, snapshot)
        }
    }

    // Load decrypted PDF temp file & saved annotations
    LaunchedEffect(pdfId) {
        isLoading = true
        loadError = false
        val tempFile = viewModel.getDecryptedPdfFile(pdfId)
        if (tempFile == null) {
            loadError = true
            isLoading = false
            return@LaunchedEffect
        }
        val savedAnns = viewModel.loadPdfAnnotations(pdfId)
        annotationsMap.clear()
        annotationsMap.putAll(savedAnns)
        redoMap.clear()
        pdfFile = tempFile
    }

    // Render current page safely on Dispatchers.IO and recycle previous bitmap
    LaunchedEffect(pdfFile, currentPageIndex) {
        val file = pdfFile ?: return@LaunchedEffect
        isLoading = true
        val renderResult = withContext(Dispatchers.IO) {
            try {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { renderer ->
                        val total = renderer.pageCount
                        val safeIdx = currentPageIndex.coerceIn(0, (total - 1).coerceAtLeast(0))
                        val page = renderer.openPage(safeIdx)
                        val w = page.width
                        val h = page.height
                        val maxSide = maxOf(w, h).coerceAtLeast(1)
                        val renderScale = (1600f / maxSide).coerceIn(1f, 2.5f)
                        val bmpW = (w * renderScale).toInt().coerceAtLeast(1)
                        val bmpH = (h * renderScale).toInt().coerceAtLeast(1)
                        val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(android.graphics.Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        page.close()
                        Triple(bmp, total, w.toFloat() / h.toFloat().coerceAtLeast(1f))
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
                null
            }
        }
        if (renderResult != null) {
            val old = pageBitmap
            pageBitmap = renderResult.first
            pageCount = renderResult.second
            pageAspectRatio = renderResult.third
            if (old != null && !old.isRecycled && old != renderResult.first) {
                old.recycle()
            }
            loadError = false
        } else {
            loadError = true
        }
        isLoading = false
    }

    // Debounced auto-save after drawing/erasing
    LaunchedEffect(dirtySaveVersion) {
        if (dirtySaveVersion > 0 && !isDeletedLocally) {
            delay(500)
            if (!isDeletedLocally) {
                viewModel.savePdfAnnotations(pdfId, annotationsMap.toMap())
            }
        }
    }

    // Lifecycle save + recycle bitmap on exit
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, pdfId) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                saveNow()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            saveNow()
            lifecycleOwner.lifecycle.removeObserver(observer)
            pageBitmap?.let { if (!it.isRecycled) it.recycle() }
            pageBitmap = null
        }
    }

    BackHandler {
        saveNow()
        viewModel.navigateTo(VaultViewModel.Screen.VaultList)
    }

    val currentPageStrokes = annotationsMap[currentPageIndex] ?: emptyList()
    val currentPageRedo = redoMap[currentPageIndex] ?: emptyList()

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = pdfItem?.title ?: "PDF",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Serif
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (pageCount > 0) {
                            Text(
                                text = stringResource(R.string.pdf_page_indicator, currentPageIndex + 1, pageCount),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            saveNow()
                            viewModel.navigateTo(VaultViewModel.Screen.VaultList)
                        },
                        modifier = Modifier.testTag("pdf_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back_to_vault_detail)
                        )
                    }
                },
                actions = {
                    if (scale > 1.05f) {
                        IconButton(
                            onClick = {
                                scale = 1f
                                offsetX = 0f
                                offsetY = 0f
                            },
                            modifier = Modifier.testTag("pdf_reset_zoom_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.ZoomOutMap,
                                contentDescription = stringResource(R.string.pdf_reset_zoom),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            renameInput = pdfItem?.title ?: ""
                            showRenameDialog = true
                        },
                        modifier = Modifier.testTag("pdf_rename_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = stringResource(R.string.pdf_rename_title),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Box {
                        IconButton(
                            onClick = { showExportMenu = true },
                            enabled = !isExporting && pdfItem != null,
                            modifier = Modifier.testTag("pdf_export_button")
                        ) {
                            if (isExporting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Share,
                                    contentDescription = stringResource(R.string.pdf_export_share),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        DropdownMenu(
                            expanded = showExportMenu,
                            onDismissRequest = { showExportMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.pdf_export_share)) },
                                leadingIcon = { Icon(Icons.Default.Share, contentDescription = null) },
                                onClick = {
                                    showExportMenu = false
                                    val item = pdfItem ?: return@DropdownMenuItem
                                    viewModel.exportAnnotatedPdf(context, item, annotationsMap.toMap(), saveToDevice = false)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.export_note_pdf_save)) },
                                leadingIcon = { Icon(Icons.Default.Save, contentDescription = null) },
                                onClick = {
                                    showExportMenu = false
                                    val item = pdfItem ?: return@DropdownMenuItem
                                    viewModel.exportAnnotatedPdf(
                                        context = context,
                                        pdfItem = item,
                                        annotations = annotationsMap.toMap(),
                                        saveToDevice = true,
                                        onReadyToSave = { _, suggestedName ->
                                            savePdfLauncher.launch(suggestedName)
                                        }
                                    )
                                }
                            )
                        }
                    }
                    IconButton(
                        onClick = { showDeleteDialog = true },
                        modifier = Modifier.testTag("pdf_delete_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = stringResource(R.string.pdf_delete_title),
                            tint = RoseError.copy(alpha = 0.85f)
                        )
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
        ) {
            // Main PDF Canvas Viewport
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                    .clipToBounds()
                    .padding(bottom = 128.dp, top = 8.dp, start = 10.dp, end = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                when {
                    loadError -> {
                        Text(
                            text = stringResource(R.string.pdf_load_error),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    pageBitmap == null && isLoading -> {
                        CircularProgressIndicator()
                    }
                    pageBitmap != null -> {
                        val bmp = pageBitmap!!
                        Box(
                            modifier = Modifier
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                    translationX = offsetX
                                    translationY = offsetY
                                }
                                .aspectRatio(pageAspectRatio, matchHeightConstraintsFirst = (maxWidth / maxHeight) > pageAspectRatio)
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color.White)
                                .pointerInput(pdfId) {
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        val tool = latestTool

                                        if (tool == PdfDrawTool.HAND) {
                                            // Single or multi-finger pan & zoom
                                            do {
                                                val event = awaitPointerEvent()
                                                val zoomChange = event.calculateZoom()
                                                val panChange = event.calculatePan()
                                                val newScale = (scale * zoomChange).coerceIn(1f, 4f)
                                                scale = newScale
                                                if (newScale > 1f) {
                                                    val maxOffsetX = (size.width * (newScale - 1f)) / 2f
                                                    val maxOffsetY = (size.height * (newScale - 1f)) / 2f
                                                    offsetX = (offsetX + panChange.x * newScale).coerceIn(-maxOffsetX, maxOffsetX)
                                                    offsetY = (offsetY + panChange.y * newScale).coerceIn(-maxOffsetY, maxOffsetY)
                                                } else {
                                                    offsetX = 0f
                                                    offsetY = 0f
                                                }
                                                event.changes.forEach { it.consume() }
                                            } while (event.changes.any { it.pressed })
                                        } else {
                                            // Drawing or Erasing with 1 finger; pan/zoom with 2 fingers!
                                            var isMultiTouch = false
                                            val w = size.width.toFloat().coerceAtLeast(1f)
                                            val h = size.height.toFloat().coerceAtLeast(1f)
                                            val startPt = PdfStrokePoint(
                                                x = (down.position.x / w).coerceIn(0f, 1f),
                                                y = (down.position.y / h).coerceIn(0f, 1f)
                                            )

                                            if (tool == PdfDrawTool.ERASER) {
                                                val pIdx = latestPageIndex
                                                val radiusNorm = 0.032f / latestScale.coerceAtLeast(1f)
                                                val current = annotationsMap[pIdx] ?: emptyList()
                                                val filtered = current.filterNot { strokeHitsPoint(it, startPt, radiusNorm) }
                                                if (filtered.size != current.size) {
                                                    annotationsMap[pIdx] = filtered
                                                    dirtySaveVersion++
                                                }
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
                                                    if (centroid != Offset.Unspecified) {
                                                        val newScale = (scale * zoomChange).coerceIn(1f, 4f)
                                                        scale = newScale
                                                        if (newScale > 1f) {
                                                            val maxOffsetX = (size.width * (newScale - 1f)) / 2f
                                                            val maxOffsetY = (size.height * (newScale - 1f)) / 2f
                                                            offsetX = (offsetX + panChange.x * newScale).coerceIn(-maxOffsetX, maxOffsetX)
                                                            offsetY = (offsetY + panChange.y * newScale).coerceIn(-maxOffsetY, maxOffsetY)
                                                        } else {
                                                            offsetX = 0f
                                                            offsetY = 0f
                                                        }
                                                    }
                                                    lastEvent.changes.forEach { it.consume() }
                                                } else if (!isMultiTouch) {
                                                    val change = lastEvent.changes.firstOrNull { it.pressed }
                                                    if (change != null) {
                                                        val pt = PdfStrokePoint(
                                                            x = (change.position.x / w).coerceIn(0f, 1f),
                                                            y = (change.position.y / h).coerceIn(0f, 1f)
                                                        )
                                                        if (tool == PdfDrawTool.ERASER) {
                                                            val pIdx = latestPageIndex
                                                            val radiusNorm = 0.032f / latestScale.coerceAtLeast(1f)
                                                            val current = annotationsMap[pIdx] ?: emptyList()
                                                            val filtered = current.filterNot { strokeHitsPoint(it, pt, radiusNorm) }
                                                            if (filtered.size != current.size) {
                                                                annotationsMap[pIdx] = filtered
                                                                dirtySaveVersion++
                                                            }
                                                        } else {
                                                            val prev = activeStrokePoints.lastOrNull()
                                                            if (prev == null || hypot(pt.x - prev.x, pt.y - prev.y) > 0.0018f) {
                                                                activeStrokePoints = activeStrokePoints + pt
                                                            }
                                                        }
                                                        change.consume()
                                                    }
                                                }
                                                lastEvent = awaitPointerEvent()
                                            }

                                            // Commit finished stroke
                                            if (!isMultiTouch && tool != PdfDrawTool.ERASER && activeStrokePoints.isNotEmpty()) {
                                                val pIdx = latestPageIndex
                                                val newStroke = PdfStroke(
                                                    id = UUID.randomUUID().toString(),
                                                    tool = tool,
                                                    colorArgb = latestColorArgb,
                                                    widthRatio = latestWidthRatio,
                                                    alpha = tool.defaultAlpha,
                                                    points = activeStrokePoints
                                                )
                                                annotationsMap[pIdx] = (annotationsMap[pIdx] ?: emptyList()) + newStroke
                                                redoMap[pIdx] = emptyList()
                                                activeStrokePoints = emptyList()
                                                dirtySaveVersion++
                                            } else {
                                                activeStrokePoints = emptyList()
                                            }
                                        }
                                    }
                                }
                        ) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = pdfItem?.title ?: "PDF",
                                contentScale = ContentScale.FillBounds,
                                modifier = Modifier.fillMaxSize()
                            )

                            // Vector Drawing Overlay
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                for (stroke in currentPageStrokes) {
                                    drawNormalizedStroke(stroke)
                                }
                                if (activeStrokePoints.isNotEmpty() &&
                                    activeTool != PdfDrawTool.HAND &&
                                    activeTool != PdfDrawTool.ERASER
                                ) {
                                    drawNormalizedStroke(
                                        PdfStroke(
                                            id = "preview",
                                            tool = activeTool,
                                            colorArgb = activeColorArgb,
                                            widthRatio = activeWidthRatio,
                                            alpha = activeTool.defaultAlpha,
                                            points = activeStrokePoints
                                        )
                                    )
                                }
                            }
                        }
                    }
                }

                // Compact page navigation pill when PDF has > 1 page
                if (pageCount > 1) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 6.dp),
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        shadowElevation = 4.dp
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            IconButton(
                                onClick = {
                                    if (currentPageIndex > 0) {
                                        currentPageIndex--
                                        scale = 1f; offsetX = 0f; offsetY = 0f
                                    }
                                },
                                enabled = currentPageIndex > 0,
                                modifier = Modifier.testTag("pdf_prev_page_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                    contentDescription = stringResource(R.string.pdf_prev_page)
                                )
                            }
                            Text(
                                text = "${currentPageIndex + 1} / $pageCount",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            IconButton(
                                onClick = {
                                    if (currentPageIndex < pageCount - 1) {
                                        currentPageIndex++
                                        scale = 1f; offsetX = 0f; offsetY = 0f
                                    }
                                },
                                enabled = currentPageIndex < pageCount - 1,
                                modifier = Modifier.testTag("pdf_next_page_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = stringResource(R.string.pdf_next_page)
                                )
                            }
                        }
                    }
                }
            }

            // Floating Drawing Tools Menu at the Bottom
            PdfDrawingToolbar(
                activeTool = activeTool,
                activeColorArgb = activeColorArgb,
                activeWidthRatio = activeWidthRatio,
                showStylePanel = showStylePanel,
                canUndo = currentPageStrokes.isNotEmpty(),
                canRedo = currentPageRedo.isNotEmpty(),
                hasStrokesOnPage = currentPageStrokes.isNotEmpty(),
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
                    if (activeTool in toolColors) {
                        toolColors[activeTool] = argb
                    }
                },
                onChangeWidthRatio = { width ->
                    if (activeTool in toolWidths) {
                        toolWidths[activeTool] = width
                    }
                },
                onToggleStylePanel = { showStylePanel = !showStylePanel },
                onUndo = {
                    val list = annotationsMap[currentPageIndex] ?: emptyList()
                    if (list.isNotEmpty()) {
                        val removed = list.last()
                        annotationsMap[currentPageIndex] = list.dropLast(1)
                        redoMap[currentPageIndex] = (redoMap[currentPageIndex] ?: emptyList()) + removed
                        dirtySaveVersion++
                    }
                },
                onRedo = {
                    val redoList = redoMap[currentPageIndex] ?: emptyList()
                    if (redoList.isNotEmpty()) {
                        val restored = redoList.last()
                        redoMap[currentPageIndex] = redoList.dropLast(1)
                        annotationsMap[currentPageIndex] = (annotationsMap[currentPageIndex] ?: emptyList()) + restored
                        dirtySaveVersion++
                    }
                },
                onRequestClearPage = { showClearPageDialog = true },
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
    }

    // Clear Page Confirm Dialog
    if (showClearPageDialog) {
        AlertDialog(
            onDismissRequest = { showClearPageDialog = false },
            title = { Text(stringResource(R.string.pdf_clear_page_title)) },
            text = { Text(stringResource(R.string.pdf_clear_page_message)) },
            confirmButton = {
                Button(
                    onClick = {
                        annotationsMap[currentPageIndex] = emptyList()
                        redoMap[currentPageIndex] = emptyList()
                        dirtySaveVersion++
                        showClearPageDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = RoseError)
                ) {
                    Text(stringResource(R.string.action_clear), color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearPageDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    // Rename PDF Dialog
    if (showRenameDialog) {
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text(stringResource(R.string.pdf_rename_title)) },
            text = {
                OutlinedTextField(
                    value = renameInput,
                    onValueChange = { renameInput = it },
                    placeholder = { Text(stringResource(R.string.pdf_rename_placeholder)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (renameInput.isNotBlank()) {
                            viewModel.renamePdf(pdfId, renameInput)
                        }
                        showRenameDialog = false
                    }
                ) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    // Delete PDF Dialog
    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text(stringResource(R.string.pdf_delete_title)) },
            text = { Text(stringResource(R.string.pdf_delete_message, pdfItem?.title ?: "PDF")) },
            confirmButton = {
                Button(
                    onClick = {
                        isDeletedLocally = true
                        showDeleteDialog = false
                        viewModel.deletePdf(pdfId)
                        viewModel.navigateTo(VaultViewModel.Screen.VaultList)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = RoseError)
                ) {
                    Text(stringResource(R.string.action_delete), color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

private fun DrawScope.drawNormalizedStroke(stroke: PdfStroke) {
    if (stroke.points.isEmpty()) return
    val w = size.width
    val h = size.height
    val color = Color(stroke.colorArgb).copy(alpha = stroke.alpha)
    val strokePx = (stroke.widthRatio * w).coerceAtLeast(1.5f)
    val cap = if (stroke.tool == PdfDrawTool.HIGHLIGHTER) StrokeCap.Square else StrokeCap.Round

    if (stroke.points.size == 1) {
        val pt = stroke.points[0]
        drawCircle(
            color = color,
            radius = strokePx / 2f,
            center = Offset(pt.x * w, pt.y * h)
        )
        return
    }

    val path = Path().apply {
        val first = stroke.points[0]
        moveTo(first.x * w, first.y * h)
        for (i in 1 until stroke.points.size) {
            val prev = stroke.points[i - 1]
            val curr = stroke.points[i]
            val midX = ((prev.x + curr.x) / 2f) * w
            val midY = ((prev.y + curr.y) / 2f) * h
            quadraticTo(prev.x * w, prev.y * h, midX, midY)
        }
        val last = stroke.points.last()
        lineTo(last.x * w, last.y * h)
    }

    drawPath(
        path = path,
        color = color,
        style = Stroke(
            width = strokePx,
            cap = cap,
            join = StrokeJoin.Round
        )
    )
}

private fun strokeHitsPoint(
    stroke: PdfStroke,
    target: PdfStrokePoint,
    radiusNorm: Float
): Boolean {
    val hitRadius = radiusNorm + stroke.widthRatio / 2f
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
        val t = if (lenSq <= 1e-8f) 0f else {
            (((target.x - a.x) * abx + (target.y - a.y) * aby) / lenSq).coerceIn(0f, 1f)
        }
        val projX = a.x + t * abx
        val projY = a.y + t * aby
        if (hypot(target.x - projX, target.y - projY) <= hitRadius) {
            return true
        }
    }
    return false
}
