package com.example.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.data.CanvasStorageManager
import com.example.data.LinkIndex
import com.example.data.NotePdfExporter
import com.example.data.NoteTitles
import com.example.data.PdfStorageManager
import com.example.data.Point
import com.example.data.VaultFileManager
import com.example.data.VaultRepository
import com.example.data.canBeLinked
import com.example.data.local.VaultDatabase
import com.example.data.renameLinks
import com.example.model.Note
import com.example.model.NoteAttachment
import com.example.model.NoteCanvasData
import com.example.model.PdfDocumentItem
import com.example.model.PdfStroke
import com.example.model.VaultStats
import com.example.security.BiometricHelper
import com.example.security.CryptoManager
import com.example.ui.screens.GraphViewport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

class VaultViewModel(application: Application) : AndroidViewModel(application) {

    private val database = VaultDatabase.getDatabase(application)
    private val cryptoManager = CryptoManager(application)
    val fileManager = VaultFileManager(application, cryptoManager)

    val repository = VaultRepository(
        context = application,
        dao = database.vaultDao(),
        cryptoManager = cryptoManager,
        fileManager = fileManager
    )
    val pdfStorageManager = PdfStorageManager(
        context = application,
        cryptoManager = cryptoManager,
        fileManager = fileManager
    )
    val canvasStorageManager = CanvasStorageManager(
        context = application,
        cryptoManager = cryptoManager,
        fileManager = fileManager
    )
    val notePdfExporter = NotePdfExporter(
        context = application,
        fileManager = fileManager
    )

    // Auth / Lock State
    private val _isVaultInitialized = MutableStateFlow(cryptoManager.isVaultInitialized)
    val isVaultInitialized: StateFlow<Boolean> = _isVaultInitialized.asStateFlow()

    private val _isUnlocked = MutableStateFlow(cryptoManager.isUnlocked)
    val isUnlocked: StateFlow<Boolean> = _isUnlocked.asStateFlow()

    private val _unlockError = MutableStateFlow<String?>(null)
    val unlockError: StateFlow<String?> = _unlockError.asStateFlow()

    val isBiometricAvailable: Boolean = BiometricHelper.isBiometricAvailable(application)
    val isBiometricEnabled: Boolean get() = cryptoManager.isBiometricEnabled

    // Navigation / Screen
    sealed interface Screen {
        object VaultList : Screen
        data class NoteDetail(val noteId: String?) : Screen
        data class PdfAnnotator(val pdfId: String) : Screen
        data class InfiniteCanvas(val noteId: String) : Screen
        object DocumentScanner : Screen

        /** The whole vault, or only a note and the ones near it. */
        data class Graph(val noteId: String?) : Screen
        object Trash : Screen
        object Settings : Screen
    }

    private val _currentScreen = MutableStateFlow<Screen>(Screen.VaultList)
    val currentScreen: StateFlow<Screen> = _currentScreen.asStateFlow()

    // Filter & Search
    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _selectedFolder = MutableStateFlow<String?>(null)
    val selectedFolder: StateFlow<String?> = _selectedFolder.asStateFlow()

    private val _selectedTag = MutableStateFlow<String?>(null)
    val selectedTag: StateFlow<String?> = _selectedTag.asStateFlow()

