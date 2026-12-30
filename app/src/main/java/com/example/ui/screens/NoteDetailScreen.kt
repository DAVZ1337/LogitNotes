package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.FormatColorFill
import androidx.compose.material.icons.filled.FormatItalic
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.FormatStrikethrough
import androidx.compose.material.icons.filled.HorizontalRule
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Title
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.filled.AddLink
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Hub
import androidx.compose.ui.text.style.TextOverflow
import com.example.data.canBeLinked
import com.example.ui.components.NoteLinks
import com.example.R
import com.example.model.NoteAttachment
import com.example.ui.VaultViewModel
import com.example.ui.components.MarkdownViewer
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.EmeraldLight
import com.example.ui.theme.EmeraldPrimary
import com.example.ui.theme.RoseError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun NoteDetailScreen(
    viewModel: VaultViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val title by viewModel.noteTitle.collectAsState()
    val content by viewModel.noteContent.collectAsState()
    val folder by viewModel.noteFolder.collectAsState()
    val tags by viewModel.noteTags.collectAsState()
    val isPinned by viewModel.noteIsPinned.collectAsState()
    val isPreviewMode by viewModel.isPreviewMode.collectAsState()
    val attachments by viewModel.noteAttachments.collectAsState()

    val isSaving by viewModel.isSaving.collectAsState()
    val isExporting by viewModel.isExporting.collectAsState()
    val lastSavedTime by viewModel.lastSavedTime.collectAsState()
    val currentNoteHasCanvas by viewModel.currentNoteHasCanvas.collectAsState()

    var textFieldValue by remember { mutableStateOf(TextFieldValue(content, TextRange(content.length))) }
    val undoStack = remember { mutableStateListOf<String>() }
    val redoStack = remember { mutableStateListOf<String>() }

    fun pushUndoSnapshot(snapshot: String) {
        if (undoStack.lastOrNull() != snapshot) {
            if (undoStack.size >= 40) undoStack.removeAt(0)
            undoStack.add(snapshot)
            redoStack.clear()
        }
    }

    // Keep textFieldValue updated when note content changes externally
    LaunchedEffect(content) {
        if (content != textFieldValue.text) {
            val cursor = textFieldValue.selection.start.coerceIn(0, content.length)
            textFieldValue = TextFieldValue(content, TextRange(cursor))
        }
    }

    val noteTitles by viewModel.noteTitles.collectAsState(initial = null)
    var isDeletedLocally by remember { mutableStateOf(false) }

    // Fast debounced automatic save (400ms) - only while editing
    LaunchedEffect(title, content, isPreviewMode) {
        if (!isDeletedLocally && !isPreviewMode && (title.isNotBlank() || content.isNotBlank())) {
            delay(400)
            if (!isDeletedLocally && !isPreviewMode) {
                viewModel.saveCurrentNote()
            }
        }
    }

    // Lifecycle-aware auto-save when leaving or backgrounding the app
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (!isDeletedLocally && (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP)) {
                viewModel.saveCurrentNote()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            if (!isDeletedLocally) {
                viewModel.saveCurrentNote()
            }
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showAddTagDialog by remember { mutableStateOf(false) }
    var newTagInput by remember { mutableStateOf("") }
    var showFolderDialog by remember { mutableStateOf(false) }
    var newFolderInput by remember { mutableStateOf(folder) }
    var showNotePicker by remember { mutableStateOf(false) }
    var showExportMenu by remember { mutableStateOf(false) }
    var fullscreenImage by remember { mutableStateOf<Pair<ByteArray, String>?>(null) }

    var isBoldActive by remember { mutableStateOf(false) }
    var isItalicActive by remember { mutableStateOf(false) }

    val isCursorInBold = remember(textFieldValue, isBoldActive) {
        val text = textFieldValue.text
        val cursor = textFieldValue.selection.start
        val isAtEmpty = cursor >= 2 && cursor + 2 <= text.length &&
                text.substring(cursor - 2, cursor) == "**" &&
                text.substring(cursor, cursor + 2) == "**"
        val isAtClosing = cursor + 2 <= text.length && text.substring(cursor, cursor + 2) == "**"
        isBoldActive || isAtEmpty || isAtClosing
    }

    val isCursorInItalic = remember(textFieldValue, isItalicActive) {
        val text = textFieldValue.text
        val cursor = textFieldValue.selection.start
        val isAtEmpty = cursor >= 1 && cursor + 1 <= text.length &&
                text.substring(cursor - 1, cursor) == "*" &&
                text.substring(cursor, cursor + 1) == "*"
        val isAtClosing = cursor + 1 <= text.length && text.substring(cursor, cursor + 1) == "*" &&
                (cursor + 2 > text.length || text.substring(cursor, cursor + 2) != "**")
        isItalicActive || isAtEmpty || isAtClosing
    }

    fun toggleBold() {
        val text = textFieldValue.text
        val selection = textFieldValue.selection
        if (!selection.collapsed) {
            val start = minOf(selection.start, selection.end)
            val end = maxOf(selection.start, selection.end)
            val selected = text.substring(start, end)
            val newText: String
            val newSelection: TextRange
            if (selected.startsWith("**") && selected.endsWith("**") && selected.length >= 4) {
                val unwrapped = selected.substring(2, selected.length - 2)
                newText = text.substring(0, start) + unwrapped + text.substring(end)
                newSelection = TextRange(start, start + unwrapped.length)
            } else {
                newText = text.substring(0, start) + "**" + selected + "**" + text.substring(end)
                newSelection = TextRange(start + 2, end + 2)
            }
            textFieldValue = TextFieldValue(newText, newSelection)
            viewModel.updateNoteContent(newText)
            isBoldActive = false
        } else {
            val cursor = selection.start
            val isAtEmpty = cursor >= 2 && cursor + 2 <= text.length &&
                    text.substring(cursor - 2, cursor) == "**" &&
                    text.substring(cursor, cursor + 2) == "**"
            val isAtClosing = cursor + 2 <= text.length && text.substring(cursor, cursor + 2) == "**"

            if (isBoldActive || isAtEmpty || isAtClosing) {
                isBoldActive = false
                if (isAtEmpty) {
                    val newText = text.substring(0, cursor - 2) + text.substring(cursor + 2)
                    textFieldValue = TextFieldValue(newText, TextRange(cursor - 2))
                    viewModel.updateNoteContent(newText)
                } else if (isAtClosing) {
                    textFieldValue = TextFieldValue(text, TextRange(cursor + 2))
                }
            } else {
                isBoldActive = true
                val newText = text.substring(0, cursor) + "****" + text.substring(cursor)
                val newCursor = cursor + 2
                textFieldValue = TextFieldValue(newText, TextRange(newCursor))
                viewModel.updateNoteContent(newText)
            }
        }
    }

    fun toggleItalic() {
        val text = textFieldValue.text
        val selection = textFieldValue.selection
        if (!selection.collapsed) {
            val start = minOf(selection.start, selection.end)
            val end = maxOf(selection.start, selection.end)
            val selected = text.substring(start, end)
            val newText: String
            val newSelection: TextRange
            if (selected.startsWith("*") && selected.endsWith("*") && selected.length >= 2 && !selected.startsWith("**")) {
                val unwrapped = selected.substring(1, selected.length - 1)
                newText = text.substring(0, start) + unwrapped + text.substring(end)
                newSelection = TextRange(start, start + unwrapped.length)
            } else {
                newText = text.substring(0, start) + "*" + selected + "*" + text.substring(end)
                newSelection = TextRange(start + 1, end + 1)
            }
            textFieldValue = TextFieldValue(newText, newSelection)
            viewModel.updateNoteContent(newText)
            isItalicActive = false
        } else {
            val cursor = selection.start
            val isAtEmpty = cursor >= 1 && cursor + 1 <= text.length &&
                    text.substring(cursor - 1, cursor) == "*" &&
                    text.substring(cursor, cursor + 1) == "*"
            val isAtClosing = cursor + 1 <= text.length && text.substring(cursor, cursor + 1) == "*" &&
                    (cursor + 2 > text.length || text.substring(cursor, cursor + 2) != "**")

            if (isItalicActive || isAtEmpty || isAtClosing) {
                isItalicActive = false
                if (isAtEmpty) {
                    val newText = text.substring(0, cursor - 1) + text.substring(cursor + 1)
                    textFieldValue = TextFieldValue(newText, TextRange(cursor - 1))
                    viewModel.updateNoteContent(newText)
                } else if (isAtClosing) {
                    textFieldValue = TextFieldValue(text, TextRange(cursor + 1))
                }
            } else {
                isItalicActive = true
                val newText = text.substring(0, cursor) + "**" + text.substring(cursor)
                val newCursor = cursor + 1
                textFieldValue = TextFieldValue(newText, TextRange(newCursor))
                viewModel.updateNoteContent(newText)
            }
        }
    }

    fun cycleHeading() {
        val text = textFieldValue.text
        val cursor = textFieldValue.selection.start.coerceIn(0, text.length)
        val lineStart = text.lastIndexOf('\n', (cursor - 1).coerceAtLeast(0)).let { if (it == -1) 0 else it + 1 }
        val lineEnd = text.indexOf('\n', cursor).let { if (it == -1) text.length else it }
        val currentLine = text.substring(lineStart, lineEnd)

        val (newLine, cursorShift) = when {
            currentLine.startsWith("### ") -> Pair(currentLine.removePrefix("### "), -4)
            currentLine.startsWith("## ") -> Pair("### " + currentLine.removePrefix("## "), 1)
            currentLine.startsWith("# ") -> Pair("## " + currentLine.removePrefix("# "), 1)
            else -> Pair("# $currentLine", 2)
        }

        val newText = text.substring(0, lineStart) + newLine + text.substring(lineEnd)
        val newCursor = (cursor + cursorShift).coerceIn(lineStart, lineStart + newLine.length)
        textFieldValue = TextFieldValue(newText, TextRange(newCursor))
        viewModel.updateNoteContent(newText)
    }

    fun toggleLinePrefix(linePrefix: String) {
        val text = textFieldValue.text
        val cursor = textFieldValue.selection.start.coerceIn(0, text.length)
        val lineStart = text.lastIndexOf('\n', (cursor - 1).coerceAtLeast(0)).let { if (it == -1) 0 else it + 1 }
        val lineEnd = text.indexOf('\n', cursor).let { if (it == -1) text.length else it }
        val currentLine = text.substring(lineStart, lineEnd)

        val newText: String
        val newCursor: Int
        if (currentLine.startsWith(linePrefix)) {
            newText = text.substring(0, lineStart) + currentLine.removePrefix(linePrefix) + text.substring(lineEnd)
            newCursor = (cursor - linePrefix.length).coerceAtLeast(lineStart)
        } else {
            // Strip other common prefixes
            var cleaned = currentLine
            listOf("- [ ] ", "- [x] ", "- ", "1. ", "> ").forEach { p ->
                if (cleaned.startsWith(p)) cleaned = cleaned.removePrefix(p)
            }
            val diff = linePrefix.length - (currentLine.length - cleaned.length)
            newText = text.substring(0, lineStart) + linePrefix + cleaned + text.substring(lineEnd)
            newCursor = (cursor + diff).coerceIn(lineStart, newText.length)
        }
        textFieldValue = TextFieldValue(newText, TextRange(newCursor))
        viewModel.updateNoteContent(newText)
    }

    fun toggleCode() {
        val text = textFieldValue.text
        val selection = textFieldValue.selection
        if (!selection.collapsed) {
            val start = minOf(selection.start, selection.end)
            val end = maxOf(selection.start, selection.end)
            val selected = text.substring(start, end)
            val newText: String
            val newSelection: TextRange
            if (selected.startsWith("`") && selected.endsWith("`") && selected.length >= 2) {
                val unwrapped = selected.substring(1, selected.length - 1)
                newText = text.substring(0, start) + unwrapped + text.substring(end)
                newSelection = TextRange(start, start + unwrapped.length)
            } else {
                newText = text.substring(0, start) + "`" + selected + "`" + text.substring(end)
                newSelection = TextRange(start + 1, end + 1)
            }
            textFieldValue = TextFieldValue(newText, newSelection)
            viewModel.updateNoteContent(newText)
        } else {
            val cursor = selection.start
            val newText = text.substring(0, cursor) + "``" + text.substring(cursor)
            val newCursor = cursor + 1
            textFieldValue = TextFieldValue(newText, TextRange(newCursor))
            viewModel.updateNoteContent(newText)
        }
    }

    fun insertDivider() {
        val text = textFieldValue.text
        pushUndoSnapshot(text)
        val cursor = textFieldValue.selection.start
        val prefix = if (cursor > 0 && !text.substring(0, cursor).endsWith("\n")) "\n\n" else "\n"
        val toInsert = "${prefix}---\n\n"
        val newText = text.substring(0, cursor) + toInsert + text.substring(cursor)
        val newCursor = cursor + toInsert.length
        textFieldValue = TextFieldValue(newText, TextRange(newCursor))
        viewModel.updateNoteContent(newText)
    }

    fun wrapSelection(marker: String) {
        val text = textFieldValue.text
        pushUndoSnapshot(text)
        val selection = textFieldValue.selection
        if (!selection.collapsed) {
            val start = minOf(selection.start, selection.end)
            val end = maxOf(selection.start, selection.end)
            val selected = text.substring(start, end)
            val mLen = marker.length
            val newText: String
            val newSelection: TextRange
            if (selected.startsWith(marker) && selected.endsWith(marker) && selected.length >= mLen * 2) {
                val unwrapped = selected.substring(mLen, selected.length - mLen)
                newText = text.substring(0, start) + unwrapped + text.substring(end)
                newSelection = TextRange(start, start + unwrapped.length)
            } else {
                newText = text.substring(0, start) + marker + selected + marker + text.substring(end)
                newSelection = TextRange(start + mLen, end + mLen)
            }
            textFieldValue = TextFieldValue(newText, newSelection)
            viewModel.updateNoteContent(newText)
        } else {
            val cursor = selection.start
            val newText = text.substring(0, cursor) + marker + marker + text.substring(cursor)
            textFieldValue = TextFieldValue(newText, TextRange(cursor + marker.length))
            viewModel.updateNoteContent(newText)
        }
    }

    fun insertLinkTemplate() {
        val text = textFieldValue.text
        pushUndoSnapshot(text)
        val selection = textFieldValue.selection
        val start = minOf(selection.start, selection.end)
        val end = maxOf(selection.start, selection.end)
        val label = if (!selection.collapsed) text.substring(start, end) else "link"
        val inserted = "[$label](https://)"
        val newText = text.substring(0, start) + inserted + text.substring(end)
        textFieldValue = TextFieldValue(newText, TextRange(start + label.length + 3, start + inserted.length - 1))
        viewModel.updateNoteContent(newText)
    }

    fun insertNoteLink(noteTitle: String) {
        val text = textFieldValue.text
        pushUndoSnapshot(text)
        val inserted = "[[$noteTitle]]"
        val selection = textFieldValue.selection
        val newText = text.replaceRange(selection.min, selection.max, inserted)
        textFieldValue = TextFieldValue(newText, TextRange(selection.min + inserted.length))
        viewModel.updateNoteContent(newText)
    }

    fun insertImageEmbed(attachmentId: String) {
        val text = textFieldValue.text
        pushUndoSnapshot(text)
        val cursor = textFieldValue.selection.start.coerceIn(0, text.length)
        val prefix = if (cursor > 0 && !text.substring(0, cursor).endsWith("\n")) "\n\n" else "\n"
        val embed = "${prefix}![image](attachment://$attachmentId)\n\n"
        val newText = text.substring(0, cursor) + embed + text.substring(cursor)
        textFieldValue = TextFieldValue(newText, TextRange(cursor + embed.length))
        viewModel.updateNoteContent(newText)
        viewModel.saveCurrentNote()
    }

    // Live Visual Markdown Transformation for instant rich rendering inside the editor
    val markdownVisualTransformation = remember {
        VisualTransformation { annotText ->
            val raw = annotText.text
            val builder = AnnotatedString.Builder(raw)
            val syntaxFaintColor = Color(0x667A756D)
            val codeBgColor = Color(0x1F000000)

            // 1. Bold spans: **text**
            val boldRegex = Regex("""\*\*(.+?)\*\*""")
            boldRegex.findAll(raw).forEach { match ->
                val range = match.range
                builder.addStyle(
                    SpanStyle(color = syntaxFaintColor, fontSize = 11.sp),
                    range.first,
                    range.first + 2
                )
                builder.addStyle(
                    SpanStyle(fontWeight = FontWeight.Bold),
                    range.first + 2,
                    range.last - 1
                )
                builder.addStyle(
                    SpanStyle(color = syntaxFaintColor, fontSize = 11.sp),
                    range.last - 1,
                    range.last + 1
                )
            }

            // 2. Italic spans: *text* (excluding **)
            val italicRegex = Regex("""(?<!\*)\*([^*]+?)\*(?!\*)""")
            italicRegex.findAll(raw).forEach { match ->
                val range = match.range
                builder.addStyle(
                    SpanStyle(color = syntaxFaintColor, fontSize = 11.sp),
                    range.first,
                    range.first + 1
                )
                builder.addStyle(
                    SpanStyle(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic),
                    range.first + 1,
                    range.last
                )
                builder.addStyle(
                    SpanStyle(color = syntaxFaintColor, fontSize = 11.sp),
                    range.last,
                    range.last + 1
                )
            }

            // 3. Headings: # Heading
            val headingRegex = Regex("""(?m)^(#{1,3})\s+(.*)$""")
            headingRegex.findAll(raw).forEach { match ->
                val hashes = match.groups[1]!!
                val textGroup = match.groups[2]!!
                builder.addStyle(
                    SpanStyle(color = syntaxFaintColor, fontSize = 11.sp),
                    hashes.range.first,
                    hashes.range.last + 1
                )
                val fontSize = when (hashes.value.length) {
                    1 -> 20.sp
                    2 -> 18.sp
                    else -> 16.sp
                }
                builder.addStyle(
                    SpanStyle(fontWeight = FontWeight.Bold, fontSize = fontSize),
                    textGroup.range.first,
                    textGroup.range.last + 1
                )
            }

            // 4. Inline code: `code`
            val codeRegex = Regex("""`([^`\n]+)`""")
            codeRegex.findAll(raw).forEach { match ->
                builder.addStyle(
                    SpanStyle(
                        fontFamily = FontFamily.Monospace,
                        background = codeBgColor
                    ),
                    match.range.first,
                    match.range.last + 1
                )
            }

            // 5. Strikethrough: ~~text~~
            val strikeRegex = Regex("""~~(.+?)~~""")
            strikeRegex.findAll(raw).forEach { match ->
                val range = match.range
                builder.addStyle(
                    SpanStyle(color = syntaxFaintColor, fontSize = 11.sp),
                    range.first, range.first + 2
                )
                builder.addStyle(
                    SpanStyle(textDecoration = TextDecoration.LineThrough),
                    range.first + 2, range.last - 1
                )
                builder.addStyle(
                    SpanStyle(color = syntaxFaintColor, fontSize = 11.sp),
                    range.last - 1, range.last + 1
                )
            }

            // 6. Highlight: ==text==
            val highlightRegex = Regex("""==(.+?)==""")
            highlightRegex.findAll(raw).forEach { match ->
                val range = match.range
                builder.addStyle(
                    SpanStyle(color = syntaxFaintColor, fontSize = 11.sp),
                    range.first, range.first + 2
                )
                builder.addStyle(
                    SpanStyle(background = Color(0xCCFEF08A), color = Color(0xFF1E1E1C)),
                    range.first + 2, range.last - 1
                )
                builder.addStyle(
                    SpanStyle(color = syntaxFaintColor, fontSize = 11.sp),
                    range.last - 1, range.last + 1
                )
            }

            TransformedText(builder.toAnnotatedString(), OffsetMapping.Identity)
        }
    }

    // Save PDF to device launcher (zero broad storage permissions)
    val savePdfDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.writePendingPdfToUri(context, uri)
        } else {
            viewModel.clearPendingPdfSave()
        }
    }

    // Android Photo Picker for zero-permission inline image attachments
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            val fileName = "${context.getString(R.string.attachment_default_prefix, System.currentTimeMillis())}.jpg"
            viewModel.addAttachmentFromUri(uri, fileName) { savedAtt ->
                if (savedAtt.mimeType.startsWith("image/")) {
                    insertImageEmbed(savedAtt.id)
                }
            }
        }
    }

    // Android Document Picker for attachments
    val documentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            val fileName = context.getString(R.string.attachment_default_prefix, System.currentTimeMillis())
            viewModel.addAttachmentFromUri(uri, fileName)
        }
    }

    // BackHandler to auto-save note and return to list
    BackHandler {
        if (!isDeletedLocally) {
            viewModel.saveCurrentNote()
        }
        viewModel.goBack()
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Lock,
                                    contentDescription = null,
                                    tint = EmeraldLight,
                                    modifier = Modifier.size(12.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "AES-256",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = EmeraldLight
                                    )
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(8.dp))

                        if (isSaving) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(10.dp),
                                    strokeWidth = 1.5.dp,
                                    color = com.example.ui.theme.FolderAmber
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = stringResource(R.string.note_saving),
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                    color = com.example.ui.theme.TextSecondaryMuted
                                )
                            }
                        } else if (lastSavedTime != null) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = com.example.ui.theme.EmeraldSecurity,
                                    modifier = Modifier.size(12.dp)
                                )
                                Spacer(modifier = Modifier.width(2.dp))
                                Text(
                                    text = stringResource(R.string.note_saved),
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                    color = com.example.ui.theme.EmeraldSecurity
                                )
                            }
                        }
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            if (!isDeletedLocally) {
                                viewModel.saveCurrentNote()
                            }
                            viewModel.goBack()
                        },
                        modifier = Modifier.testTag("back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back_to_vault_detail)
                        )
                    }
                },
                actions = {
                    // Preview vs Edit Mode Toggle
                    IconButton(
                        onClick = { viewModel.togglePreviewMode() },
                        modifier = Modifier.testTag("toggle_preview_button")
                    ) {
                        Icon(
                            imageVector = if (isPreviewMode) Icons.Default.Edit else Icons.Default.Visibility,
                            contentDescription = if (isPreviewMode) stringResource(R.string.cd_edit_mode) else stringResource(R.string.cd_preview_mode),
                            tint = if (isPreviewMode) CyanAccent else EmeraldPrimary
                        )
                    }

                    // Export Menu (PDF Share, Save PDF to Device, Markdown)
                    Box {
                        IconButton(
                            onClick = { showExportMenu = true },
                            enabled = !isExporting,
                            modifier = Modifier.testTag("export_note_button")
                        ) {
                            if (isExporting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Share,
                                    contentDescription = stringResource(R.string.export_menu_title),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        DropdownMenu(
                            expanded = showExportMenu,
                            onDismissRequest = { showExportMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.export_note_pdf_share)) },
                                leadingIcon = { Icon(Icons.Default.PictureAsPdf, contentDescription = null, tint = RoseError) },
                                onClick = {
                                    showExportMenu = false
                                    viewModel.exportCurrentNoteAsPdf(context, saveToDevice = false)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.export_note_pdf_save)) },
                                leadingIcon = { Icon(Icons.Default.Save, contentDescription = null) },
                                onClick = {
                                    showExportMenu = false
                                    viewModel.exportCurrentNoteAsPdf(
                                        context = context,
                                        saveToDevice = true,
                                        onReadyToSave = { _, suggestedName ->
                                            savePdfDocumentLauncher.launch(suggestedName)
                                        }
                                    )
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.cd_export_markdown)) },
                                leadingIcon = { Icon(Icons.Default.Share, contentDescription = null) },
                                onClick = {
                                    showExportMenu = false
                                    viewModel.exportCurrentNoteAsMarkdown(context)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.export_folder_note)) },
                                leadingIcon = { Icon(Icons.Default.Folder, contentDescription = null) },
                                onClick = {
                                    showExportMenu = false
                                    viewModel.exportToFolder(onlyCurrentNote = true)
                                }
                            )
                        }
                    }

                    // Toggle Pin
                    IconButton(
                        onClick = { viewModel.togglePinned() },
                        modifier = Modifier.testTag("pin_note_button")
                    ) {
                        Icon(
                            imageVector = if (isPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                            contentDescription = stringResource(R.string.cd_pin_note),
                            tint = if (isPinned) EmeraldPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    // Delete Note
                    IconButton(
                        onClick = { showDeleteConfirm = true },
                        modifier = Modifier.testTag("delete_note_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = stringResource(R.string.cd_delete_note),
                            tint = RoseError.copy(alpha = 0.8f)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Note Meta Section (Folder & Tags)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                // Folder Chip (clickable to change)
                Surface(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            newFolderInput = folder
                            showFolderDialog = true
                        },
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "📁 $folder",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                            color = EmeraldLight
                        )
                    }
                }

                // Add Canvas / Image / Attachment Shortcuts
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Surface(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                viewModel.ensureNoteIdForCanvas { noteId ->
                                    viewModel.navigateTo(VaultViewModel.Screen.InfiniteCanvas(noteId))
                                }
                            }
                            .testTag("open_infinite_canvas_button"),
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Draw,
                                contentDescription = stringResource(R.string.canvas_open_label),
                                tint = EmeraldLight,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = stringResource(R.string.canvas_short_label),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            val id = viewModel.editingNoteId.value
                            viewModel.openFromHere(VaultViewModel.Screen.Graph(id))
                        },
                        modifier = Modifier.testTag("note_graph_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Hub,
                            contentDescription = stringResource(R.string.graph_connections),
                            tint = EmeraldLight,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier.testTag("attach_image_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Image,
                            contentDescription = stringResource(R.string.cd_attach_photo),
                            tint = EmeraldLight,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(
                        onClick = {
                            documentPickerLauncher.launch(arrayOf("*/*"))
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Default.AttachFile,
                            contentDescription = stringResource(R.string.cd_attach_file),
                            tint = CyanAccent,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            // Tags Row
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                tags.forEach { tag ->
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = Color(0xFF083344)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "#$tag",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                color = CyanAccent
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(R.string.cd_remove_tag),
                                tint = CyanAccent.copy(alpha = 0.7f),
                                modifier = Modifier
                                    .size(12.dp)
                                    .clickable { viewModel.removeTag(tag) }
                            )
                        }
                    }
                }
                Surface(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { showAddTagDialog = true },
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(12.dp)
                        )
                        Spacer(modifier = Modifier.width(2.dp))
                        Text(
                            text = stringResource(R.string.note_add_tag),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 4.dp),
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)
            )

            // Title (Read-only in Preview/View Mode, Editable in Edit Mode)
            if (isPreviewMode) {
                Text(
                    text = title.ifEmpty { stringResource(R.string.default_untitled_note) },
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontWeight = FontWeight.Bold,
                        color = if (title.isEmpty()) {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                        } else {
                            MaterialTheme.colorScheme.onBackground
                        }
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .testTag("note_title_preview")
                )
            } else {
                BasicTextField(
                    value = title,
                    onValueChange = { viewModel.updateNoteTitle(it) },
                    textStyle = MaterialTheme.typography.headlineSmall.copy(
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    ),
                    cursorBrush = SolidColor(EmeraldPrimary),
                    decorationBox = { innerTextField ->
                        Box(modifier = Modifier.fillMaxWidth()) {
                            if (title.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.note_title_placeholder),
                                    style = MaterialTheme.typography.headlineSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                    )
                                )
                            }
                            innerTextField()
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .testTag("note_title_input")
                )
            }

            // Markdown Formatting Toolbar (Shown only in Edit Mode)
            if (!isPreviewMode) {
                MarkdownToolbar(
                    isBoldActive = isCursorInBold,
                    isItalicActive = isCursorInItalic,
                    canUndo = undoStack.isNotEmpty(),
                    canRedo = redoStack.isNotEmpty(),
                    onUndo = {
                        if (undoStack.isNotEmpty()) {
                            redoStack.add(textFieldValue.text)
                            val prev = undoStack.removeAt(undoStack.lastIndex)
                            textFieldValue = TextFieldValue(prev, TextRange(prev.length))
                            viewModel.updateNoteContent(prev)
                        }
                    },
                    onRedo = {
                        if (redoStack.isNotEmpty()) {
                            undoStack.add(textFieldValue.text)
                            val next = redoStack.removeAt(redoStack.lastIndex)
                            textFieldValue = TextFieldValue(next, TextRange(next.length))
                            viewModel.updateNoteContent(next)
                        }
                    },
                    onToggleBold = {
                        pushUndoSnapshot(textFieldValue.text)
                        toggleBold()
                    },
                    onToggleItalic = {
                        pushUndoSnapshot(textFieldValue.text)
                        toggleItalic()
                    },
                    onToggleStrikethrough = { wrapSelection("~~") },
                    onToggleHighlight = { wrapSelection("==") },
                    onToggleHeading = {
                        pushUndoSnapshot(textFieldValue.text)
                        cycleHeading()
                    },
                    onToggleChecklist = {
                        pushUndoSnapshot(textFieldValue.text)
                        toggleLinePrefix("- [ ] ")
                    },
                    onToggleBulletList = {
                        pushUndoSnapshot(textFieldValue.text)
                        toggleLinePrefix("- ")
                    },
                    onToggleNumberedList = {
                        pushUndoSnapshot(textFieldValue.text)
                        toggleLinePrefix("1. ")
                    },
                    onToggleQuote = {
                        pushUndoSnapshot(textFieldValue.text)
                        toggleLinePrefix("> ")
                    },
                    onToggleCode = {
                        pushUndoSnapshot(textFieldValue.text)
                        toggleCode()
                    },
                    onInsertLink = { insertLinkTemplate() },
                    onLinkNote = { showNotePicker = true },
                    onInsertImage = {
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    onInsertDivider = { insertDivider() }
                )
            }

            // Main Editor or Markdown Preview
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                if (isPreviewMode) {
                    // Markdown Preview
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                    ) {
                        MarkdownViewer(
                            markdownText = content,
                            noteLinks = NoteLinks(
                                exists = { noteTitles?.find(it, folder) != null || noteTitles == null },
                                open = { viewModel.openLink(it, folder) }
                            ),
                            onCheckboxToggle = { lineIdx, isChecked ->
                                viewModel.toggleChecklistLine(lineIdx, isChecked)
                            },
                            imageLoader = { attId -> viewModel.loadDecryptedAttachmentBytes(attId) },
                            onImageClick = { bytes, caption -> fullscreenImage = bytes to caption }
                        )

                        // Infinite Canvas Card when a drawing exists
                        if (currentNoteHasCanvas) {
                            Spacer(modifier = Modifier.height(14.dp))
                            CanvasPreviewCard(
                                onClick = {
                                    viewModel.ensureNoteIdForCanvas { noteId ->
                                        viewModel.navigateTo(VaultViewModel.Screen.InfiniteCanvas(noteId))
                                    }
                                }
                            )
                        }

                        // Attachments Gallery in Preview
                        if (attachments.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(20.dp))
                            AttachmentsSection(
                                attachments = attachments,
                                viewModel = viewModel,
                                onOpenImage = { bytes, name -> fullscreenImage = bytes to name }
                            )
                        }
                    }
                } else {
                    // Markdown Text Editor
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                    ) {
                        BasicTextField(
                            value = textFieldValue,
                            onValueChange = { newVal ->
                                if (newVal.text != textFieldValue.text && (newVal.text.length - textFieldValue.text.length).let { it < -1 || it > 1 }) {
                                    pushUndoSnapshot(textFieldValue.text)
                                }
                                textFieldValue = newVal
                                viewModel.updateNoteContent(newVal.text)
                            },
                            visualTransformation = markdownVisualTransformation,
                            textStyle = TextStyle(
                                fontFamily = FontFamily.Default,
                                fontSize = 16.sp,
                                lineHeight = 24.sp,
                                color = MaterialTheme.colorScheme.onBackground
                            ),
                            cursorBrush = SolidColor(EmeraldPrimary),
                            decorationBox = { innerTextField ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(bottom = 120.dp)
                                ) {
                                    if (content.isEmpty()) {
                                        Text(
                                            text = stringResource(R.string.note_content_placeholder),
                                            style = TextStyle(
                                                fontSize = 16.sp,
                                                lineHeight = 24.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                            )
                                        )
                                    }
                                    innerTextField()
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("note_content_input")
                        )

                        if (currentNoteHasCanvas) {
                            CanvasPreviewCard(
                                onClick = {
                                    viewModel.ensureNoteIdForCanvas { noteId ->
                                        viewModel.navigateTo(VaultViewModel.Screen.InfiniteCanvas(noteId))
                                    }
                                }
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                        }

                        if (attachments.isNotEmpty()) {
                            AttachmentsSection(
                                attachments = attachments,
                                viewModel = viewModel,
                                onOpenImage = { bytes, name -> fullscreenImage = bytes to name }
                            )
                        }
                    }
                }
            }
        }
    }

    // Add Tag Dialog
    if (showAddTagDialog) {
        AlertDialog(
            onDismissRequest = { showAddTagDialog = false },
            title = { Text(stringResource(R.string.dialog_add_tag_title)) },
            text = {
                OutlinedTextField(
                    value = newTagInput,
                    onValueChange = { newTagInput = it },
                    placeholder = { Text(stringResource(R.string.dialog_add_tag_placeholder)) },
                    singleLine = true,
                    colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = EmeraldPrimary
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newTagInput.isNotBlank()) {
                            viewModel.addTag(newTagInput)
                            newTagInput = ""
                        }
                        showAddTagDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary)
                ) {
                    Text(stringResource(R.string.action_add), color = Color(0xFF022C22))
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddTagDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showNotePicker) {
        NotePicker(viewModel, onClose = { showNotePicker = false }) { picked ->
            showNotePicker = false
            insertNoteLink(picked)
        }
    }

    // Change Folder Dialog
    if (showFolderDialog) {
        AlertDialog(
            onDismissRequest = { showFolderDialog = false },
            title = { Text(stringResource(R.string.dialog_move_folder_title)) },
            text = {
                OutlinedTextField(
                    value = newFolderInput,
                    onValueChange = { newFolderInput = it },
                    placeholder = { Text(stringResource(R.string.dialog_folder_name_placeholder)) },
                    singleLine = true,
                    colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = EmeraldPrimary
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newFolderInput.isNotBlank()) {
                            viewModel.updateNoteFolder(newFolderInput)
                        }
                        showFolderDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary)
                ) {
                    Text(stringResource(R.string.action_save), color = Color(0xFF022C22))
                }
            },
            dismissButton = {
                TextButton(onClick = { showFolderDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    // Delete Note Confirm Dialog
    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text(stringResource(R.string.dialog_delete_confirm_title)) },
            text = { Text(stringResource(R.string.dialog_delete_confirm_message)) },
            confirmButton = {
                Button(
                    onClick = {
                        isDeletedLocally = true
                        showDeleteConfirm = false
                        viewModel.deleteCurrentNote()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = RoseError)
                ) {
                    Text(stringResource(R.string.action_delete), color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
    // Fullscreen image viewer dialog
    fullscreenImage?.let { (bytes, label) ->
        val bmp = remember(bytes) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }
        Dialog(
            onDismissRequest = { fullscreenImage = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.94f))
                    .clickable { fullscreenImage = null }
            ) {
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = label,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp)
                    )
                }
                IconButton(
                    onClick = { fullscreenImage = null },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 40.dp, end = 16.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.action_close),
                        tint = Color.White
                    )
                }
            }
        }
    }
}

