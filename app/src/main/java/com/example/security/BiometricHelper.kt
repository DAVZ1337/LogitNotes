package com.example.security

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.example.R
import com.example.ui.LocaleHelper

object BiometricHelper {

    fun isBiometricAvailable(context: Context): Boolean {
        return try {
            val biometricManager = BiometricManager.from(context)
            // The same as the prompt, whose negative button leaves out the PIN of the phone
            biometricManager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) ==
                BiometricManager.BIOMETRIC_SUCCESS
        } catch (e: Exception) {
            false
        }
    }

    /** [onError] gets what went wrong. Closing the prompt is not an error. */
    fun showBiometricPrompt(
        activity: FragmentActivity,
        title: String? = null,
        subtitle: String? = null,
        negativeButtonText: String? = null,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        val locCtx = LocaleHelper.applySavedLocale(activity)
        val promptTitle = title ?: locCtx.getString(R.string.biometric_unlock_title)
        val promptSubtitle = subtitle ?: locCtx.getString(R.string.biometric_unlock_subtitle)
        val promptNegative = negativeButtonText ?: locCtx.getString(R.string.biometric_negative_btn)

        try {
            val executor = ContextCompat.getMainExecutor(activity)
            val biometricPrompt = BiometricPrompt(
                activity,
                executor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        super.onAuthenticationSucceeded(result)
                        onSuccess()
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        super.onAuthenticationError(errorCode, errString)
                        val closed = errorCode == BiometricPrompt.ERROR_USER_CANCELED ||
                            errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                            errorCode == BiometricPrompt.ERROR_CANCELED
                        if (!closed) onError(errString.toString())
                    }
                }
            )

            val promptInfo = BiometricPrompt.PromptInfo.Builder()
                .setTitle(promptTitle)
                .setSubtitle(promptSubtitle)
                .setNegativeButtonText(promptNegative)
                .setConfirmationRequired(false)
                .build()

            biometricPrompt.authenticate(promptInfo)
        } catch (e: Exception) {
            e.printStackTrace()
            onError(locCtx.getString(R.string.biometric_unavailable, e.message ?: ""))
        }
    }
}
