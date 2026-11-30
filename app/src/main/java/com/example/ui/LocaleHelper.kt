package com.example.ui

import android.content.Context
import android.content.ContextWrapper
import android.content.res.AssetManager
import android.content.res.Configuration
import android.content.res.Resources
import java.util.Locale

enum class AppLanguage(val code: String, val nativeName: String) {
    SYSTEM("system", "System"),
    SPANISH("es", "Español"),
    ENGLISH("en", "English"),
    FRENCH("fr", "Français"),
    GERMAN("de", "Deutsch"),
    PORTUGUESE("pt", "Português"),
    ITALIAN("it", "Italiano");

    companion object {
        fun fromCode(code: String?): AppLanguage {
            return entries.firstOrNull { it.code == code } ?: SYSTEM
        }
    }
}

object LocaleHelper {

    private const val PREFS_NAME = "vault_user_profile"
    private const val KEY_APP_LANGUAGE = "app_language"

    fun getSavedLanguageCode(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_APP_LANGUAGE, AppLanguage.SYSTEM.code) ?: AppLanguage.SYSTEM.code
    }

    fun resolveLocale(languageCode: String): Locale {
        if (languageCode.isBlank() || languageCode == AppLanguage.SYSTEM.code) {
            val systemLocales = Resources.getSystem().configuration.locales
            return if (!systemLocales.isEmpty) systemLocales[0] else Locale.getDefault()
        }
        return Locale.forLanguageTag(languageCode)
    }

    fun applySavedLocale(baseContext: Context): Context {
        return applyLocale(baseContext, getSavedLanguageCode(baseContext))
    }

    fun applyLocale(baseContext: Context, languageCode: String): Context {
        val targetLocale = resolveLocale(languageCode)
        Locale.setDefault(targetLocale)

        val config = Configuration(baseContext.resources.configuration)
        config.setLocale(targetLocale)
        config.setLayoutDirection(targetLocale)

        val localizedContext = baseContext.createConfigurationContext(config)
        return LocaleContextWrapper(baseContext, localizedContext)
    }
}

private class LocaleContextWrapper(
    base: Context,
    private val localizedContext: Context
) : ContextWrapper(base) {
    override fun getResources(): Resources = localizedContext.resources
    override fun getAssets(): AssetManager = localizedContext.assets
}