/** Chooses the note that a link goes to. */
@Composable
private fun NotePicker(viewModel: VaultViewModel, onClose: () -> Unit, onPick: (String) -> Unit) {
    val notes by viewModel.allNotesFlow.collectAsState(initial = emptyList())
    var query by remember { mutableStateOf("") }
    val editingId = viewModel.editingNoteId.value
    val matches = notes.filter {
        it.id != editingId && canBeLinked(it.title) && it.title.contains(query.trim(), ignoreCase = true)
    }.map { it.title.trim() }.distinct()
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.toolbar_link_note)) },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(stringResource(R.string.graph_find)) },
                    singleLine = true
                )
                if (matches.isEmpty()) {
                    Text(stringResource(R.string.graph_no_results), Modifier.padding(vertical = 14.dp))
                }
                LazyColumn(Modifier.heightIn(max = 280.dp)) {
                    items(matches) { title ->
                        Text(
                            text = title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPick(title) }
                                .padding(vertical = 14.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onClose) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}

@Composable
private fun CanvasPreviewCard(onClick: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("note_canvas_preview_card"),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Draw,
                    contentDescription = null,
                    tint = EmeraldPrimary,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.canvas_card_title),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = stringResource(R.string.canvas_card_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun MarkdownToolbar(
    isBoldActive: Boolean,
    isItalicActive: Boolean,
    canUndo: Boolean,
    canRedo: Boolean,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onToggleBold: () -> Unit,
    onToggleItalic: () -> Unit,
    onToggleStrikethrough: () -> Unit,
    onToggleHighlight: () -> Unit,
    onToggleHeading: () -> Unit,
    onToggleChecklist: () -> Unit,
    onToggleBulletList: () -> Unit,
    onToggleNumberedList: () -> Unit,
    onToggleQuote: () -> Unit,
    onToggleCode: () -> Unit,
    onInsertLink: () -> Unit,
    onLinkNote: () -> Unit,
    onInsertImage: () -> Unit,
    onInsertDivider: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outline.copy(alpha = 0.15f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ToolbarIconButton(
                icon = Icons.AutoMirrored.Filled.Undo,
                label = stringResource(R.string.toolbar_undo),
                enabled = canUndo,
                onClick = onUndo
            )
            ToolbarIconButton(
                icon = Icons.AutoMirrored.Filled.Redo,
                label = stringResource(R.string.toolbar_redo),
                enabled = canRedo,
                onClick = onRedo
            )
            ToolbarIconButton(
                icon = Icons.Default.FormatBold,
                label = stringResource(R.string.toolbar_bold),
                isActive = isBoldActive,
                onClick = onToggleBold
            )
            ToolbarIconButton(
                icon = Icons.Default.FormatItalic,
                label = stringResource(R.string.toolbar_italic),
                isActive = isItalicActive,
                onClick = onToggleItalic
            )
            ToolbarIconButton(
                icon = Icons.Default.FormatStrikethrough,
                label = stringResource(R.string.toolbar_strikethrough),
                onClick = onToggleStrikethrough
            )
            ToolbarIconButton(
                icon = Icons.Default.FormatColorFill,
                label = stringResource(R.string.toolbar_highlight),
                onClick = onToggleHighlight
            )
            ToolbarIconButton(
                icon = Icons.Default.Title,
                label = stringResource(R.string.toolbar_heading),
                onClick = onToggleHeading
            )
            ToolbarIconButton(
                icon = Icons.Default.CheckBox,
                label = stringResource(R.string.toolbar_checklist),
                onClick = onToggleChecklist
            )
            ToolbarIconButton(
                icon = Icons.AutoMirrored.Filled.FormatListBulleted,
                label = stringResource(R.string.toolbar_bullet_list),
                onClick = onToggleBulletList
            )
            ToolbarIconButton(
                icon = Icons.Default.FormatListNumbered,
                label = stringResource(R.string.toolbar_numbered_list),
                onClick = onToggleNumberedList
            )
            ToolbarIconButton(
                icon = Icons.Default.FormatQuote,
                label = stringResource(R.string.toolbar_quote),
                onClick = onToggleQuote
            )
            ToolbarIconButton(
                icon = Icons.Default.Code,
                label = stringResource(R.string.toolbar_code),
                onClick = onToggleCode
            )
            ToolbarIconButton(
                icon = Icons.Default.Link,
                label = stringResource(R.string.toolbar_link),
                onClick = onInsertLink
            )
            ToolbarIconButton(
                icon = Icons.Default.AddLink,
                label = stringResource(R.string.toolbar_link_note),
                onClick = onLinkNote
            )
            ToolbarIconButton(
                icon = Icons.Default.Image,
                label = stringResource(R.string.toolbar_insert_image),
                onClick = onInsertImage
            )
            ToolbarIconButton(
                icon = Icons.Default.HorizontalRule,
                label = stringResource(R.string.toolbar_divider),
                onClick = onInsertDivider
            )
        }
    }
}

@Composable
private fun ToolbarIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    isActive: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .size(38.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(8.dp),
        color = if (isActive) com.example.ui.theme.TextPrimaryDark else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (isActive) EmeraldPrimary else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
        )
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = when {
                    !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                    isActive -> EmeraldLight
                    else -> MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun AttachmentsSection(
    attachments: List<NoteAttachment>,
    viewModel: VaultViewModel,
    onOpenImage: (ByteArray, String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.AttachFile,
                contentDescription = null,
                tint = CyanAccent,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.attachments_encrypted_count, attachments.size),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onBackground
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        attachments.forEach { att ->
            val isImage = att.mimeType.startsWith("image/")
            var imageBytes by remember(att.id) { mutableStateOf<ByteArray?>(null) }
            var thumbBitmap by remember(att.id) { mutableStateOf<Bitmap?>(null) }

            if (isImage) {
                LaunchedEffect(att.id) {
                    val result = withContext(Dispatchers.IO) {
                        val raw = viewModel.loadDecryptedAttachmentBytesSync(att) ?: return@withContext null
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
                        var sample = 1
                        while (bounds.outWidth / sample > 240 || bounds.outHeight / sample > 240) {
                            sample *= 2
                        }
                        val bmp = BitmapFactory.decodeByteArray(
                            raw, 0, raw.size,
                            BitmapFactory.Options().apply { inSampleSize = sample }
                        )
                        if (bmp != null) Pair(raw, bmp) else null
                    }
                    imageBytes = result?.first
                    thumbBitmap = result?.second
                }
            }

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .clickable(enabled = isImage && imageBytes != null) {
                        imageBytes?.let { onOpenImage(it, att.fileName) }
                    },
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (thumbBitmap != null) {
                            Image(
                                bitmap = thumbBitmap!!.asImageBitmap(),
                                contentDescription = att.fileName,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(52.dp)
                                    .clip(RoundedCornerShape(8.dp))
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(52.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xFF064E3B)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (isImage) Icons.Default.Image else Icons.Default.AttachFile,
                                    contentDescription = null,
                                    tint = EmeraldLight,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = att.fileName,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                maxLines = 1,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Text(
                                text = stringResource(R.string.attachment_encrypted_info, (att.sizeBytes / 1024).coerceAtLeast(1)),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    IconButton(
                        onClick = { viewModel.deleteAttachment(att.id) }
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = stringResource(R.string.cd_delete_attachment),
                            tint = RoseError.copy(alpha = 0.75f),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}
