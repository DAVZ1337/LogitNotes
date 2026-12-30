package com.example

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsProvider
import androidx.test.core.app.ApplicationProvider
import com.example.data.VaultFileManager
import com.example.model.Note
import com.example.security.CryptoManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException

/** The files of a phone, as the Android folder picker gives them to the apps. */
class FakePhoneFiles : DocumentsProvider() {
    private fun file(id: String) = File(root, id.substringAfter(':'))
    private fun id(file: File) = "primary:" + file.relativeTo(root).invariantSeparatorsPath

    private fun rows(files: List<File>): Cursor {
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)
        return MatrixCursor(columns).apply {
            files.forEach {
                addRow(arrayOf(id(it), it.name, if (it.isDirectory) Document.MIME_TYPE_DIR else "text/markdown"))
            }
        }
    }

    override fun onCreate() = true
    override fun queryRoots(projection: Array<String>?): Cursor = MatrixCursor(emptyArray())
    override fun queryDocument(documentId: String, projection: Array<String>?) = rows(listOf(file(documentId)))
    override fun queryChildDocuments(parentDocumentId: String, projection: Array<String>?, sortOrder: String?) =
        rows(file(parentDocumentId).listFiles()?.toList() ?: throw java.io.FileNotFoundException())
    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor =
        ParcelFileDescriptor.open(file(documentId), ParcelFileDescriptor.parseMode(mode))
    override fun isChildDocument(parentDocumentId: String, documentId: String) = documentId.startsWith(parentDocumentId)
    override fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String {
        val new = File(file(parentDocumentId), displayName)
        check(if (mimeType == Document.MIME_TYPE_DIR) new.mkdir() else new.createNewFile())
        return id(new)
    }
    override fun deleteDocument(documentId: String) = check(file(documentId).deleteRecursively())

    companion object {
        lateinit var root: File
    }
}

/** Robolectric asks with the call of Android 7, which [DocumentsProvider] refuses. This one translates it. */
class PhoneFilesForRobolectric : ContentProvider() {
    private val files = FakePhoneFiles()

    override fun attachInfo(context: Context, info: ProviderInfo) {
        super.attachInfo(context, info)
        files.attachInfo(context, info)
    }
    override fun onCreate() = true
    override fun query(uri: Uri, columns: Array<String>?, where: String?, args: Array<String>?, order: String?) =
        files.query(uri, columns, null as Bundle?, null)
    override fun call(method: String, arg: String?, extras: Bundle?) = files.call(method, arg, extras)
    override fun openFile(uri: Uri, mode: String) = files.openFile(uri, mode)
    override fun getType(uri: Uri) = files.getType(uri)
    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun delete(uri: Uri, where: String?, args: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, where: String?, args: Array<String>?) = 0
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "es")
class TreeExportTest {
    @get:Rule
    val phone = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val crypto = CryptoManager(context).apply { assertTrue(setupVault("Test", "first-password", false)) }
    private val files = VaultFileManager(context, crypto).apply { setVaultLocation("SANDBOX") }

    @Before
    fun connectProvider() {
        FakePhoneFiles.root = phone.root
        Robolectric.buildContentProvider(PhoneFilesForRobolectric::class.java).create(ProviderInfo().apply {
            authority = AUTHORITY
            exported = true
            grantUriPermissions = true
            readPermission = android.Manifest.permission.MANAGE_DOCUMENTS
            writePermission = android.Manifest.permission.MANAGE_DOCUMENTS
        })
    }

    private fun choose(path: String): Uri {
        File(phone.root, path).mkdirs()
        val uri = DocumentsContract.buildTreeDocumentUri(AUTHORITY, "primary:$path")
        assertTrue(files.setExportFolder(uri))
        return uri
    }

    private fun tree() = phone.root.walk().filter { it.isFile }
        .map { it.relativeTo(phone.root).invariantSeparatorsPath }.sorted().toList()

    @Test
    fun `the notes go to the chosen folder and follow their changes`() {
        choose("Mis cosas/Notas")
        val note = Note("1", "Física", "un texto bastante largo", "Estudios")
        val other = Note("2", "Física", "b", "Estudios")
        assertEquals("Mis cosas/Notas/LogitNotes", files.exportNotes(listOf(note, other)))
        val home = "Mis cosas/Notas/LogitNotes"
        assertEquals(listOf("$home/Estudios/Física (2).md", "$home/Estudios/Física.md"), tree())

        // The same files again, shorter, without anything left from before
        files.exportNotes(listOf(note.copy(content = "corto"), other))
        assertEquals(2, tree().size)
        assertTrue(File(phone.root, "$home/Estudios/Física.md").readText().endsWith("# Física\n\ncorto\n"))

        // A file of the user is never replaced, and the old folder goes away only when it is empty
        File(phone.root, "$home/Casa").mkdirs()
        File(phone.root, "$home/Casa/Plan.md").writeText("mío")
        files.exportNotes(listOf(note.copy(title = "Plan", folder = "Casa")))
        assertEquals(
            listOf("$home/Casa/Plan (2).md", "$home/Casa/Plan.md", "$home/Estudios/Física (2).md"), tree()
        )
        assertEquals("mío", File(phone.root, "$home/Casa/Plan.md").readText())
        files.exportNotes(listOf(other.copy(folder = "Casa")))
        assertTrue(!File(phone.root, "$home/Estudios").exists())
    }

    @Test
    fun `a folder that is already LogitNotes is used as it is`() {
        choose("LogitNotes")
        assertEquals("LogitNotes", files.exportNotes(listOf(Note("1", "a", "a"))))
        assertEquals(listOf("LogitNotes/General/a.md"), tree())
    }

    @Test
    fun `a lost folder says so and the usual one can come back`() {
        choose("USB")
        File(phone.root, "USB").delete()
        val error = assertThrows(IOException::class.java) { files.exportNotes(listOf(Note("1", "a", "a"))) }
        assertTrue(error.message, "Elígela otra vez" in error.message!!)

        assertTrue(files.setExportFolder(null))
        assertTrue(files.exportNotes(listOf(Note("1", "a", "a"))).endsWith("LogitNotes"))
        assertEquals(emptyList<String>(), tree())
    }

    private companion object {
        const val AUTHORITY = "com.android.externalstorage.documents"
    }
}
