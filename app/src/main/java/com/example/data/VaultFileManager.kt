package com.example.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import androidx.documentfile.provider.DocumentFile
import com.example.R
import com.example.model.Note
import com.example.model.NoteAttachment
import com.example.security.CryptoManager
import com.example.ui.LocaleHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class VaultFileManager(
    private val context: Context,
    private val cryptoManager: CryptoManager
) {
    private val prefs = context.getSharedPreferences("vault_storage_prefs", Context.MODE_PRIVATE)

    /**
     * Serializes every write to the encrypted storage (attachments, PDFs, canvases) and the
     * relocation of the vault. Not reentrant.
     */
    val storageMutex = Mutex()

    companion object {
        // Versions up to 3.5.1 also wrote every note as a plain .md file and kept its path here
        private const val MD_PATH_PREFIX = "note_md_path_"
        private const val LEGACY_MD_ROOT = "legacy_md_root"
        private const val EXPORTED_ID = "id: "
        private const val EXPORT_TREE = "export_tree_uri"
        private const val FOLDER_ACCESS =
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        private val PRIVATE_DIRS = listOf(".attachments", ".pdfs", ".canvases", ".encrypted")

        /** The id of the note in an exported .md, or null if the export did not write it. */
        fun exportedNoteId(lines: Sequence<String>): String? {
            val start = lines.take(2).toList()
            return start.getOrNull(1)?.takeIf { start[0] == "---" && it.startsWith(EXPORTED_ID) }?.removePrefix(EXPORTED_ID)
        }

        /** Replaces [file] in one step, so readers never see it empty or half written. */
        fun writeAtomically(file: File, bytes: ByteArray) {
            val tmp = File(file.parentFile, "${file.name}.tmp")
            try {
                FileOutputStream(tmp).use { out ->
                    out.write(bytes)
                    out.fd.sync()
                }
                if (!tmp.renameTo(file)) throw IOException("Could not replace ${file.name}")
            } finally {
                tmp.delete()
            }
        }
    }

    private fun localizedContext(): Context = LocaleHelper.applySavedLocale(context)

    fun getVaultLocationType(): String {
        val type = prefs.getString("vault_storage_type", "DOCUMENTS") ?: "DOCUMENTS"
        // The folder picker only held the .md files. The encrypted data was always in vaultDir.
        if (type != "SAF_TREE") return type
        val documents = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
        return if (vaultDir.startsWith(documents)) "DOCUMENTS" else "SANDBOX"
    }

    private fun getLegacyTreeUri(): Uri? =
        prefs.getString("vault_tree_uri", null)?.let(Uri::parse)

    fun getVaultStoragePath(): String = vaultDir.absolutePath

    fun getVaultLocationDescription(): String {
        val locCtx = localizedContext()
        val path = getVaultStoragePath()
        return when (getVaultLocationType()) {
            "DOCUMENTS" -> locCtx.getString(R.string.storage_desc_documents, path)
            "DOWNLOADS" -> locCtx.getString(R.string.storage_desc_downloads, path)
            "CUSTOM" -> locCtx.getString(R.string.storage_desc_custom, path)
            else -> locCtx.getString(R.string.storage_desc_sandbox, path)
        }
    }

    private fun resolveLocationPath(type: String, customPath: String?): String {
        return when (type) {
            "DOCUMENTS" -> {
                val base = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), "LogitNotes")
                val dir = try {
                    if (base.exists() || base.mkdirs()) base else (context.getExternalFilesDir("Documents/LogitNotes") ?: File(context.filesDir, "LogitNotes"))
                } catch (e: Exception) {
                    context.getExternalFilesDir("Documents/LogitNotes") ?: File(context.filesDir, "LogitNotes")
                }
                dir.apply { if (!exists()) mkdirs() }.absolutePath
            }
            "DOWNLOADS" -> {
                val base = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "LogitNotes")
                val dir = try {
                    if (base.exists() || base.mkdirs()) base else (context.getExternalFilesDir("Download/LogitNotes") ?: File(context.filesDir, "LogitNotes"))
                } catch (e: Exception) {
                    context.getExternalFilesDir("Download/LogitNotes") ?: File(context.filesDir, "LogitNotes")
                }
                dir.apply { if (!exists()) mkdirs() }.absolutePath
            }
            "CUSTOM" -> {
                val path = customPath?.trim()?.ifBlank { null }
                    ?: (context.getExternalFilesDir("LogitNotes") ?: File(context.filesDir, "LogitNotes")).absolutePath
                val dir = File(path).apply {
                    try { if (!exists()) mkdirs() } catch (_: Exception) {}
                }
                dir.absolutePath
            }
            else -> {
                // "SANDBOX"
                val dir = File(context.filesDir, "LogitNotes").apply { if (!exists()) mkdirs() }
                dir.absolutePath
            }
        }
    }

    /** Sets the location of a vault that has no data yet. */
    fun setVaultLocation(type: String, customPath: String? = null) {
        saveLocation(type, resolveLocationPath(type, customPath))
    }

    private fun saveLocation(type: String, path: String): Boolean {
        return prefs.edit()
            .putString("vault_storage_type", type)
            .putString("vault_storage_path", path)
            .commit()
    }

    /**
     * Moves an existing vault. The encrypted files are copied and checked first, and the originals
     * are only deleted once the new location is saved.
     *
     * @return false if the move failed, in which case the previous location is still in use.
     */
    suspend fun changeVaultLocation(type: String, customPath: String? = null): Boolean =
        storageMutex.withLock {
            withContext(Dispatchers.IO) {
                val copies = mutableListOf<Pair<File, File>>()
                try {
                    val oldRoot = vaultDir
                    val targetPath = resolveLocationPath(type, customPath)
                    copyPrivateData(oldRoot, File(targetPath), copies)
                    // The old .md files are not moved, so remember where they are
                    if (hasLegacyMarkdown() && !prefs.contains(LEGACY_MD_ROOT)) {
                        prefs.edit().putString(LEGACY_MD_ROOT, oldRoot.absolutePath).apply()
                    }
                    if (!saveLocation(type, targetPath)) throw IOException("Could not save location")
                    copies.forEach { (source, _) -> source.delete() }
                    true
                } catch (e: Exception) {
                    e.printStackTrace()
                    copies.forEach { (_, copy) -> copy.delete() }
                    false
                }
            }
        }

    /**
     * The folder with the PDFs of a vault in [root].
     *
     * After reinstalling the app, Android does not let it read or replace the files that the
     * previous installation left in a shared folder, and no PDF could be saved there. The PDFs
     * then go to internal storage.
     */
    fun pdfsDirFor(root: File): File {
        val preferred = File(root, ".pdfs")
        val internal = File(context.filesDir, "LogitNotes/.pdfs")
        return try {
            if (!preferred.exists()) preferred.mkdirs()
            val index = File(preferred, "index.enc")
            val isUsable = when {
                !preferred.canWrite() -> false
                index.exists() -> FileInputStream(index).use { true }
                File(internal, "index.enc").exists() -> false
                // Android can also hide a file that belongs to the previous installation
                else -> index.createNewFile() && index.delete()
            }
            if (isUsable) preferred else internal
        } catch (_: IOException) {
            internal
        } catch (_: SecurityException) {
            internal
        }
    }

    private fun copyPrivateData(oldRoot: File, newRoot: File, copies: MutableList<Pair<File, File>>) {
        for (name in PRIVATE_DIRS) {
            val preferred = File(oldRoot, name)
            // PDFs and canvases live in internal storage when the vault folder is not writable
            val sourceDir = if (name == ".pdfs") {
                pdfsDirFor(oldRoot)
            } else if (preferred.exists() && preferred.canWrite()) {
                preferred
            } else {
                File(context.filesDir, "LogitNotes/$name")
            }
            val targetDir = File(newRoot, name)
            if (!sourceDir.exists() || sourceDir.canonicalPath == targetDir.canonicalPath) continue

            val sources = sourceDir.listFiles() ?: throw IOException("Could not list $name")
            if (sources.isEmpty()) continue
            if (!targetDir.exists() && !targetDir.mkdirs()) throw IOException("Could not create $name")

            for (source in sources) {
                if (!source.isFile || source.name.endsWith(".tmp")) continue
                val target = File(targetDir, source.name)
                if (target.exists()) {
                    // Left behind by an older version that did not move files: keep it, never overwrite
                    val aside = File(targetDir, "${source.name}.old-${System.currentTimeMillis()}")
                    if (!target.renameTo(aside)) throw IOException("Could not keep ${source.name}")
                }
                copies.add(source to target)
                source.copyTo(target)
                if (target.length() != source.length()) throw IOException("Incomplete copy of ${source.name}")
            }
        }
    }

    val vaultDir: File
        get() {
            val defaultPath = try {
                val docDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), "LogitNotes")
                if (docDir.exists() || docDir.mkdirs()) docDir.absolutePath else (context.getExternalFilesDir("Documents/LogitNotes") ?: File(context.filesDir, "LogitNotes")).absolutePath
            } catch (e: Exception) {
                File(context.filesDir, "LogitNotes").absolutePath
            }

            val savedPath = prefs.getString("vault_storage_path", defaultPath) ?: defaultPath
            val dir = File(savedPath)
            try {
                if (!dir.exists()) dir.mkdirs()
            } catch (e: Exception) {
                val fallback = File(context.filesDir, "LogitNotes").apply { if (!exists()) mkdirs() }
                return fallback
            }
            return dir
        }

    private val attachmentsDir: File
        get() = File(vaultDir, ".attachments").apply {
            if (!exists()) mkdirs()
        }

    private val exportDir: File
        get() = File(context.cacheDir, "exports").apply {
            if (!exists()) mkdirs()
        }

    /**
     * Deletes the encrypted files of the vault. The .md files are left alone, also the ones of
     * versions up to 3.5.1: without the password they can be the only readable copy.
     */
    suspend fun eraseVaultFiles() = storageMutex.withLock {
        withContext(Dispatchers.IO) {
            for (root in setOf(vaultDir, File(context.filesDir, "LogitNotes"))) {
                for (name in PRIVATE_DIRS) {
                    File(root, name).listFiles().orEmpty().filter { it.isFile }.forEach {
                        // Android does not let the app read or delete what a previous installation left here
                        if (!it.delete() && it.canRead()) throw IOException("Could not delete ${it.name}")
                    }
                }
            }
            exportDir.listFiles()?.forEach { it.delete() }
            val paths = prefs.edit()
            legacyMarkdownIds().forEach { paths.remove(MD_PATH_PREFIX + it) }
            paths.apply()
            forgetLegacyLocation()
        }
    }

    private fun legacyMarkdownPaths(): Map<String, String> =
        prefs.all.filterKeys { it.startsWith(MD_PATH_PREFIX) }
            .mapNotNull { (key, value) -> (value as? String)?.let { key.removePrefix(MD_PATH_PREFIX) to it } }
            .toMap()

    /** True while there are plain .md files written by versions up to 3.5.1. */
    fun hasLegacyMarkdown(): Boolean = legacyMarkdownPaths().isNotEmpty()

    fun legacyMarkdownIds(): Set<String> = legacyMarkdownPaths().keys

    /**
     * Deletes the plain .md file of this note, in the vault folder and in the one chosen with the
     * folder picker. Its path is only forgotten once no copy is left.
     *
     * @return false if a copy could not be deleted.
     */
    fun deleteLegacyMarkdown(id: String): Boolean {
        val paths = legacyMarkdownPaths()
        val relativePath = paths[id] ?: return true
        // Old versions could give two notes the same file. The last one deletes it.
        val isShared = paths.any { (other, path) -> other != id && path.equals(relativePath, ignoreCase = true) }
        val deleted = isShared || try {
            val root = prefs.getString(LEGACY_MD_ROOT, null)?.let(::File) ?: vaultDir
            val file = File(root, relativePath)
            // An export the user asked for can now be in the same place
            val localDeleted = exportedId(file) != null || file.delete() || !file.exists()
            // Only succeeds when the folder is empty
            if (localDeleted) file.parentFile?.takeIf { it != root }?.delete()
            localDeleted && deleteFromLegacyTree(relativePath)
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
        if (deleted) {
            prefs.edit().remove(MD_PATH_PREFIX + id).apply()
            if (!hasLegacyMarkdown()) forgetLegacyLocation()
        }
        return deleted
    }

    private fun deleteFromLegacyTree(relativePath: String): Boolean {
        val root = DocumentFile.fromTreeUri(context, getLegacyTreeUri() ?: return true)
        if (root == null || !root.canWrite()) return false
        var doc: DocumentFile = root
        for (segment in relativePath.split('/', '\\')) {
            doc = doc.findFile(segment) ?: return true
        }
        // An export the user asked for can now be in the same place
        return !doc.isFile || TreeExport(context.contentResolver, doc.uri).noteId(doc.uri) != null || doc.delete()
    }

    private fun forgetLegacyLocation() {
        getLegacyTreeUri()?.takeIf { it != exportTree() }?.let(::releaseFolder)
        prefs.edit().remove("vault_tree_uri").remove("vault_friendly_path").remove(LEGACY_MD_ROOT).apply()
    }

    private fun releaseFolder(uri: Uri) {
        try {
            context.contentResolver.releasePersistableUriPermission(uri, FOLDER_ACCESS)
        } catch (_: SecurityException) {}
    }

    private fun exportTree(): Uri? = prefs.getString(EXPORT_TREE, null)?.let(Uri::parse)

    fun hasOwnExportFolder(): Boolean = exportTree() != null

    /** Where the .md files are exported, as the user would look for it. */
    fun exportFolderName(): String = exportTree()?.let { TreeExport(context.contentResolver, it).name }
        ?: visibleRoot().path.removePrefix(Environment.getExternalStorageDirectory().path + "/")

    /**
     * Uses a folder of the folder picker for the .md files, or the usual one if it is null.
     *
     * @return false if Android does not let the app keep the folder.
     */
    fun setExportFolder(uri: Uri?): Boolean {
        val previous = exportTree()
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(uri, FOLDER_ACCESS)
            } catch (e: SecurityException) {
                e.printStackTrace()
                return false
            }
        }
        prefs.edit().putString(EXPORT_TREE, uri?.toString()).apply()
        previous?.takeIf { it != uri && it != getLegacyTreeUri() }?.let(::releaseFolder)
        return true
    }

    /**
     * Exports the notes to the folder the user chose, or to the usual one.
     *
     * @return the name of the folder.
     */
    fun exportNotes(notes: List<Note>): String {
        val tree = exportTree()
        if (tree == null) {
            exportNotesToFolder(notes)
        } else {
            try {
                TreeExport(context.contentResolver, tree).write(notes.map {
                    TreeExport.Item(
                        it.id, sanitizeFileName(it.folder.ifBlank { "General" }), markdownName(it), noteAsMarkdown(it)
                    )
                })
            } catch (e: Exception) {
                // The folder was deleted, the SD card is out, or the permission was withdrawn
                throw IOException(localizedContext().getString(R.string.export_dir_lost), e)
            }
        }
        return exportFolderName()
    }

    /**
     * Saves an encrypted file representation of the note into the local vault folder for security
     */
    fun writeEncryptedNoteFile(id: String, folder: String, encryptedPayload: String) {
        try {
            val encDir = File(vaultDir, ".encrypted").apply { if (!exists()) mkdirs() }
            val noteFile = File(encDir, "$id.vault")
            writeAtomically(noteFile, encryptedPayload.toByteArray(Charsets.UTF_8))
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun deleteEncryptedNoteFile(id: String, folder: String) {
        try {
            val encDir = File(vaultDir, ".encrypted")
            val noteFile = File(encDir, "$id.vault")
            if (noteFile.exists()) {
                noteFile.delete()
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    /**
     * Saves an encrypted attachment into the local vault attachments folder
     */
    fun saveAttachment(attachmentId: String, inputUri: Uri, originalFileName: String): NoteAttachment? {
        return try {
            val inputStream = context.contentResolver.openInputStream(inputUri) ?: return null
            val rawBytes = inputStream.use { it.readBytes() }
            val encryptedBytes = cryptoManager.encryptBytes(rawBytes)

            val destFile = File(attachmentsDir, "$attachmentId.bin")
            writeAtomically(destFile, encryptedBytes)

            val mimeType = context.contentResolver.getType(inputUri) ?: "application/octet-stream"

            NoteAttachment(
                id = attachmentId,
                noteId = "",
                fileName = originalFileName,
                mimeType = mimeType,
                sizeBytes = rawBytes.size.toLong(),
                localRelativePath = ".attachments/$attachmentId.bin"
            )
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    /**
     * Saves byte array directly as encrypted attachment
     */
    fun saveAttachmentBytes(attachmentId: String, rawBytes: ByteArray, fileName: String, mimeType: String): NoteAttachment? {
        return try {
            val encryptedBytes = cryptoManager.encryptBytes(rawBytes)
            val destFile = File(attachmentsDir, "$attachmentId.bin")
            writeAtomically(destFile, encryptedBytes)

            NoteAttachment(
                id = attachmentId,
                noteId = "",
                fileName = fileName,
                mimeType = mimeType,
                sizeBytes = rawBytes.size.toLong(),
                localRelativePath = ".attachments/$attachmentId.bin"
            )
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    /**
     * Decrypts and reads an attachment into memory
     */
    fun getDecryptedAttachmentBytes(attachment: NoteAttachment): ByteArray? {
        return try {
            val file = File(vaultDir, attachment.localRelativePath)
            if (!file.exists()) return null
            val encryptedBytes = file.readBytes()
            cryptoManager.decryptBytes(encryptedBytes)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    fun parseMarkdownImport(rawMarkdown: String): Triple<String, String, List<String>> {
        var title = "Nota Importada"
        var content = rawMarkdown.trim()
        val tags = mutableListOf<String>()

        if (rawMarkdown.startsWith("---")) {
            val endIdx = rawMarkdown.indexOf("---", 3)
            if (endIdx != -1) {
                val frontmatter = rawMarkdown.substring(3, endIdx)
                content = rawMarkdown.substring(endIdx + 3).trim()

                for (line in frontmatter.lines()) {
                    val trimmed = line.trim()
                    if (trimmed.startsWith("title:")) {
                        title = trimmed.removePrefix("title:").trim().removeSurrounding("\"")
                    } else if (trimmed.startsWith("tags:")) {
                        val tagsLine = trimmed.removePrefix("tags:").trim()
                            .removeSurrounding("[", "]")
                        tags.addAll(tagsLine.split(",").map { it.trim().removeSurrounding("\"") }.filter { it.isNotBlank() })
                    }
                }
            }
        }

        if (title == "Nota Importada") {
            val firstLine = content.lines().firstOrNull { it.isNotBlank() }
            if (firstLine != null && firstLine.startsWith("# ")) {
                title = firstLine.removePrefix("# ").trim()
            }
        }

        return Triple(title, content, tags)
    }

    private fun noteAsMarkdown(note: Note): String {
        val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        fun quote(text: String) = "\"" + text.replace("\"", "\\\"") + "\""
        return buildString {
            appendLine("---")
            appendLine("$EXPORTED_ID${note.id}")
            appendLine("title: ${quote(note.title)}")
            appendLine("folder: ${quote(note.folder)}")
            appendLine("tags: [${note.tags.joinToString(", ") { quote(it) }}]")
            appendLine("created: ${quote(dateFormat.format(Date(note.createdAt)))}")
            appendLine("updated: ${quote(dateFormat.format(Date(note.updatedAt)))}")
            appendLine("---")
            appendLine()
            appendLine("# ${note.title}")
            appendLine()
            appendLine(note.content)
        }
    }

    private fun markdownName(note: Note): String =
        sanitizeFileName(note.title.ifBlank { "nota_${note.id.take(6)}" })

    /**
     * Exports a single note as a standard plaintext Markdown (.md) file with metadata
     */
    fun exportNoteAsMarkdownFile(note: Note): File =
        File(exportDir, "${markdownName(note)}.md").apply { writeText(noteAsMarkdown(note), Charsets.UTF_8) }

    /** The LogitNotes folder that other apps can open. The protected storage is not visible to them. */
    private fun visibleRoot(): File =
        if (getVaultLocationType() == "SANDBOX") File(resolveLocationPath("DOCUMENTS", null)) else vaultDir

    /**
     * Writes the notes as plain .md files in LogitNotes/<folder>/<title>.md, only when the user asks.
     * A note exported before is updated, and its file moves if the title or the folder changed.
     * Files that this export did not write are never replaced.
     *
     * @return the LogitNotes folder.
     */
    fun exportNotesToFolder(notes: List<Note>): File {
        val root = visibleRoot()
        val previous = root.walkTopDown().onEnter { it == root || !it.name.startsWith(".") }
            .filter { it.isFile && it.extension.equals("md", ignoreCase = true) }
            .mapNotNull { file -> exportedId(file)?.let { it to file } }
            .groupBy({ it.first }, { it.second })
        val written = mutableSetOf<String>()
        for (note in notes) {
            val dir = File(root, sanitizeFileName(note.folder.ifBlank { "General" }))
            if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Could not create ${dir.name}")
            val target = writeExport(dir, note, written)
            written += target.path.lowercase()
            for (old in previous[note.id].orEmpty()) {
                if (old.path.lowercase() in written) continue
                old.delete()
                // Only succeeds when the folder is empty
                old.parentFile?.takeIf { it != root }?.delete()
            }
        }
        return root
    }

    private fun writeExport(dir: File, note: Note, written: Set<String>): File {
        val name = markdownName(note)
        var error: IOException? = null
        for (number in 1..100) {
            val file = File(dir, if (number == 1) "$name.md" else "$name ($number).md")
            if (file.path.lowercase() in written || (file.exists() && exportedId(file) != note.id)) continue
            try {
                file.writeText(noteAsMarkdown(note), Charsets.UTF_8)
                return file
            } catch (e: IOException) {
                // Android hides the files of a previous installation, but their names are still taken
                error = e
            }
        }
        throw error ?: IOException("Could not write $name")
    }

    /** The id of the note in a file written by the export, or null for any other file. */
    private fun exportedId(file: File): String? = try {
        file.useLines(block = ::exportedNoteId)
    } catch (e: IOException) {
        null
    }

    /**
     * Exports the entire Vault as a ZIP bundle
     */
    fun exportEntireVaultAsZip(notes: List<Note>, attachments: List<NoteAttachment>): File {
        val zipFile = File(exportDir, "LogitNotes_Vault_${System.currentTimeMillis()}.zip")
        // A ZIP cannot hold the same name twice
        val used = mutableSetOf<String>()
        fun unique(dir: String, name: String, extension: String): String =
            generateSequence(1) { it + 1 }
                .map { "$dir$name${if (it == 1) "" else " ($it)"}$extension" }
                .first { used.add(it.lowercase()) }

        ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
            for (note in notes) {
                val folderPrefix = if (note.folder.isNotBlank() && note.folder != "General") {
                    "${sanitizeFileName(note.folder)}/"
                } else ""
                val entryPath = unique(folderPrefix, markdownName(note), ".md")

                zos.putNextEntry(ZipEntry(entryPath))
                zos.write(noteAsMarkdown(note).toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }

            for (att in attachments) {
                val bytes = getDecryptedAttachmentBytes(att)
                if (bytes != null) {
                    val name = sanitizeFileName(att.fileName)
                    val extension = name.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" }
                    val entryPath = unique("attachments/", name.removeSuffix(extension), extension)
                    zos.putNextEntry(ZipEntry(entryPath))
                    zos.write(bytes)
                    zos.closeEntry()
                }
            }
        }

        return zipFile
    }

    fun calculateVaultSizeBytes(): Long {
        return getFolderSize(vaultDir)
    }

    private fun getFolderSize(dir: File): Long {
        var size = 0L
        dir.listFiles()?.forEach { file ->
            size += if (file.isDirectory) getFolderSize(file) else file.length()
        }
        return size
    }

    /** Keeps accents and spaces, and takes out what a file name cannot have. */
    fun sanitizeFileName(name: String): String =
        name.map { if (it.isISOControl() || it in "\\/:*?\"<>|") '_' else it }.joinToString("")
            // A name that starts with a dot is hidden, and could be one of PRIVATE_DIRS
            .trim().trimStart('.').take(60).trimEnd('.', ' ').ifBlank { "nota" }
}
