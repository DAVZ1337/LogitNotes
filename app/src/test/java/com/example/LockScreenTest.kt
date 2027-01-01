package com.example

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.hardware.biometrics.BiometricManager
import android.view.Window
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import androidx.test.core.app.ApplicationProvider
import androidx.lifecycle.ViewModelProvider
import com.example.security.BiometricHelper
import com.example.ui.VaultViewModel
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowBiometricManager
import org.robolectric.shadows.ShadowDialog
import java.io.File

/** The one of Robolectric does not look at what the app asks for. */
@Implements(BiometricManager::class)
class PhoneWithPinOnly : ShadowBiometricManager() {
    @Implementation
    override fun canAuthenticate(authenticators: Int): Int =
        if (authenticators and BiometricManager.Authenticators.DEVICE_CREDENTIAL != 0) {
            BiometricManager.BIOMETRIC_SUCCESS
        } else {
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED
        }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "es-w360dp-h1300dp-xhdpi")
class LockScreenTest {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()

    @get:Rule(order = 0)
    val fingerprint = object : ExternalResource() {
        override fun before() {
            app.getSharedPreferences("vault_crypto_prefs", Context.MODE_PRIVATE).edit().clear().commit()
            phoneWith(BiometricManager.Authenticators.BIOMETRIC_STRONG)
        }

        override fun after() {
            app.getSharedPreferences("vault_crypto_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    private fun phoneWith(type: Int) =
        Shadow.extract<ShadowBiometricManager>(app.getSystemService(BiometricManager::class.java)).run {
            setCanAuthenticate(true)
            setAuthenticatorType(type)
        }

    private fun picture(name: String, window: Window = compose.activity.window) {
        compose.waitForIdle()
        val view = window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(android.graphics.Canvas(bitmap)) }
        File("build/screenshots").apply { mkdirs() }.resolve("$name.png").outputStream()
            .use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    @Config(shadows = [PhoneWithPinOnly::class])
    fun `the fingerprint is not offered when there is only a PIN`() {
        // The prompt has a password button, so Android does not let it ask for the PIN
        assertFalse(BiometricHelper.isBiometricAvailable(app))
        compose.onNode(isToggleable()).assertDoesNotExist()
    }

    @Test
    fun `the fingerprint switch keeps its size when creating a vault`() {
        picture("8-crear-boveda")
        val switch = compose.onNode(isToggleable()).performScrollTo().getUnclippedBoundsInRoot()
        assertTrue("width ${switch.width}", switch.width >= 48.dp)
    }

    @Test
    fun `creating a vault does not ask for the fingerprint`() {
        compose.onNodeWithTag("setup_password_input").performScrollTo().performTextInput("first-password")
        compose.onNodeWithTag("confirm_password_input").performScrollTo().performTextInput("first-password")
        compose.onNodeWithTag("create_vault_button").performScrollTo().performClick()
        compose.waitForIdle()
        val manager = compose.activity.supportFragmentManager
        manager.executePendingTransactions()
        assertNull(manager.findFragmentByTag("androidx.biometric.BiometricFragment"))

        // It does ask once the vault is locked
        ViewModelProvider(compose.activity)[VaultViewModel::class.java].lockVault()
        compose.waitForIdle()
        manager.executePendingTransactions()
        assertNotNull(manager.findFragmentByTag("androidx.biometric.BiometricFragment"))
        picture("9-desbloquear")
    }

    @Test
    fun `a forgotten password lets you start over, only after confirming`() {
        val viewModel = ViewModelProvider(compose.activity)[VaultViewModel::class.java]
        viewModel.setupVault("Vieja", "first-password", enableBiometric = false)
        viewModel.lockVault()
        picture("10-bloqueo")
        compose.onNodeWithTag("forgot_password_button").performScrollTo().performClick()
        compose.onNodeWithTag("erase_vault_button").assertIsNotEnabled()
        compose.onNodeWithTag("erase_vault_understood").performClick()
        picture("11-olvidada", ShadowDialog.getLatestDialog().window!!)
        compose.onNodeWithTag("erase_vault_button").performClick()
        compose.waitUntil(10_000) {
            compose.waitForIdle()
            !viewModel.isVaultInitialized.value
        }
        compose.onNodeWithTag("setup_password_input").assertExists()
    }
}
