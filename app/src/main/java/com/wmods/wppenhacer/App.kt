package com.wmods.wppenhacer

import android.content.Intent
import android.content.SharedPreferences
import android.util.Log
import androidx.preference.PreferenceManager
import com.highcapable.yukihookapi.hook.xposed.application.ModuleApplication

/**
 * The module process has no screens: WA Enhancer is set up from WhatsApp's settings.
 * It keeps the preferences, mirrors them to the Xposed framework and serves WhatsApp's
 * requests through its providers and bridge service.
 */
class App : ModuleApplication() {

    private val prefsChangeListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            sendBroadcast(Intent(BuildConfig.APPLICATION_ID + ".PREFS_CHANGED"))
        }

    override fun onCreate() {
        super.onCreate()
        instance = this
        try {
            PreferenceManager.getDefaultSharedPreferences(this)
                .registerOnSharedPreferenceChangeListener(prefsChangeListener)
            RemotePreferencesSync(this).start()
        } catch (e: Exception) {
            Log.e("WaEnhancer", "Cannot read the module preferences", e)
        }
    }

    companion object {

        lateinit var instance: App

        @Suppress("SimplifyBooleanWithConstants", "KotlinConstantConditions")
        @JvmStatic
        val isOriginalPackage: Boolean
            get() = BuildConfig.APPLICATION_ID == "com.wmods.wppenhacer"
    }
}
