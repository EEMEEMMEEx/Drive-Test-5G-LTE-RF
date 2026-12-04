package com.drivetest.lte5g.data

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

enum class AppLanguage(val tag: String) {
    SYSTEM("system"),
    ENGLISH("en"),
    THAI("th");

    companion object {
        fun fromTag(raw: String?): AppLanguage {
            val normalized = raw?.trim()?.lowercase(Locale.US).orEmpty()
            return when {
                normalized == "en" || normalized.startsWith("en-") || normalized.startsWith("en_") -> ENGLISH
                normalized == "th" || normalized.startsWith("th-") || normalized.startsWith("th_") -> THAI
                else -> SYSTEM
            }
        }
    }
}

/**
 * Manages persisted in-app language selection (`system` / `en` / `th`) across API 29-37.
 * Syncs with Android's per-app [LocaleManager] on API 33+ and wraps Activity base context
 * so all string resources consistently resolve to a single language.
 */
object AppLanguageManager {
    private const val PREFS_NAME = "app_language_prefs"
    private const val KEY_LANGUAGE = "selected_language"

    private val _currentLanguage = MutableStateFlow(AppLanguage.SYSTEM)
    val currentLanguage: StateFlow<AppLanguage> = _currentLanguage.asStateFlow()

    fun getSavedLanguage(context: Context): AppLanguage {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val stored = prefs.getString(KEY_LANGUAGE, null)
        if (stored != null) {
            return AppLanguage.fromTag(stored)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val lm = context.getSystemService(LocaleManager::class.java)
            val appLocales = lm?.applicationLocales
            if (appLocales != null && !appLocales.isEmpty) {
                return AppLanguage.fromTag(appLocales[0]?.language)
            }
        }
        return AppLanguage.SYSTEM
    }

    fun initialize(context: Context): AppLanguage {
        val saved = getSavedLanguage(context)
        _currentLanguage.value = saved
        return saved
    }

    fun setLanguage(context: Context, language: AppLanguage) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_LANGUAGE, language.tag).apply()
        _currentLanguage.value = language

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            try {
                val lm = context.getSystemService(LocaleManager::class.java)
                lm?.applicationLocales = when (language) {
                    AppLanguage.SYSTEM -> LocaleList.getEmptyLocaleList()
                    AppLanguage.ENGLISH -> LocaleList.forLanguageTags("en")
                    AppLanguage.THAI -> LocaleList.forLanguageTags("th")
                }
            } catch (_: Exception) {
                // Fall back to context configuration wrapping.
            }
        }
    }

    fun wrapContext(base: Context): Context {
        val language = initialize(base)
        if (language == AppLanguage.SYSTEM) {
            return base
        }
        val locale = Locale.forLanguageTag(language.tag)
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        config.setLocales(LocaleList(locale))
        return base.createConfigurationContext(config)
    }
}
