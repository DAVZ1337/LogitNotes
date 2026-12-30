package com.example.data

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.IOException

/**
 * Writes the .md files in a folder of the Android folder picker, with the same rules as
 * [VaultFileManager.exportNotesToFolder]: LogitNotes/<folder>/<title>.md, a note exported before is
 * updated or moved, and the files of others are never replaced.
 */
class TreeExport(private val resolver: ContentResolver, private val tree: Uri) {
    class Item(val id: String, val folder: String, val name: String, val text: String)

    private class Doc(val uri: Uri, val name: String, val isFolder: Boolean)

    private class Folder(val uri: Uri, val files: MutableMap<String, Doc>)

    private val treeId get() = DocumentsContract.getTreeDocumentId(tree)

    /** "primary:Notas/Casa" is shown as "Notas/Casa/LogitNotes". */
    val name: String
        get() {
            val path = treeId.substringAfter(':').trim('/')
            return if (isRoot(path.substringAfterLast('/'))) path else "$path/$ROOT".trimStart('/')
        }

    fun write(items: List<Item>) {
        val top = DocumentsContract.buildDocumentUriUsingTree(tree, treeId)
        val root = if (isRoot(treeId.substringAfter(':').substringAfterLast('/'))) {
            top
        } else {
            children(top).firstOrNull { it.isFolder && isRoot(it.name) }?.uri ?: create(top, Document.MIME_TYPE_DIR, ROOT)
        }

        // Every exported note that is already there, in any folder
        val folders = mutableMapOf<String, Folder>()
        val ids = mutableMapOf<Uri, String>()
        for (dir in children(root)) {
            if (!dir.isFolder || dir.name.startsWith(".")) continue
            val files = children(dir.uri)
            folders[dir.name.lowercase()] = Folder(dir.uri, files.associateBy { it.name.lowercase() }.toMutableMap())
            files.filter { !it.isFolder && it.name.endsWith(".md", ignoreCase = true) }
                .forEach { file -> noteId(file.uri)?.let { ids[file.uri] = it } }
        }
        val previous = ids.entries.groupBy({ it.value }, { it.key })
        val written = mutableSetOf<Uri>()
        val left = mutableSetOf<Folder>()

        for (item in items) {
            val folder = folders.getOrPut(item.folder.lowercase()) {
                Folder(create(root, Document.MIME_TYPE_DIR, item.folder), mutableMapOf())
            }
            val fileName = generateSequence(1) { it + 1 }
                .map { if (it == 1) "${item.name}.md" else "${item.name} ($it).md" }
                .first { name ->
                    val there = folder.files[name.lowercase()]
                    there == null || (there.uri !in written && ids[there.uri] == item.id)
                }
            // With a text type, some Android versions would add another extension
            val file = folder.files[fileName.lowercase()]?.uri
                ?: create(folder.uri, "application/octet-stream", fileName)
            folder.files[fileName.lowercase()] = Doc(file, fileName, false)
            written += file
            val out = resolver.openOutputStream(file, "wt") ?: throw IOException("Could not write $fileName")
            out.use { it.write(item.text.toByteArray(Charsets.UTF_8)) }

            for (old in previous[item.id].orEmpty()) {
                if (old in written) continue
                DocumentsContract.deleteDocument(resolver, old)
                val home = folders.values.first { dir -> dir.files.values.any { it.uri == old } }
                home.files.values.removeAll { it.uri == old }
                left += home
            }
        }
        // Deleting a folder here also deletes what is inside, so look again
        left.filter { it.files.isEmpty() && children(it.uri).isEmpty() }
            .forEach { DocumentsContract.deleteDocument(resolver, it.uri) }
    }

    /** The id of the note in a file written by the export, or null for any other file. */
    fun noteId(file: Uri): String? = try {
        resolver.openInputStream(file)?.bufferedReader()?.useLines(VaultFileManager::exportedNoteId)
    } catch (e: IOException) {
        null
    }

    private fun isRoot(name: String) = name.equals(ROOT, ignoreCase = true)

    private fun create(parent: Uri, type: String, name: String): Uri =
        DocumentsContract.createDocument(resolver, parent, type, name) ?: throw IOException("Could not create $name")

    private fun children(folder: Uri): List<Doc> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getDocumentId(folder))
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)
        return resolver.query(uri, columns, null, null, null)?.use { rows ->
            generateSequence { if (rows.moveToNext()) rows else null }.map {
                Doc(
                    DocumentsContract.buildDocumentUriUsingTree(tree, it.getString(0)),
                    it.getString(1),
                    it.getString(2) == Document.MIME_TYPE_DIR
                )
            }.toList()
        } ?: throw IOException("Could not read the folder")
    }

    private companion object {
        const val ROOT = "LogitNotes"
    }
}