    // Notes List
    val allNotesFlow = repository.getDecryptedNotesFlow()
    val filteredNotes = combine(
        allNotesFlow,
        _searchQuery,
        _selectedFolder,
        _selectedTag
    ) { notes, query, folder, tag ->
        notes.filter { note ->
            val matchesFolder = folder == null || note.folder.equals(folder, ignoreCase = true)
            val matchesTag = tag == null || note.tags.any { it.equals(tag, ignoreCase = true) }
            val matchesQuery = query.isBlank() ||
                    note.title.contains(query, ignoreCase = true) ||
                    note.content.contains(query, ignoreCase = true) ||
                    note.tags.any { it.contains(query, ignoreCase = true) }
            matchesFolder && matchesTag && matchesQuery
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Links between notes
    val noteTitles = allNotesFlow.map { NoteTitles(it) }.flowOn(Dispatchers.Default)
    val noteGraph = flow {
        val index = LinkIndex()
        emitAll(allNotesFlow.map { index.build(it) })
    }.flowOn(Dispatchers.Default)

    /** Where the graph was, so that coming back from a note finds it the same. */
    var graphPoints: Map<String, Point> = emptyMap()
    var graphViews: Map<Screen.Graph, GraphViewport> = emptyMap()

    // Vault Owner Name (from CryptoManager / user setup)
    private val appPrefs = application.getSharedPreferences("vault_user_profile", Context.MODE_PRIVATE)
    private val _vaultOwnerName = MutableStateFlow(cryptoManager.vaultName)
    val vaultOwnerName: StateFlow<String> = _vaultOwnerName.asStateFlow()

    // Dark Mode Theme State
    private val _isDarkMode = MutableStateFlow(appPrefs.getBoolean("dark_mode_enabled", false))
    val isDarkMode: StateFlow<Boolean> = _isDarkMode.asStateFlow()

    fun toggleDarkMode() {
        val newMode = !_isDarkMode.value
        _isDarkMode.value = newMode
        appPrefs.edit().putBoolean("dark_mode_enabled", newMode).apply()
    }

    fun setDarkMode(enabled: Boolean) {
        _isDarkMode.value = enabled
        appPrefs.edit().putBoolean("dark_mode_enabled", enabled).apply()
    }

    // App Language State (default: "system" -> matches phone's language)
    private val _appLanguage = MutableStateFlow(appPrefs.getString("app_language", AppLanguage.SYSTEM.code) ?: AppLanguage.SYSTEM.code)
    val appLanguage: StateFlow<String> = _appLanguage.asStateFlow()

    fun setAppLanguage(languageCode: String) {
        _appLanguage.value = languageCode
        appPrefs.edit().putString("app_language", languageCode).apply()
        refreshVaultStats()
    }

    private fun localizedContext(): Context {
        return LocaleHelper.applyLocale(getApplication(), _appLanguage.value)
    }

    // Explicit folders created by user
    private val _customFolders = MutableStateFlow(
        appPrefs.getString("custom_folders", "")?.split(",")?.map { it.trim() }?.filter { it.isNotBlank() } ?: emptyList()
    )
    val customFolders: StateFlow<List<String>> = _customFolders.asStateFlow()

    // Combined folders
    val folders = combine(allNotesFlow, _customFolders) { notes, custom ->
        (custom + notes.map { it.folder }).distinct().filter { it.isNotBlank() }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val tags = allNotesFlow.combine(_selectedTag) { notes, _ ->
        notes.flatMap { it.tags }.distinct().filter { it.isNotBlank() }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Active Note Editor State
    private val _editingNoteId = MutableStateFlow<String?>(null)
    val editingNoteId: StateFlow<String?> = _editingNoteId.asStateFlow()

    private val _noteTitle = MutableStateFlow("")
    val noteTitle: StateFlow<String> = _noteTitle.asStateFlow()

    private val _noteContent = MutableStateFlow("")
    val noteContent: StateFlow<String> = _noteContent.asStateFlow()

    private val _noteFolder = MutableStateFlow("General")
    val noteFolder: StateFlow<String> = _noteFolder.asStateFlow()

    private val _noteTags = MutableStateFlow<List<String>>(emptyList())
    val noteTags: StateFlow<List<String>> = _noteTags.asStateFlow()

    private val _noteIsPinned = MutableStateFlow(false)
    val noteIsPinned: StateFlow<Boolean> = _noteIsPinned.asStateFlow()

    private val _noteAttachments = MutableStateFlow<List<NoteAttachment>>(emptyList())
    val noteAttachments: StateFlow<List<NoteAttachment>> = _noteAttachments.asStateFlow()

    private val _isPreviewMode = MutableStateFlow(false)
    val isPreviewMode: StateFlow<Boolean> = _isPreviewMode.asStateFlow()

    // Vault Stats
    private val _vaultStats = MutableStateFlow(VaultStats())
    val vaultStats: StateFlow<VaultStats> = _vaultStats.asStateFlow()

    private val _vaultStoragePath = MutableStateFlow(fileManager.getVaultStoragePath())
    val vaultStoragePath: StateFlow<String> = _vaultStoragePath.asStateFlow()

    private val _vaultStorageType = MutableStateFlow(fileManager.getVaultLocationType())
    val vaultStorageType: StateFlow<String> = _vaultStorageType.asStateFlow()

    // Plain .md files left by versions up to 3.5.1
    private val _hasLegacyMarkdown = MutableStateFlow(repository.hasLegacyMarkdown())
    val hasLegacyMarkdown: StateFlow<Boolean> = _hasLegacyMarkdown.asStateFlow()

    private val _showLegacyMarkdownPrompt = MutableStateFlow(
        _hasLegacyMarkdown.value && !appPrefs.getBoolean("legacy_md_prompt_seen", false)
    )
    val showLegacyMarkdownPrompt: StateFlow<Boolean> = _showLegacyMarkdownPrompt.asStateFlow()

    private val _isSaving = MutableStateFlow(false)
    val isSaving: StateFlow<Boolean> = _isSaving.asStateFlow()

    private val _lastSavedTime = MutableStateFlow<Long?>(null)
    val lastSavedTime: StateFlow<Long?> = _lastSavedTime.asStateFlow()

    private val _isExporting = MutableStateFlow(false)
    val isExporting: StateFlow<Boolean> = _isExporting.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    // PDF Documents State
    private val _pdfDocuments = MutableStateFlow<List<PdfDocumentItem>>(emptyList())
    val pdfDocuments: StateFlow<List<PdfDocumentItem>> = _pdfDocuments.asStateFlow()

    private val _trashedPdfDocuments = MutableStateFlow<List<PdfDocumentItem>>(emptyList())
    val trashedPdfDocuments: StateFlow<List<PdfDocumentItem>> = _trashedPdfDocuments.asStateFlow()

    // Trashed Notes Flow
    val trashedNotesFlow = repository.getTrashedNotesFlow()

    // Current note canvas existence indicator
    private val _currentNoteHasCanvas = MutableStateFlow(false)
    val currentNoteHasCanvas: StateFlow<Boolean> = _currentNoteHasCanvas.asStateFlow()

    // Security Settings State
    private val _isScreenProtectionEnabled = MutableStateFlow(cryptoManager.isFlagSecureEnabled)
    val isScreenProtectionEnabled: StateFlow<Boolean> = _isScreenProtectionEnabled.asStateFlow()

    private val _autoLockTimeoutSeconds = MutableStateFlow(cryptoManager.autoLockTimeoutSeconds)
    val autoLockTimeoutSeconds: StateFlow<Int> = _autoLockTimeoutSeconds.asStateFlow()

    private val _isChangingPassword = MutableStateFlow(false)
    val isChangingPassword: StateFlow<Boolean> = _isChangingPassword.asStateFlow()

    private var lastBackgroundTimestampMs: Long = 0L

    /** A PDF picked while the vault was locked. It is imported after unlocking. */
    private var pdfToImport: Uri? = null

    // Pending file for ActivityResultContracts.CreateDocument("application/pdf") save-to-device flow
    private val _pendingPdfSaveFile = MutableStateFlow<File?>(null)
    val pendingPdfSaveFile: StateFlow<File?> = _pendingPdfSaveFile.asStateFlow()

    init {
        refreshVaultStats()
        if (cryptoManager.isUnlocked) {
            refreshPdfList()
        }
        viewModelScope.launch {
            _isUnlocked.collect { unlocked ->
                val uri = pdfToImport
                if (unlocked && uri != null) {
                    pdfToImport = null
                    importPdfAndOpen(uri)
                }
            }
        }
    }

    fun setScreenProtectionEnabled(enabled: Boolean) {
        cryptoManager.isFlagSecureEnabled = enabled
        _isScreenProtectionEnabled.value = enabled
    }

    fun setAutoLockTimeoutSeconds(seconds: Int) {
        cryptoManager.autoLockTimeoutSeconds = seconds
        _autoLockTimeoutSeconds.value = seconds
    }

    fun onAppBackgrounded() {
        lastBackgroundTimestampMs = System.currentTimeMillis()
        if (_currentScreen.value is Screen.NoteDetail) finishRename()
    }

    fun onAppForegrounded() {
        if (!_isUnlocked.value) return
        val timeoutSec = _autoLockTimeoutSeconds.value
        if (timeoutSec < 0 || lastBackgroundTimestampMs == 0L) return
        val elapsedMs = System.currentTimeMillis() - lastBackgroundTimestampMs
        lastBackgroundTimestampMs = 0L
        if (timeoutSec == 0 || elapsedMs >= timeoutSec * 1000L) {
            lockVault()
        }
    }

    fun changeMasterPassword(
        currentPassword: String,
        newPassword: String,
        onResult: (Boolean, String) -> Unit
    ) {
        viewModelScope.launch {
            val locCtx = localizedContext()
            if (newPassword.length < 4) {
                onResult(false, locCtx.getString(R.string.error_master_password_length))
                return@launch
            }
            _isChangingPassword.value = true
            try {
                val changed = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    cryptoManager.changePassword(currentPassword, newPassword)
                }
                if (!changed) {
                    onResult(false, locCtx.getString(R.string.error_wrong_password))
                    return@launch
                }
                onResult(true, locCtx.getString(R.string.security_password_changed_ok))
            } catch (e: Exception) {
                e.printStackTrace()
                onResult(false, locCtx.getString(R.string.security_password_change_error))
            } finally {
                _isChangingPassword.value = false
            }
        }
    }

    // Auth Actions
    fun setupVault(
        name: String,
        password: String,
        enableBiometric: Boolean,
        storageType: String = "SANDBOX",
        customStoragePath: String? = null
    ) {
        if (password.length < 4) {
            _unlockError.value = localizedContext().getString(R.string.error_master_password_length)
            return
        }
        val cleanName = name.trim().ifBlank { localizedContext().getString(R.string.default_vault_name) }
        fileManager.setVaultLocation(storageType, customStoragePath)
        _vaultStoragePath.value = fileManager.getVaultStoragePath()
        _vaultStorageType.value = fileManager.getVaultLocationType()
        val success = cryptoManager.setupVault(cleanName, password, enableBiometric)
        if (success) {
            _vaultOwnerName.value = cleanName
            _isVaultInitialized.value = true
            _isUnlocked.value = true
            _unlockError.value = null
            refreshVaultStats()
            refreshPdfList()
        } else {
            _unlockError.value = localizedContext().getString(R.string.error_init_vault)
        }
    }

    fun unlockWithPassword(password: String) {
        val success = cryptoManager.unlockWithPassword(password)
        if (success) {
            _isUnlocked.value = true
            _unlockError.value = null
            refreshVaultStats()
            refreshPdfList()
        } else {
            _unlockError.value = localizedContext().getString(R.string.error_wrong_password)
        }
    }

    fun unlockWithBiometric() {
        val success = cryptoManager.unlockWithBiometric()
        if (success) {
            _isUnlocked.value = true
            _unlockError.value = null
            refreshVaultStats()
            refreshPdfList()
        } else {
            _unlockError.value = localizedContext().getString(R.string.error_biometric_auth)
        }
    }

    fun lockVault() {
        linkedTitle = ""
        cryptoManager.lockVault()
        repository.clearDecryptedCache()
        pdfStorageManager.clearTempFiles()
        _pdfDocuments.value = emptyList()
        _trashedPdfDocuments.value = emptyList()
        _isUnlocked.value = false
        _currentScreen.value = Screen.VaultList
        _editingNoteId.value = null
        backStack.clear()
        graphPoints = emptyMap()
        graphViews = emptyMap()
    }

    /** Deletes a vault that nobody can open any more, to start with a new one. */
    fun eraseVault() {
        if (_isUnlocked.value) return
        viewModelScope.launch {
            try {
                repository.eraseVault()
                pdfStorageManager.clearTempFiles()
                appPrefs.edit().remove("custom_folders").apply()
                _customFolders.value = emptyList()
                _searchQuery.value = ""
                _selectedFolder.value = null
                _selectedTag.value = null
                _hasLegacyMarkdown.value = false
                _showLegacyMarkdownPrompt.value = false
                _unlockError.value = null
                _isVaultInitialized.value = false
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                e.printStackTrace()
                _unlockError.value = localizedContext().getString(R.string.forgot_password_error)
            }
        }
    }

    fun showUnlockError(message: String) {
        _unlockError.value = message
    }

    fun clearUnlockError() {
        _unlockError.value = null
    }

    // Navigation
    /** The notes and graphs that led to the current screen through links. */
    private val backStack = ArrayDeque<Screen>()

    /** Opens a screen that goes back to this one. */
    fun openFromHere(screen: Screen) {
        val here = _currentScreen.value
        val origin = if (here is Screen.NoteDetail) Screen.NoteDetail(_editingNoteId.value) else here
        navigateTo(screen)
        if (origin != screen) backStack.addLast(origin)
    }

    fun goBack() {
        val previous = backStack.removeLastOrNull() ?: Screen.VaultList
        navigateTo(previous)
    }

    /** Opens the note that a link names, or creates it if there is none. */
    fun openLink(title: String, folder: String) {
        viewModelScope.launch {
            val existing = NoteTitles(repository.getActiveNotes()).find(title, folder)?.id
            if (!_isUnlocked.value) return@launch
            val id = existing ?: try {
                saveMutex.withLock { repository.saveNote(null, title.trim(), "", folder, emptyList()) }
            } catch (e: SecurityException) {
                // The vault was locked meanwhile
                return@launch
            }
            if (!_isUnlocked.value) return@launch
            openFromHere(Screen.NoteDetail(id))
            if (existing == null) _isPreviewMode.value = false
        }
    }

    fun navigateTo(screen: Screen) {
        if (_currentScreen.value is Screen.NoteDetail) {
            saveCurrentNote()
            finishRename()
        }
        if (screen is Screen.VaultList || _currentScreen.value is Screen.VaultList) backStack.clear()
        _currentScreen.value = screen
        if (screen is Screen.NoteDetail) {
            loadNote(screen.noteId)
        } else if (screen is Screen.Settings) {
            refreshVaultStats()
        }
    }

    // Filters
    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun updateVaultOwnerName(name: String) {
        val clean = name.trim().ifBlank { localizedContext().getString(R.string.default_vault_name) }
        _vaultOwnerName.value = clean
        cryptoManager.vaultName = clean
        appPrefs.edit().putString("vault_owner_name", clean).apply()
    }

    fun createFolder(folderName: String) {
        val clean = folderName.trim().ifBlank { localizedContext().getString(R.string.default_new_folder) }
        if (!_customFolders.value.contains(clean)) {
            val updated = _customFolders.value + clean
            _customFolders.value = updated
            appPrefs.edit().putString("custom_folders", updated.joinToString(",")).apply()
        }
    }

    fun renameFolder(oldFolder: String, newFolder: String) {
        val cleanOld = oldFolder.trim()
        val cleanNew = newFolder.trim()
        if (cleanOld.isBlank() || cleanNew.isBlank() || cleanOld.equals(cleanNew, ignoreCase = true)) return

        viewModelScope.launch {
            _isSaving.value = true
            saveMutex.withLock { repository.renameFolder(cleanOld, cleanNew) }
            pdfStorageManager.renameFolder(cleanOld, cleanNew)
            refreshPdfList()

            val currentCustom = _customFolders.value.filterNot { it.equals(cleanOld, ignoreCase = true) }.toMutableList()
            currentCustom.add(cleanNew)
            val distinctUpdated = currentCustom.distinct()
            _customFolders.value = distinctUpdated
            appPrefs.edit().putString("custom_folders", distinctUpdated.joinToString(",")).apply()

            if (_selectedFolder.value?.equals(cleanOld, ignoreCase = true) == true) {
                _selectedFolder.value = cleanNew
            }
            if (_noteFolder.value.equals(cleanOld, ignoreCase = true)) {
                _noteFolder.value = cleanNew
            }
            _isSaving.value = false
            refreshVaultStats()
            _statusMessage.value = localizedContext().getString(R.string.status_folder_renamed, cleanNew)
        }
    }

    fun deleteFolder(folderName: String) {
        val clean = folderName.trim()
        viewModelScope.launch {
            saveMutex.withLock { repository.renameFolder(clean, "General") }
            val currentCustom = _customFolders.value.filterNot { it.equals(clean, ignoreCase = true) }
            _customFolders.value = currentCustom
            appPrefs.edit().putString("custom_folders", currentCustom.joinToString(",")).apply()
            if (_selectedFolder.value.equals(clean, ignoreCase = true)) {
                _selectedFolder.value = null
            }
            refreshVaultStats()
            _statusMessage.value = localizedContext().getString(R.string.status_folder_deleted)
        }
    }

    fun selectFolder(folder: String?) {
        _selectedFolder.value = folder
    }

    fun selectTag(tag: String?) {
        _selectedTag.value = if (_selectedTag.value == tag) null else tag
    }

    // The title that the links to the open note have. They are updated once the new title is
    // finished, because half a title could be the title of another note.
    private var linkedTitle = ""

    fun finishRename() {
        val id = _editingNoteId.value ?: return
        val old = linkedTitle
        val new = _noteTitle.value.trim()
        if (isDeletingNote || old.isBlank() || old == new || !canBeLinked(new)) return
        linkedTitle = new
        val session = editSession
        viewModelScope.launch {
            val changed = saveMutex.withLock {
                try {
                    repository.renameNoteLinks(id, old, new)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    e.printStackTrace()
                    emptySet()
                }
            }
            if (id in changed && session == editSession) {
                updateNoteContent(renameLinks(_noteContent.value, old, new))
                saveCurrentNote()
            }
        }
    }

    private var isDeletingNote = false

    private var loadNoteJob: kotlinx.coroutines.Job? = null

    // Every edit gets a new revision, so a save that finishes late only marks as saved what it
    // actually wrote. The session changes each time a note is opened, so that a late save of one
    // note never touches the state of the next one.
    private var editRevision = 0L
    private var savedRevision = 0L
    private var editSession = 0L
    private var hasUnsavedChanges: Boolean
        get() = editRevision != savedRevision
        set(value) {
            if (value) editRevision++ else savedRevision = editRevision
        }

    // Runs note writes one at a time and in order
    private val saveMutex = Mutex()

    // Note Editing
    private fun loadNote(noteId: String?) {
        isDeletingNote = false
        editSession++
        hasUnsavedChanges = false
        loadNoteJob?.cancel()
        val targetId = noteId ?: java.util.UUID.randomUUID().toString()
        _editingNoteId.value = targetId
        // Saved notes open in View (Preview) Mode; new notes open in Edit Mode
        _isPreviewMode.value = noteId != null
        _lastSavedTime.value = null
        linkedTitle = ""
        _noteTitle.value = ""
        _noteContent.value = ""
        if (noteId == null) {
            // New Note
            _noteFolder.value = _selectedFolder.value ?: "General"
            _noteTags.value = _selectedTag.value?.let { listOf(it) } ?: emptyList()
            _noteIsPinned.value = false
            _noteAttachments.value = emptyList()
            _currentNoteHasCanvas.value = false
        } else {
            _currentNoteHasCanvas.value = canvasStorageManager.hasCanvas(noteId)
            loadNoteJob = viewModelScope.launch {
                // Wait for pending saves, or a note reopened quickly would show its previous text
                val note = saveMutex.withLock { repository.getDecryptedNoteById(noteId) }
                if (note != null) {
                    _noteTitle.value = note.title
                    linkedTitle = note.title
                    _noteContent.value = note.content
                    _noteFolder.value = note.folder
                    _noteTags.value = note.tags
                    _noteIsPinned.value = note.isPinned
                }
                repository.getAttachmentsForNoteFlow(noteId).collect { list ->
                    _noteAttachments.value = list
                }
            }
        }
    }

    fun ensureNoteIdForCanvas(onReady: (String) -> Unit) {
        val existingId = _editingNoteId.value
        if (existingId != null) {
            viewModelScope.launch {
                if (hasUnsavedChanges || (_noteTitle.value.isNotBlank() || _noteContent.value.isNotBlank())) {
                    saveCurrentNote()
                }
                onReady(existingId)
            }
        }
    }

    fun refreshCurrentNoteCanvasFlag(noteId: String? = _editingNoteId.value) {
        _currentNoteHasCanvas.value = noteId != null && canvasStorageManager.hasCanvas(noteId)
    }

    fun updateNoteTitle(title: String) {
        if (_noteTitle.value != title) {
            hasUnsavedChanges = true
            _noteTitle.value = title
        }
    }

    fun updateNoteContent(content: String) {
        if (_noteContent.value != content) {
            hasUnsavedChanges = true
            _noteContent.value = content
        }
    }

    fun updateNoteFolder(folder: String) {
        if (_noteFolder.value != folder) {
            hasUnsavedChanges = true
            _noteFolder.value = folder
        }
    }

    fun addTag(tag: String) {
        val clean = tag.trim().removePrefix("#")
        if (clean.isNotBlank() && !_noteTags.value.contains(clean)) {
            hasUnsavedChanges = true
            _noteTags.value = _noteTags.value + clean
        }
    }

    fun removeTag(tag: String) {
        hasUnsavedChanges = true
        _noteTags.value = _noteTags.value.filter { it != tag }
    }

    fun togglePinned() {
        hasUnsavedChanges = true
        _noteIsPinned.value = !_noteIsPinned.value
    }

    fun togglePreviewMode() {
        _isPreviewMode.value = !_isPreviewMode.value
    }

    fun saveCurrentNote() {
        if (!_isUnlocked.value || isDeletingNote || !hasUnsavedChanges) return
        val title = _noteTitle.value.trim()
        val content = _noteContent.value
        // If both title and content are blank, don't persist an empty note
        if (title.isBlank() && content.isBlank()) return
        val finalTitle = title.ifBlank { localizedContext().getString(R.string.default_untitled_note) }

        val currentId = _editingNoteId.value
        val currentFolder = _noteFolder.value
        val currentTags = _noteTags.value
        val isPinned = _noteIsPinned.value

        val session = editSession
        val revision = editRevision

        viewModelScope.launch {
            saveMutex.withLock {
                // An earlier save in the queue already wrote this revision
                if (session == editSession && revision <= savedRevision) return@withLock
                _isSaving.value = true
                try {
                    val savedId = repository.saveNote(
                        id = currentId,
                        title = finalTitle,
                        content = content,
                        folder = currentFolder,
                        tags = currentTags,
                        isPinned = isPinned
                    )
                    if (session == editSession && !isDeletingNote) {
                        savedRevision = maxOf(savedRevision, revision)
                        if (currentId == null) _editingNoteId.value = savedId
                        _lastSavedTime.value = System.currentTimeMillis()
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // The revision stays unsaved, so the next save tries again
                    e.printStackTrace()
                } finally {
                    _isSaving.value = false
                }
            }
            refreshVaultStats()
        }
    }

    fun setVaultStorageLocation(type: String, customPath: String? = null) {
        viewModelScope.launch {
            _isSaving.value = true
            val moved = saveMutex.withLock {
                fileManager.changeVaultLocation(type, customPath)
            }
            _isSaving.value = false
            _vaultStoragePath.value = fileManager.getVaultStoragePath()
            _vaultStorageType.value = fileManager.getVaultLocationType()
            refreshVaultStats()
            refreshPdfList()
            _statusMessage.value = if (moved) {
                localizedContext().getString(R.string.status_folder_updated, _vaultStoragePath.value)
            } else {
                localizedContext().getString(R.string.status_folder_move_error)
            }
        }
    }

    fun deleteLegacyMarkdown() {
        dismissLegacyMarkdownPrompt()
        viewModelScope.launch {
            _isSaving.value = true
            val allDeleted = saveMutex.withLock { repository.deleteLegacyMarkdown() }
            _isSaving.value = false
            _hasLegacyMarkdown.value = !allDeleted
            val message = localizedContext().getString(
                if (allDeleted) R.string.legacy_md_deleted else R.string.legacy_md_some_left
            )
            // The prompt can be answered on any screen, and only Settings shows the status message
            android.widget.Toast.makeText(getApplication(), message, android.widget.Toast.LENGTH_LONG).show()
        }
    }

    fun dismissLegacyMarkdownPrompt() {
        appPrefs.edit().putBoolean("legacy_md_prompt_seen", true).apply()
        _showLegacyMarkdownPrompt.value = false
    }

    fun deleteCurrentNote() {
        isDeletingNote = true
        hasUnsavedChanges = false
        loadNoteJob?.cancel()
        val id = _editingNoteId.value
        _editingNoteId.value = null
        _noteTitle.value = ""
        _noteContent.value = ""
        _currentScreen.value = Screen.VaultList
        if (id != null) {
            viewModelScope.launch {
                // After any save in progress, which would otherwise bring the note back
                saveMutex.withLock { repository.deleteNote(id) }
                refreshVaultStats()
                _statusMessage.value = localizedContext().getString(R.string.status_note_deleted)
                isDeletingNote = false
            }
        } else {
            isDeletingNote = false
        }
    }

    fun deleteNote(noteId: String) {
        loadNoteJob?.cancel()
        if (_editingNoteId.value == noteId) {
            isDeletingNote = true
            hasUnsavedChanges = false
            _editingNoteId.value = null
            _noteTitle.value = ""
            _noteContent.value = ""
            _currentScreen.value = Screen.VaultList
        }
        viewModelScope.launch {
            saveMutex.withLock { repository.deleteNote(noteId) }
            refreshVaultStats()
            _statusMessage.value = localizedContext().getString(R.string.status_note_deleted)
            isDeletingNote = false
        }
    }

    fun toggleChecklistLine(lineIndex: Int, isChecked: Boolean) {
        val lines = _noteContent.value.lines().toMutableList()
        if (lineIndex in lines.indices) {
            val line = lines[lineIndex]
            val newLine = if (isChecked) {
                line.replaceFirst("- [ ] ", "- [x] ")
                    .replaceFirst("* [ ] ", "* [x] ")
            } else {
                line.replaceFirst("- [x] ", "- [ ] ")
                    .replaceFirst("- [X] ", "- [ ] ")
                    .replaceFirst("* [x] ", "* [ ] ")
            }
            lines[lineIndex] = newLine
            _noteContent.value = lines.joinToString("\n")
            hasUnsavedChanges = true
            saveCurrentNote()
        }
    }

    // Trash Actions
    fun restoreNote(noteId: String) {
        viewModelScope.launch {
            repository.restoreNoteFromTrash(noteId)
            refreshVaultStats()
            _statusMessage.value = localizedContext().getString(R.string.trash_restored_ok)
        }
    }

    fun permanentlyDeleteNote(noteId: String) {
        viewModelScope.launch {
            repository.permanentlyDeleteNote(noteId)
            canvasStorageManager.deleteCanvas(noteId)
            refreshVaultStats()
            _statusMessage.value = localizedContext().getString(R.string.trash_deleted_permanently_ok)
        }
    }

    fun restorePdf(pdfId: String) {
        viewModelScope.launch {
            pdfStorageManager.restorePdf(pdfId)
            refreshPdfList()
            _statusMessage.value = localizedContext().getString(R.string.trash_restored_ok)
        }
    }

    fun permanentlyDeletePdf(pdfId: String) {
        viewModelScope.launch {
            pdfStorageManager.permanentlyDeletePdf(pdfId)
            refreshPdfList()
            _statusMessage.value = localizedContext().getString(R.string.trash_deleted_permanently_ok)
        }
    }

    fun emptyTrash() {
        viewModelScope.launch {
            repository.emptyNotesTrash()
            pdfStorageManager.emptyPdfTrash()
            refreshPdfList()
            refreshVaultStats()
            _statusMessage.value = localizedContext().getString(R.string.trash_emptied_ok)
        }
    }

    // Attachments
    fun addAttachmentFromUri(
        uri: Uri,
        fileName: String,
        onAdded: ((NoteAttachment) -> Unit)? = null
    ) {
        viewModelScope.launch {
            val noteId = _editingNoteId.value ?: run {
                val newId = repository.saveNote(
                    id = null,
                    title = _noteTitle.value.ifBlank { localizedContext().getString(R.string.default_note_with_attachment) },
                    content = _noteContent.value,
                    folder = _noteFolder.value,
                    tags = _noteTags.value
                )
                _editingNoteId.value = newId
                newId
            }
            val attachment = repository.addAttachment(noteId, uri, fileName)
            if (attachment != null) {
                _noteAttachments.value = _noteAttachments.value + attachment
                refreshVaultStats()
                onAdded?.invoke(attachment)
            }
        }
    }

    suspend fun loadDecryptedAttachmentBytes(attachmentId: String): ByteArray? {
        return repository.getDecryptedAttachmentBytesById(attachmentId)
    }

    fun loadDecryptedAttachmentBytesSync(attachment: NoteAttachment): ByteArray? {
        return repository.getDecryptedAttachmentBytes(attachment)
    }

    fun addAttachmentFromBytes(bytes: ByteArray, fileName: String, mimeType: String) {
        viewModelScope.launch {
            val noteId = _editingNoteId.value ?: run {
                val newId = repository.saveNote(
                    id = null,
                    title = _noteTitle.value.ifBlank { localizedContext().getString(R.string.default_note_with_attachment) },
                    content = _noteContent.value,
                    folder = _noteFolder.value,
                    tags = _noteTags.value
                )
                _editingNoteId.value = newId
                newId
            }
            val attachment = repository.addAttachmentFromBytes(noteId, bytes, fileName, mimeType)
            if (attachment != null) {
                _noteAttachments.value = _noteAttachments.value + attachment
                refreshVaultStats()
            }
        }
    }

    fun deleteAttachment(id: String) {
        viewModelScope.launch {
            repository.deleteAttachment(id)
            _noteAttachments.value = _noteAttachments.value.filter { it.id != id }
            refreshVaultStats()
        }
    }

    // Markdown Export & Sharing
    fun exportCurrentNoteAsMarkdown(context: Context) {
        viewModelScope.launch {
            val locCtx = localizedContext()
            val currentNote = Note(
                id = _editingNoteId.value ?: "temp",
                title = _noteTitle.value.ifBlank { locCtx.getString(R.string.default_note_title) },
                content = _noteContent.value,
                folder = _noteFolder.value,
                tags = _noteTags.value,
                isPinned = _noteIsPinned.value
            )
            val exportedFile = repository.exportNoteToMarkdownFile(currentNote)
            shareFile(context, exportedFile, "text/markdown", locCtx.getString(R.string.share_export_markdown))
        }
    }

    /** Writes one note, or all of them, as plain .md files in the LogitNotes folder. */
    fun exportFolderName(): String = fileManager.exportFolderName()

    fun hasOwnExportFolder(): Boolean = fileManager.hasOwnExportFolder()

    /** Chooses the folder for the .md files. Null goes back to the usual one. */
    fun setExportFolder(uri: Uri?): Boolean {
        val changed = fileManager.setExportFolder(uri)
        if (!changed) {
            val message = localizedContext().getString(R.string.export_dir_lost)
            android.widget.Toast.makeText(getApplication(), message, android.widget.Toast.LENGTH_LONG).show()
        }
        return changed
    }

    fun exportToFolder(onlyCurrentNote: Boolean) {
        viewModelScope.launch {
            val locCtx = localizedContext()
            _isExporting.value = true
            val message = try {
                saveCurrentNote()
                // After the pending saves, so the files have the last changes
                val notes = saveMutex.withLock { repository.getActiveNotes() }
                    .filter { !onlyCurrentNote || it.id == _editingNoteId.value }
                val folder = repository.exportNotes(notes)
                locCtx.getString(R.string.export_folder_done, notes.size, folder)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                e.printStackTrace()
                locCtx.getString(R.string.status_export_error, e.message ?: "")
            } finally {
                _isExporting.value = false
            }
            android.widget.Toast.makeText(getApplication(), message, android.widget.Toast.LENGTH_LONG).show()
        }
    }

    fun exportFullVaultZip(context: Context) {
        viewModelScope.launch {
            val locCtx = localizedContext()
            _isExporting.value = true
            _statusMessage.value = locCtx.getString(R.string.status_generating_zip)
            try {
                val zipFile = repository.exportVaultToZip()
                _statusMessage.value = locCtx.getString(R.string.status_vault_exported)
                shareFile(context, zipFile, "application/zip", locCtx.getString(R.string.share_export_vault_zip))
            } catch (e: Exception) {
                _statusMessage.value = locCtx.getString(R.string.status_export_error, e.message ?: "")
            } finally {
                _isExporting.value = false
            }
        }
    }

    fun importMarkdownFile(rawMarkdown: String) {
        viewModelScope.launch {
            val locCtx = localizedContext()
            try {
                repository.importMarkdownNote(rawMarkdown, defaultFolder = locCtx.getString(R.string.folder_imported))
                refreshVaultStats()
                _statusMessage.value = locCtx.getString(R.string.status_note_imported)
            } catch (e: Exception) {
                _statusMessage.value = locCtx.getString(R.string.status_import_error, e.message ?: "")
            }
        }
    }

    private fun shareFile(context: Context, file: File, mimeType: String, title: String) {
        try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, title)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(intent, title).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        } catch (e: Exception) {
            e.printStackTrace()
            _statusMessage.value = localizedContext().getString(R.string.status_share_error, e.message ?: "")
        }
    }

    fun exportCurrentNoteAsPdf(
        context: Context,
        saveToDevice: Boolean = false,
        onReadyToSave: ((File, String) -> Unit)? = null
    ) {
        viewModelScope.launch {
            val locCtx = localizedContext()
            _isExporting.value = true
            try {
                val currentNote = Note(
                    id = _editingNoteId.value ?: "temp",
                    title = _noteTitle.value.ifBlank { locCtx.getString(R.string.default_note_title) },
                    content = _noteContent.value,
                    folder = _noteFolder.value,
                    tags = _noteTags.value,
                    isPinned = _noteIsPinned.value
                )
                val exportedFile = notePdfExporter.exportNoteToPdf(
                    note = currentNote,
                    attachments = _noteAttachments.value,
                    loadAttachmentBytes = { attId -> repository.getDecryptedAttachmentBytesById(attId) }
                )
                if (exportedFile != null) {
                    if (saveToDevice && onReadyToSave != null) {
                        _pendingPdfSaveFile.value = exportedFile
                        onReadyToSave(exportedFile, exportedFile.name)
                    } else {
                        shareFile(context, exportedFile, "application/pdf", locCtx.getString(R.string.pdf_export_share))
                    }
                } else {
                    _statusMessage.value = locCtx.getString(R.string.pdf_export_error)
                }
            } finally {
                _isExporting.value = false
            }
        }
    }

    fun writePendingPdfToUri(context: Context, destinationUri: Uri) {
        val srcFile = _pendingPdfSaveFile.value ?: return
        viewModelScope.launch {
            val locCtx = localizedContext()
            val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                try {
                    context.contentResolver.openOutputStream(destinationUri)?.use { out ->
                        srcFile.inputStream().use { inp -> inp.copyTo(out) }
                    }
                    true
                } catch (e: Exception) {
                    e.printStackTrace()
                    false
                }
            }
            _pendingPdfSaveFile.value = null
            _statusMessage.value = if (ok) {
                locCtx.getString(R.string.pdf_saved_to_device_ok)
            } else {
                locCtx.getString(R.string.pdf_export_error)
            }
        }
    }

    fun clearPendingPdfSave() {
        _pendingPdfSaveFile.value = null
    }

    // PDF Document Operations
    fun refreshPdfList() {
        viewModelScope.launch {
            _pdfDocuments.value = pdfStorageManager.loadActivePdfList()
            _trashedPdfDocuments.value = pdfStorageManager.loadTrashedPdfList()
        }
    }

    fun importPdfAndOpen(uri: Uri) {
        if (!_isUnlocked.value) {
            // The vault locked itself while the file picker was open
            pdfToImport = uri
            return
        }
        viewModelScope.launch {
            val targetFolder = _selectedFolder.value ?: "General"
            val imported = pdfStorageManager.importPdf(uri, targetFolder)
            if (imported != null) {
                refreshPdfList()
                _currentScreen.value = Screen.PdfAnnotator(imported.id)
                _statusMessage.value = localizedContext().getString(R.string.pdf_imported_ok)
            } else {
                showPdfImportError()
            }
        }
    }

    fun importScannedPdfAndOpen(pdfBytes: ByteArray, title: String) {
        viewModelScope.launch {
            val targetFolder = _selectedFolder.value ?: "General"
            val imported = pdfStorageManager.importPdfBytes(pdfBytes, title, targetFolder)
            if (imported != null) {
                refreshPdfList()
                _currentScreen.value = Screen.PdfAnnotator(imported.id)
                _statusMessage.value = localizedContext().getString(R.string.scanner_saved_ok)
            } else {
                showPdfImportError()
            }
        }
    }

    private fun showPdfImportError() {
        val message = localizedContext().getString(R.string.pdf_import_error)
        _statusMessage.value = message
        // Only the settings show the status message
        android.widget.Toast.makeText(getApplication(), message, android.widget.Toast.LENGTH_LONG).show()
    }

    suspend fun getDecryptedPdfFile(pdfId: String): File? {
        return pdfStorageManager.getDecryptedTempPdf(pdfId)
    }

    suspend fun loadPdfAnnotations(pdfId: String): Map<Int, List<PdfStroke>> {
        return pdfStorageManager.loadAnnotations(pdfId)
    }

    fun savePdfAnnotations(pdfId: String, annotations: Map<Int, List<PdfStroke>>) {
        viewModelScope.launch {
            pdfStorageManager.saveAnnotations(pdfId, annotations)
            refreshPdfList()
        }
    }

    fun renamePdf(pdfId: String, newTitle: String) {
        viewModelScope.launch {
            pdfStorageManager.renamePdf(pdfId, newTitle)
            refreshPdfList()
        }
    }

    fun deletePdf(pdfId: String) {
        viewModelScope.launch {
            pdfStorageManager.movePdfToTrash(pdfId)
            refreshPdfList()
            _statusMessage.value = localizedContext().getString(R.string.trash_moved_ok)
        }
    }

    fun exportAnnotatedPdf(
        context: Context,
        pdfItem: PdfDocumentItem,
        annotations: Map<Int, List<PdfStroke>>,
        saveToDevice: Boolean = false,
        onReadyToSave: ((File, String) -> Unit)? = null
    ) {
        viewModelScope.launch {
            val locCtx = localizedContext()
            _isExporting.value = true
            try {
                val exportedFile = pdfStorageManager.exportAnnotatedPdf(pdfItem, annotations)
                if (exportedFile != null) {
                    if (saveToDevice && onReadyToSave != null) {
                        _pendingPdfSaveFile.value = exportedFile
                        onReadyToSave(exportedFile, exportedFile.name)
                    } else {
                        shareFile(context, exportedFile, "application/pdf", locCtx.getString(R.string.pdf_export_share))
                    }
                } else {
                    _statusMessage.value = locCtx.getString(R.string.pdf_export_error)
                }
            } finally {
                _isExporting.value = false
            }
        }
    }

    // Infinite Canvas Operations
    suspend fun loadNoteCanvas(noteId: String): NoteCanvasData {
        return canvasStorageManager.loadCanvas(noteId)
    }

    fun saveNoteCanvas(data: NoteCanvasData) {
        viewModelScope.launch {
            canvasStorageManager.saveCanvas(data)
            refreshCurrentNoteCanvasFlag(data.noteId)
        }
    }

    fun exportCanvas(context: Context, data: NoteCanvasData, title: String, asPdf: Boolean) {
        viewModelScope.launch {
            val locCtx = localizedContext()
            _isExporting.value = true
            try {
                val outFile = if (asPdf) {
                    canvasStorageManager.exportCanvasAsPdf(data, title)
                } else {
                    canvasStorageManager.exportCanvasAsPng(data, title)
                }
                if (outFile != null) {
                    val mime = if (asPdf) "application/pdf" else "image/png"
                    shareFile(context, outFile, mime, locCtx.getString(R.string.canvas_export_share))
                } else {
                    _statusMessage.value = locCtx.getString(R.string.canvas_export_empty)
                }
            } finally {
                _isExporting.value = false
            }
        }
    }

    fun setBiometricSetting(enabled: Boolean) {
        cryptoManager.setBiometricEnabled(enabled)
    }

    fun refreshVaultStats() {
        viewModelScope.launch {
            _vaultStats.value = repository.getVaultStats()
        }
    }
}
