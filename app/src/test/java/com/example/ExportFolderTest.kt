package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.VaultFileManager
import com.example.model.Note
import com.example.security.CryptoManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipFile

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExportFolderTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val crypto = CryptoManager(context).apply { assertTrue(setupVault("Test", "first-password", false)) }
    private val files = VaultFileManager(context, crypto).apply { setVaultLocation("SANDBOX") }

    private fun File.tree() = walk().filter { it.isFile }.map { it.relativeTo(this).invariantSeparatorsPath }.sorted().toList()

    @Test
    fun `notes go to one folder each inside LogitNotes`() {
        val root = files.exportNotesToFolder(
            listOf(
                Note("1", "Física", "a", "Estudios"), Note("2", "Física", "b", "Estudios"),
                Note("3", "¿Qué/hacer?", "c"), Note("4", "", "d", ".pdfs")
            )
        )
        assertEquals("LogitNotes", root.name)
        assertEquals("Documents", root.parentFile!!.name)
        assertEquals(
            listOf("Estudios/Física (2).md", "Estudios/Física.md", "General/¿Qué_hacer_.md", "pdfs/nota_4.md"),
            root.tree()
        )
        assertTrue(File(root, "Estudios/Física.md").readText().endsWith("# Física\n\na\n"))
    }

    @Test
    fun `exporting again updates the files and respects those of others`() {
        val note = Note("1", "Plan", "viejo", "Casa")
        val root = files.exportNotesToFolder(listOf(note))
        File(root, "General").mkdirs()
        File(root, "General/Plan.md").writeText("mío")

        files.exportNotesToFolder(listOf(note.copy(content = "nuevo")))
        assertEquals(listOf("Casa/Plan.md", "General/Plan.md"), root.tree())
        assertTrue("nuevo" in File(root, "Casa/Plan.md").readText())

        files.exportNotesToFolder(listOf(note.copy(folder = "General")))
        assertEquals(listOf("General/Plan (2).md", "General/Plan.md"), root.tree())
        assertEquals("mío", File(root, "General/Plan.md").readText())
        assertTrue(!File(root, "Casa").exists())
    }

    @Test
    fun `the zip accepts repeated names`() {
        val attachments = listOf("a", "b").map { files.saveAttachmentBytes(it, byteArrayOf(1), "foto.jpg", "image/jpeg")!! }
        val zip = files.exportEntireVaultAsZip(listOf(Note("1", "Año", "a"), Note("2", "año", "b")), attachments)
        assertEquals(
            listOf("Año.md", "año (2).md", "attachments/foto.jpg", "attachments/foto (2).jpg"),
            ZipFile(zip).use { file -> file.entries().asSequence().map { it.name }.toList() }
        )
    }
}
