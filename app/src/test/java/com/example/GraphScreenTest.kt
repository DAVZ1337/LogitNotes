package com.example

import android.app.Application
import android.graphics.Bitmap
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.VaultDatabase
import com.example.ui.VaultViewModel
import com.example.ui.VaultViewModel.Screen
import com.example.ui.screens.GraphScreen
import com.example.ui.screens.NoteDetailScreen
import com.example.ui.screens.VaultListScreen
import com.example.ui.theme.VaultNotesTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Links, renames and the graph, with the real screens and a real vault. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "es-w400dp-h800dp-xhdpi")
class GraphScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    /** The database is a process-wide singleton, and another test may have left its own. */
    @Before
    fun newDatabase() {
        VaultDatabase::class.java.getDeclaredField("INSTANCE").apply { isAccessible = true }.set(null, null)
    }

    private fun picture(name: String) {
        compose.waitForIdle()
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(android.graphics.Canvas(bitmap)) }
        File("build/screenshots").apply { mkdirs() }.resolve("$name.png").outputStream()
            .use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** The test runs on the main thread, so it has to let the pending work of the app through. */
    private fun wait(condition: () -> Boolean) = compose.waitUntil(20_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    @Test
    fun `link, rename and walk the graph`() {
        val viewModel = VaultViewModel(ApplicationProvider.getApplicationContext<Application>())
        viewModel.setupVault("Test", "first-password", enableBiometric = false, storageType = "SANDBOX")
        fun add(title: String, folder: String, content: String) =
            runBlocking { viewModel.repository.saveNote(null, title, content, folder, emptyList()) }

        fun content(id: String) = runBlocking { viewModel.repository.getDecryptedNoteById(id)!!.content }
        val trip = add("Viaje a Lisboa", "Viajes", "Ver [[Presupuesto]], **[[Lugares que visitar]]** y [[Maleta]].\n\nFalta [[Seguro]].")
        val budget = add("Presupuesto", "Viajes", "Sale de [[Ahorros]]")
        add("Lugares que visitar", "Viajes", "[[Alfama]] y [[Belém]]")
        add("Maleta", "Viajes", "")
        add("Alfama", "Viajes", "[[Belém]]")
        add("Belém", "Viajes", "")
        add("Ahorros", "Casa", "")
        add("Física", "Estudios", "[[Química]]")
        add("Química", "Estudios", "")
        add("Lista de la compra", "Casa", "- [ ] Pan")

        compose.setContent {
            val dark by viewModel.isDarkMode.collectAsState()
            val screen by viewModel.currentScreen.collectAsState()
            VaultNotesTheme(dark) {
                androidx.compose.material3.Surface {
                    when (val current = screen) {
                        is Screen.Graph -> GraphScreen(current, viewModel)
                        is Screen.NoteDetail -> NoteDetailScreen(viewModel)
                        else -> VaultListScreen(viewModel)
                    }
                }
            }
        }
        wait { compose.onAllNodesWithText("Viajes", substring = true).fetchSemanticsNodes().isNotEmpty() }
        picture("1-lista")
        compose.onNodeWithTag("open_graph_chip").performScrollTo().performClick()
        wait { compose.onAllNodesWithContentDescription("Grafo con 11 notas y 9 conexiones").fetchSemanticsNodes().isNotEmpty() }
        picture("2-grafo")
        compose.onNodeWithText("Sin conexiones: 1").performClick()
        picture("3-sueltas")

        // Search centres the note, and a tap opens it
        compose.onNodeWithTag("graph_search").performTextInput("lisb")
        compose.onNodeWithText("Viaje a Lisboa").performClick()
        compose.runOnUiThread { viewModel.setDarkMode(true) }
        picture("4-buscar-oscuro")
        compose.onNodeWithTag("graph_canvas").performTouchInput { click(center) }
        wait { viewModel.editingNoteId.value == trip && viewModel.noteTitle.value == "Viaje a Lisboa" }
        picture("5-enlaces")
        compose.runOnUiThread { viewModel.setDarkMode(false) }
        compose.onNodeWithTag("note_graph_button").performClick()
        wait { compose.onAllNodesWithText("Conexiones de Viaje a Lisboa").fetchSemanticsNodes().isNotEmpty() }
        wait { compose.onAllNodesWithContentDescription("Grafo con 8 notas y 8 conexiones").fetchSemanticsNodes().isNotEmpty() }
        picture("6-grafo-local")

        // Back through the note, the graph and the list
        compose.onNodeWithContentDescription("Volver", substring = true, ignoreCase = true).performClick()
        wait { viewModel.currentScreen.value == Screen.NoteDetail(trip) }
        compose.runOnUiThread { viewModel.goBack() }
        assertEquals(Screen.Graph(null), viewModel.currentScreen.value)
        compose.runOnUiThread { viewModel.goBack() }
        assertEquals(Screen.VaultList, viewModel.currentScreen.value)

        // Renaming updates the links when the note is left
        compose.runOnUiThread { viewModel.navigateTo(Screen.NoteDetail(budget)) }
        wait { viewModel.noteTitle.value == "Presupuesto" }
        compose.runOnUiThread {
            viewModel.updateNoteTitle("Maleta")
            viewModel.saveCurrentNote()
            viewModel.updateNoteTitle("Dinero")
            viewModel.goBack()
        }
        wait { "[[Dinero]]" in content(trip) }
        assertTrue(content(trip), "[[Maleta]]" in content(trip))

        // A link to a note that does not exist creates it
        compose.runOnUiThread {
            viewModel.navigateTo(Screen.NoteDetail(trip))
            viewModel.openLink("Seguro", "Viajes")
        }
        wait { viewModel.noteTitle.value == "Seguro" }
        picture("7-crear")
        compose.runOnUiThread { viewModel.goBack() }
        assertEquals(Screen.NoteDetail(trip), viewModel.currentScreen.value)
    }
}
