package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.example.R
import com.example.data.DocumentScannerHelper
import com.example.data.ScanFilter
import com.example.data.ScannedPage
import com.example.ui.VaultViewModel
import com.example.ui.theme.RoseError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentScannerScreen(
    viewModel: VaultViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val scannerTempDir = remember {
        File(context.cacheDir, "scanner_temp").apply { if (!exists()) mkdirs() }
    }

    val pages = remember { mutableStateListOf<ScannedPage>() }
    var selectedPageIndex by remember { mutableIntStateOf(0) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isProcessingPreview by remember { mutableStateOf(false) }
    var isBuildingPdf by remember { mutableStateOf(false) }
    var permissionDeniedMsg by remember { mutableStateOf(false) }
    var pendingCameraFile by remember { mutableStateOf<File?>(null) }

    val defaultTitlePrefix = stringResource(R.string.scanner_default_title_prefix)
    var pdfTitle by remember {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.getDefault()).format(Date())
        mutableStateOf("${defaultTitlePrefix}_$stamp")
    }

    val currentPage = pages.getOrNull(selectedPageIndex)

    // Camera capture launcher
    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success: Boolean ->
        val capturedFile = pendingCameraFile
        if (success && capturedFile != null && capturedFile.exists() && capturedFile.length() > 0L) {
            pages.add(ScannedPage(id = UUID.randomUUID().toString(), sourceFile = capturedFile))
            selectedPageIndex = pages.lastIndex
        } else {
            capturedFile?.delete()
        }
        pendingCameraFile = null
    }

    fun launchCamera() {
        permissionDeniedMsg = false
        val file = File(scannerTempDir, "scan_${UUID.randomUUID()}.jpg")
        pendingCameraFile = file
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        takePictureLauncher.launch(uri)
    }

    // Runtime CAMERA permission launcher
    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted: Boolean ->
        if (granted) {
            launchCamera()
        } else {
            permissionDeniedMsg = true
        }
    }

    fun requestCameraOrCapture() {
        val hasPerm = ContextCompat.checkSelfPermission(
            context, Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (hasPerm) {
            launchCamera()
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    // Gallery picker launcher (zero broad storage permissions)
    val galleryPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val copied = withContext(Dispatchers.IO) {
                    try {
                        val dest = File(scannerTempDir, "gal_${UUID.randomUUID()}.jpg")
                        context.contentResolver.openInputStream(uri)?.use { inp ->
                            dest.outputStream().use { out -> inp.copyTo(out) }
                        }
                        if (dest.exists() && dest.length() > 0L) dest else null
                    } catch (_: Exception) {
                        null
                    }
                }
                if (copied != null) {
                    pages.add(ScannedPage(id = UUID.randomUUID().toString(), sourceFile = copied))
                    selectedPageIndex = pages.lastIndex
                }
            }
        }
    }

    // Render enhanced preview of the currently selected page
    LaunchedEffect(currentPage) {
        if (currentPage == null) {
            previewBitmap?.let { if (!it.isRecycled) it.recycle() }
            previewBitmap = null
            return@LaunchedEffect
        }
        isProcessingPreview = true
        val bmp = withContext(Dispatchers.IO) {
            val raw = DocumentScannerHelper.loadDownsampledBitmap(currentPage.sourceFile, maxSide = 1200)
                ?: return@withContext null
            val enhanced = DocumentScannerHelper.applyScanFilter(
                source = raw,
                filter = currentPage.filter,
                brightness = currentPage.brightness,
                contrast = currentPage.contrast,
                rotationDegrees = currentPage.rotationDegrees
            )
            if (enhanced !== raw && !raw.isRecycled) raw.recycle()
            enhanced
        }
        val old = previewBitmap
        previewBitmap = bmp
        if (old != null && !old.isRecycled && old !== bmp) old.recycle()
        isProcessingPreview = false
    }

    // Clean up temp bitmaps & files on exit
    DisposableEffect(Unit) {
        onDispose {
            previewBitmap?.let { if (!it.isRecycled) it.recycle() }
            previewBitmap = null
            try {
                scannerTempDir.listFiles()?.forEach { it.delete() }
            } catch (_: Exception) {}
        }
    }

    BackHandler {
        viewModel.navigateTo(VaultViewModel.Screen.VaultList)
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.scanner_title),
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Serif
                        )
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = { viewModel.navigateTo(VaultViewModel.Screen.VaultList) },
                        modifier = Modifier.testTag("scanner_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back)
                        )
                    }
                },
                actions = {
                    if (pages.isNotEmpty()) {
                        IconButton(onClick = { requestCameraOrCapture() }) {
                            Icon(
                                imageVector = Icons.Default.CameraAlt,
                                contentDescription = stringResource(R.string.scanner_take_photo)
                            )
                        }
                        IconButton(onClick = {
                            galleryPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }) {
                            Icon(
                                imageVector = Icons.Default.PhotoLibrary,
                                contentDescription = stringResource(R.string.scanner_pick_gallery)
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
        if (pages.isEmpty()) {
            // Empty state: invite user to capture or pick a document photo
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(28.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.size(92.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.DocumentScanner,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(46.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(20.dp))
                Text(
                    text = stringResource(R.string.scanner_empty_title),
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Serif
                    ),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.scanner_empty_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (permissionDeniedMsg) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.scanner_camera_permission_denied),
                        style = MaterialTheme.typography.bodySmall,
                        color = RoseError
                    )
                }
                Spacer(modifier = Modifier.height(28.dp))
                Button(
                    onClick = { requestCameraOrCapture() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("scanner_capture_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Default.CameraAlt, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.scanner_take_photo), fontWeight = FontWeight.Bold)
                }
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedButton(
                    onClick = {
                        galleryPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("scanner_gallery_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Default.PhotoLibrary, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.scanner_pick_gallery))
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .navigationBarsPadding()
            ) {
                // Multi-page preview
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                        .padding(12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (previewBitmap != null) {
                        Image(
                            bitmap = previewBitmap!!.asImageBitmap(),
                            contentDescription = stringResource(R.string.scanner_title),
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(8.dp))
                        )
                    }
                    if (isProcessingPreview) {
                        CircularProgressIndicator()
                    }
                }

                // Controls sheet
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 3.dp,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Page strip when multiple pages exist
                        if (pages.size > 1) {
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                itemsIndexed(pages, key = { _, p -> p.id }) { idx, _ ->
                                    val selected = idx == selectedPageIndex
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier.clickable { selectedPageIndex = idx }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "${idx + 1}",
                                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Icon(
                                                imageVector = Icons.Default.Close,
                                                contentDescription = stringResource(R.string.action_delete),
                                                tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier
                                                    .size(16.dp)
                                                    .clickable {
                                                        val removed = pages.removeAt(idx)
                                                        removed.sourceFile.delete()
                                                        selectedPageIndex = selectedPageIndex.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
                                                    }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Filter Chips + Rotate
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val page = currentPage
                            if (page != null) {
                                val filterOptions = listOf(
                                    ScanFilter.ORIGINAL to stringResource(R.string.scanner_filter_original),
                                    ScanFilter.ENHANCED_COLOR to stringResource(R.string.scanner_filter_enhanced),
                                    ScanFilter.BLACK_WHITE to stringResource(R.string.scanner_filter_bw),
                                    ScanFilter.GRAYSCALE to stringResource(R.string.scanner_filter_gray)
                                )
                                filterOptions.forEach { (filter, label) ->
                                    FilterChip(
                                        selected = page.filter == filter,
                                        onClick = {
                                            pages[selectedPageIndex] = page.copy(filter = filter)
                                        },
                                        label = { Text(label, fontSize = 12.sp) }
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        pages[selectedPageIndex] = page.copy(
                                            rotationDegrees = (page.rotationDegrees + 90) % 360
                                        )
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.RotateRight,
                                        contentDescription = stringResource(R.string.scanner_rotate)
                                    )
                                }
                            }
                        }

                        // Brightness & Contrast sliders (hidden for ORIGINAL)
                        if (currentPage != null && currentPage.filter != ScanFilter.ORIGINAL) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.scanner_brightness),
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.width(66.dp)
                                )
                                Slider(
                                    value = currentPage.brightness,
                                    onValueChange = { valB ->
                                        pages[selectedPageIndex] = currentPage.copy(brightness = valB)
                                    },
                                    valueRange = -0.35f..0.45f,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.scanner_contrast),
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.width(66.dp)
                                )
                                Slider(
                                    value = currentPage.contrast,
                                    onValueChange = { valC ->
                                        pages[selectedPageIndex] = currentPage.copy(contrast = valC)
                                    },
                                    valueRange = 0.7f..2.1f,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        // Document title + Save as PDF
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = pdfTitle,
                                onValueChange = { pdfTitle = it },
                                label = { Text(stringResource(R.string.scanner_pdf_name_label)) },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = {
                                    isBuildingPdf = true
                                    scope.launch {
                                        val bytes = DocumentScannerHelper.buildPdfFromScannedPages(pages.toList())
                                        isBuildingPdf = false
                                        if (bytes != null) {
                                            viewModel.importScannedPdfAndOpen(bytes, pdfTitle)
                                        }
                                    }
                                },
                                enabled = !isBuildingPdf && pages.isNotEmpty(),
                                modifier = Modifier
                                    .height(52.dp)
                                    .testTag("scanner_save_pdf_button"),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                            ) {
                                if (isBuildingPdf) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                } else {
                                    Icon(Icons.Default.PictureAsPdf, contentDescription = null)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.scanner_save_pdf), fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
