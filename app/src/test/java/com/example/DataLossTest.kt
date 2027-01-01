package com.example

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.PdfStorageManager
import com.example.data.VaultFileManager
import com.example.data.VaultRepository
import com.example.data.local.VaultDatabase
import com.example.model.PdfDrawTool
import com.example.model.PdfStroke
import com.example.model.PdfStrokePoint
import com.example.security.CryptoManager
import com.example.ui.VaultViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DataLossTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun unlockedCrypto() = CryptoManager(context).apply {
        assertTrue(setupVault("Test", "first-password", enableBiometric = false))
    }

    private fun fileManager(crypto: CryptoManager) =
        VaultFileManager(context, crypto).apply { setVaultLocation("SANDBOX") }

    /** Leaves a .md file as versions up to 3.5.1 did. */
    private fun VaultFileManager.addLegacyMarkdown(id: String, relativePath: String): File {
        context.getSharedPreferences("vault_storage_prefs", Context.MODE_PRIVATE)
            .edit().putString("note_md_path_$id", relativePath).commit()
        return File(vaultDir, relativePath).apply {
            parentFile!!.mkdirs()
            writeText("plain")
        }
    }

    private fun repository(crypto: CryptoManager, files: VaultFileManager) =
        VaultRepository(
            context,
            Room.inMemoryDatabaseBuilder(context, VaultDatabase::class.java).build().vaultDao(),
            crypto,
            files
        )

    @Test
    fun `a vault with a forgotten password can be replaced by a new one`() = runBlocking {
        val crypto = unlockedCrypto()
        crypto.isFlagSecureEnabled = true
        val files = fileManager(crypto)
        val repository = repository(crypto, files)
        val id = repository.saveNote(null, "Vieja", "texto", "Casa", emptyList(), false)
        val attachment = repository.addAttachmentFromBytes(id, byteArrayOf(1, 2), "a.bin", "application/octet-stream")!!
        val plain = files.addLegacyMarkdown("x", "Casa/Vieja.md")
        crypto.lockVault()

        repository.eraseVault()

        val reopened = CryptoManager(context)
        assertFalse(reopened.isVaultInitialized)
        assertFalse(reopened.unlockWithPassword("first-password"))
        assertTrue("settings stay", reopened.isFlagSecureEnabled)
        assertFalse(File(files.vaultDir, attachment.localRelativePath).exists())
        assertTrue(File(files.vaultDir, ".encrypted").listFiles().orEmpty().isEmpty())
        assertTrue("a readable copy is never deleted", plain.exists())
        assertFalse(files.hasLegacyMarkdown())

        assertTrue(crypto.setupVault("Nueva", "second-password", enableBiometric = false))
        assertTrue(repository.getActiveNotes().isEmpty())
    }

    @Test
    fun `changing the password keeps existing data readable`() {
        val crypto = unlockedCrypto()
        val encrypted = crypto.encryptString("secret")

        assertFalse(crypto.changePassword("wrong", "second-password"))
        assertTrue(crypto.changePassword("first-password", "second-password"))
        assertTrue(crypto.changePassword("second-password", "third-password"))

        val reopened = CryptoManager(context)
        assertFalse(reopened.unlockWithPassword("first-password"))
        assertFalse(reopened.unlockWithPassword("second-password"))
        assertTrue(reopened.unlockWithPassword("third-password"))
        assertEquals("secret", reopened.decryptString(encrypted))
    }

    @Test
    fun `saving a note leaves no readable copy on disk`() = runBlocking {
        val crypto = unlockedCrypto()
        val files = fileManager(crypto)
        val repository = repository(crypto, files)

        val id = repository.saveNote(null, "Zanahoria", "contenido-secreto", "Viajes", emptyList())
        repository.renameFolder("Viajes", "Lisboa")

        assertEquals("contenido-secreto", repository.getDecryptedNoteById(id)?.content)
        val written = files.vaultDir.walk().filter { it.isFile }.toList()
        assertTrue(written.isNotEmpty())
        written.forEach { file ->
            assertFalse(file.name, file.name.endsWith(".md") || file.name.contains("Zanahoria"))
            assertFalse(file.name, file.readText().contains("contenido-secreto"))
        }
    }

    @Test
    fun `old markdown copies are only deleted when the encrypted note is readable`() = runBlocking {
        val crypto = unlockedCrypto()
        val files = fileManager(crypto)
        val repository = repository(crypto, files)
        val id = repository.saveNote(null, "A", "a", "General", emptyList())
        val copy = files.addLegacyMarkdown(id, "Viajes/A.md")
        val onlyCopy = files.addLegacyMarkdown("missing-note", "B.md")
        val unrelated = File(files.vaultDir, "mine.md").apply { writeText("keep") }

        assertFalse(repository.deleteLegacyMarkdown())

        assertFalse(copy.parentFile!!.exists())
        assertTrue(onlyCopy.exists())
        assertTrue(unrelated.exists())
        assertEquals("a", repository.getDecryptedNoteById(id)?.content)
    }

    @Test
    fun `old markdown copies are found after moving the vault`() = runBlocking {
        val files = fileManager(unlockedCrypto())
        val copy = files.addLegacyMarkdown("id", "A.md")

        assertTrue(files.changeVaultLocation("CUSTOM", File(context.cacheDir, "moved-md").absolutePath))
        assertTrue(files.deleteLegacyMarkdown("id"))

        assertFalse(copy.exists())
        assertFalse(files.hasLegacyMarkdown())
    }

    @Test
    fun `moving the vault takes the encrypted files along`() = runBlocking {
        val files = fileManager(unlockedCrypto())
        val attachment = files.saveAttachmentBytes("att", byteArrayOf(1, 2, 3), "a.bin", "x/y")!!
        val oldFile = File(files.vaultDir, attachment.localRelativePath)
        val target = File(context.cacheDir, "moved")

        assertTrue(files.changeVaultLocation("CUSTOM", target.absolutePath))

        assertEquals(target.absolutePath, files.vaultDir.absolutePath)
        assertArrayEquals(byteArrayOf(1, 2, 3), files.getDecryptedAttachmentBytes(attachment))
        assertFalse(oldFile.exists())
    }

    @Test
    fun `a failed move keeps the previous location and its files`() = runBlocking {
        val files = fileManager(unlockedCrypto())
        val attachment = files.saveAttachmentBytes("att", byteArrayOf(1, 2, 3), "a.bin", "x/y")!!
        val oldDir = files.vaultDir
        // A regular file where the folder should be makes the copy impossible
        val blocked = File(context.cacheDir, "blocked").apply { writeText("not a folder") }

        assertFalse(files.changeVaultLocation("CUSTOM", blocked.absolutePath))

        assertEquals(oldDir, files.vaultDir)
        assertArrayEquals(byteArrayOf(1, 2, 3), files.getDecryptedAttachmentBytes(attachment))
    }

    @Test
    fun `simultaneous writes do not lose pdfs from the index`() = runBlocking {
        val crypto = unlockedCrypto()
        val files = fileManager(crypto)
        val pdfs = PdfStorageManager(context, crypto, files)
        val dir = File(files.vaultDir, ".pdfs").apply { mkdirs() }
        val index = (0 until 20).joinToString(",", "[", "]") { """{"id":"p$it","title":"t$it"}""" }
        File(dir, "index.enc").writeText(crypto.encryptString(index))
        val stroke = PdfStroke("s", PdfDrawTool.PEN, 0L, 1f, 1f, listOf(PdfStrokePoint(0f, 0f)))

        (0 until 20).flatMap { i ->
            listOf(
                async(Dispatchers.Default) { pdfs.saveAnnotations("p$i", mapOf(0 to listOf(stroke))) },
                async(Dispatchers.Default) { pdfs.renamePdf("p$i", "renamed$i") }
            )
        }.awaitAll()

        val result = pdfs.loadPdfList()
        assertEquals(20, result.size)
        assertTrue(result.all { it.hasAnnotations && it.title.startsWith("renamed") })
    }

    @Test
    fun `pdfs go to internal storage when the index belongs to another installation`() = runBlocking {
        val crypto = unlockedCrypto()
        val files = fileManager(crypto).apply {
            setVaultLocation("CUSTOM", File(context.cacheDir, "shared").absolutePath)
        }
        // A folder cannot be opened as a file, like an index that Android does not let the app read
        val foreign = File(files.vaultDir, ".pdfs/index.enc").apply { mkdirs() }
        val internal = File(context.filesDir, "LogitNotes/.pdfs").apply { mkdirs() }
        File(internal, "index.enc").writeText(crypto.encryptString("""[{"id":"p","title":"t"}]"""))
        val pdfs = PdfStorageManager(context, crypto, files)

        assertTrue(pdfs.renamePdf("p", "renamed"))
        assertEquals(listOf("renamed"), pdfs.loadPdfList().map { it.title })
        assertTrue(foreign.exists())

        // Moving the vault must not touch them either
        assertTrue(files.changeVaultLocation("SANDBOX"))
        assertEquals(listOf("renamed"), pdfs.loadPdfList().map { it.title })
    }

    @Test
    fun `a damaged index is rebuilt from the stored pdfs`() = runBlocking {
        val crypto = unlockedCrypto()
        val files = fileManager(crypto)
        val dir = File(files.vaultDir, ".pdfs").apply { mkdirs() }
        File(dir, "abc.pdf.enc").writeBytes(crypto.encryptBytes(byteArrayOf(1)))
        File(dir, "index.enc").writeText("")

        val result = PdfStorageManager(context, crypto, files).loadPdfList()

        assertEquals(listOf("abc"), result.map { it.id })
    }

    // One test for both editor cases, because the database is a process-wide singleton
    @Test
    fun `late saves neither drop edits nor overwrite another note`() {
        val viewModel = VaultViewModel(context as Application)
        viewModel.setupVault("Test", "first-password", enableBiometric = false, storageType = "SANDBOX")

        // Typing while a save is running
        viewModel.navigateTo(VaultViewModel.Screen.NoteDetail(null))
        val noteA = viewModel.editingNoteId.value!!
        viewModel.updateNoteTitle("A")
        viewModel.updateNoteContent("a1")
        viewModel.saveCurrentNote()
        viewModel.updateNoteContent("a1 a2")
        waitUntil { viewModel.lastSavedTime.value != null }
        viewModel.saveCurrentNote()
        waitUntil { contentOf(viewModel, noteA) == "a1 a2" }

        // Opening another note while the previous one is still being saved
        viewModel.updateNoteContent("a3")
        viewModel.saveCurrentNote()
        viewModel.navigateTo(VaultViewModel.Screen.NoteDetail(null))
        val noteB = viewModel.editingNoteId.value!!
        waitUntil { contentOf(viewModel, noteA) == "a3" }
        assertEquals(noteB, viewModel.editingNoteId.value)
        viewModel.updateNoteTitle("B")
        viewModel.updateNoteContent("b1")
        viewModel.saveCurrentNote()
        waitUntil { contentOf(viewModel, noteB) == "b1" }
        assertEquals("a3", contentOf(viewModel, noteA))
    }

    private fun contentOf(viewModel: VaultViewModel, id: String): String? =
        runBlocking { viewModel.repository.getDecryptedNoteById(id)?.content }

    private fun waitUntil(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 60_000 // the first wait includes a cold start
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(10)
        }
        throw AssertionError("Condition not met in time")
    }
}
