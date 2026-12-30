package com.example

import android.content.Context
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.LocaleHelper
import com.example.ui.VaultViewModel
import com.example.ui.screens.DocumentScannerScreen
import com.example.ui.screens.GraphScreen
import com.example.ui.screens.InfiniteCanvasScreen
import com.example.ui.screens.LockScreen
import com.example.ui.screens.NoteDetailScreen
import com.example.ui.screens.PdfAnnotatorScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.TrashScreen
import com.example.ui.screens.VaultListScreen
import com.example.ui.theme.VaultNotesTheme

class MainActivity : FragmentActivity() {

    private val vaultViewModel: VaultViewModel by viewModels()

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.applySavedLocale(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val viewModel: VaultViewModel = vaultViewModel
            val isDarkMode by viewModel.isDarkMode.collectAsState()
            val appLanguage by viewModel.appLanguage.collectAsState()
            val isScreenProtectionEnabled by viewModel.isScreenProtectionEnabled.collectAsState()
            val localizedContext = remember(appLanguage, this@MainActivity) {
                LocaleHelper.applyLocale(this@MainActivity, appLanguage)
            }

            LaunchedEffect(isScreenProtectionEnabled) {
                if (isScreenProtectionEnabled) {
                    window.setFlags(
                        WindowManager.LayoutParams.FLAG_SECURE,
                        WindowManager.LayoutParams.FLAG_SECURE
                    )
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }

            CompositionLocalProvider(
                LocalContext provides localizedContext,
                LocalConfiguration provides localizedContext.resources.configuration
            ) {
                VaultNotesTheme(darkTheme = isDarkMode) {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = androidx.compose.material3.MaterialTheme.colorScheme.background
                    ) {
                        VaultApp(activity = this@MainActivity, viewModel = viewModel)
                    }
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        vaultViewModel.onAppBackgrounded()
    }

    override fun onStart() {
        super.onStart()
        vaultViewModel.onAppForegrounded()
    }
}

@Composable
fun VaultApp(
    activity: FragmentActivity,
    viewModel: VaultViewModel = viewModel()
) {
    val isUnlocked by viewModel.isUnlocked.collectAsState()
    val currentScreen by viewModel.currentScreen.collectAsState()
    val showLegacyMarkdownPrompt by viewModel.showLegacyMarkdownPrompt.collectAsState()

    if (isUnlocked && showLegacyMarkdownPrompt) {
        AlertDialog(
            // Only a button answers it, so a stray tap does not hide it for good
            onDismissRequest = {},
            title = { Text(stringResource(R.string.legacy_md_title)) },
            text = { Text(stringResource(R.string.legacy_md_message)) },
            confirmButton = {
                TextButton(onClick = { viewModel.deleteLegacyMarkdown() }) {
                    Text(stringResource(R.string.legacy_md_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissLegacyMarkdownPrompt() }) {
                    Text(stringResource(R.string.legacy_md_not_now))
                }
            }
        )
    }

    Crossfade(targetState = isUnlocked, label = "VaultLockCrossfade") { unlocked ->
        if (!unlocked) {
            LockScreen(viewModel = viewModel, activity = activity)
        } else {
            Crossfade(targetState = currentScreen, label = "ScreenTransition") { screen ->
                when (screen) {
                    is VaultViewModel.Screen.VaultList -> {
                        VaultListScreen(viewModel = viewModel)
                    }
                    is VaultViewModel.Screen.NoteDetail -> {
                        NoteDetailScreen(viewModel = viewModel)
                    }
                    is VaultViewModel.Screen.PdfAnnotator -> {
                        PdfAnnotatorScreen(pdfId = screen.pdfId, viewModel = viewModel)
                    }
                    is VaultViewModel.Screen.InfiniteCanvas -> {
                        InfiniteCanvasScreen(noteId = screen.noteId, viewModel = viewModel)
                    }
                    is VaultViewModel.Screen.DocumentScanner -> {
                        DocumentScannerScreen(viewModel = viewModel)
                    }
                    is VaultViewModel.Screen.Graph -> {
                        GraphScreen(screen = screen, viewModel = viewModel)
                    }
                    is VaultViewModel.Screen.Trash -> {
                        TrashScreen(viewModel = viewModel)
                    }
                    is VaultViewModel.Screen.Settings -> {
                        SettingsScreen(viewModel = viewModel)
                    }
                }
            }
        }
    }
}
