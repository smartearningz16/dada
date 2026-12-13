package com.my.apk

import android.content.Context
import android.content.SharedPreferences

/**
 * Bilingual language manager for Bangla ("bn") and English ("en").
 * Used across the main Meta APK to provide a full Bangla or full English experience
 * from first launch and via live in-app switching.
 */
object AppLanguageManager {

    const val LANG_BN = "bn"
    const val LANG_EN = "en"

    private const val PREFS_NAME = "smart_earning_z_lang_prefs"
    private const val KEY_LANG = "selected_lang"
    private const val KEY_HAS_SELECTED = "has_selected_lang"

    @Volatile
    private var currentLang: String = LANG_BN

    @Volatile
    private var selectedFlag: Boolean = false

    @Volatile
    private var initialized: Boolean = false

    private fun prefs(context: Context): SharedPreferences {
        return context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun init(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val p = prefs(context)
            val saved = p.getString(KEY_LANG, null)?.trim().orEmpty()
            selectedFlag = p.getBoolean(KEY_HAS_SELECTED, false) && (saved == LANG_BN || saved == LANG_EN)
            currentLang = if (saved == LANG_EN) LANG_EN else LANG_BN
            initialized = true
        }
    }

    fun hasSelectedLanguage(context: Context): Boolean {
        init(context)
        return selectedFlag
    }

    fun getLanguage(context: Context? = null): String {
        if (context != null) init(context)
        return currentLang
    }

    fun isBangla(context: Context? = null): Boolean {
        return getLanguage(context) == LANG_BN
    }

    fun setLanguage(context: Context, langCode: String) {
        val normalized = if (langCode == LANG_EN) LANG_EN else LANG_BN
        currentLang = normalized
        selectedFlag = true
        initialized = true
        prefs(context).edit()
            .putString(KEY_LANG, normalized)
            .putBoolean(KEY_HAS_SELECTED, true)
            .commit()
    }

    /**
     * For UI strings that were originally English in non-META editions:
     * - In META edition: returns [bn] when Bangla is selected, [en] when English is selected.
     * - In other editions: preserves [en] unless explicitly switched.
     */
    fun trMeta(en: String, bn: String): String {
        return if (BuildConfig.APP_EDITION == "META") {
            if (currentLang == LANG_BN) bn else en
        } else {
            en
        }
    }

    /**
     * For UI/status strings that were originally Bangla in non-META editions:
     * - In META edition: returns [bn] when Bangla is selected, [en] when English is selected.
     * - In other editions: preserves [bn].
     */
    fun trSys(en: String, bn: String): String {
        return if (BuildConfig.APP_EDITION == "META") {
            if (currentLang == LANG_BN) bn else en
        } else {
            bn
        }
    }

    fun displayChipLabel(): String {
        return if (isBangla()) "🌐 বাংলা" else "🌐 EN"
    }
}
