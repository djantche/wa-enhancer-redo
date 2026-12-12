package com.wmods.wppenhacer.xposed.features.others.settings

import android.content.Context
import android.os.Bundle
import com.wmods.wppenhacer.provider.ModuleBackend
import com.wmods.wppenhacer.provider.PrefsProvider
import com.wmods.wppenhacer.xposed.core.RemotePrefs
import com.wmods.wppenhacer.xposed.utils.Utils

/**
 * Reads the module preferences seen by WhatsApp and writes changes back to the module app.
 * Values written during this session are kept locally so the screens update at once, even
 * before the module mirrors them back.
 */
object WaePrefStore {

    private val written = HashMap<String, Any?>()

    /** True once something changed that only takes effect after WhatsApp restarts. */
    @Volatile
    var pendingRestart = false
        private set

    private fun raw(key: String): Any? = synchronized(written) {
        if (written.containsKey(key)) return written[key]
        return Utils.xprefs?.all?.get(key)
    }

    fun has(key: String): Boolean = synchronized(written) { written.containsKey(key) } ||
            Utils.xprefs?.contains(key) == true

    fun getBoolean(key: String, def: Boolean) = raw(key) as? Boolean ?: def
    fun getString(key: String, def: String?) = raw(key)?.toString() ?: def
    fun getInt(key: String, def: Int) = (raw(key) as? Number)?.toInt() ?: def
    fun getFloat(key: String, def: Float) = (raw(key) as? Number)?.toFloat() ?: def

    @Suppress("UNCHECKED_CAST")
    fun getStringSet(key: String): Set<String> = (raw(key) as? Collection<String>)?.toSet().orEmpty()

    fun put(context: Context, key: String, value: Any?): Boolean {
        val extras = Bundle().apply {
            putString(PrefsProvider.KEY_KEY, key)
            when (value) {
                null -> Unit
                is Boolean -> putBoolean(PrefsProvider.KEY_VALUE, value)
                is Int -> putInt(PrefsProvider.KEY_VALUE, value)
                is Long -> putLong(PrefsProvider.KEY_VALUE, value)
                is Float -> putFloat(PrefsProvider.KEY_VALUE, value)
                is String -> putString(PrefsProvider.KEY_VALUE, value)
                is Set<*> -> putStringArrayList(
                    PrefsProvider.KEY_VALUE, ArrayList(value.filterIsInstance<String>())
                )
            }
        }
        val result = WaeModule.call(context, PrefsProvider.METHOD_PUT, extras)
        val ok = result?.getBoolean(PrefsProvider.KEY_OK, false) == true
        if (ok) {
            synchronized(written) { written[key] = value }
            (Utils.xprefs as? RemotePrefs)?.invalidate()
            pendingRestart = true
        }
        return ok
    }

    /** Replaces every preference (import, or reset with an empty map). */
    fun replaceAll(context: Context, entries: Map<String, Any?>): Boolean {
        val values = Bundle()
        val sets = Bundle()
        for ((key, value) in entries) {
            when (value) {
                is Boolean -> values.putBoolean(key, value)
                is Int -> values.putInt(key, value)
                is Long -> values.putLong(key, value)
                is Float -> values.putFloat(key, value)
                is String -> values.putString(key, value)
                is Set<*> -> sets.putStringArrayList(key, ArrayList(value.filterIsInstance<String>()))
            }
        }
        val extras = Bundle().apply {
            putBundle(PrefsProvider.KEY_VALUES, values)
            putBundle(PrefsProvider.KEY_SETS, sets)
        }
        val ok = WaeModule.call(context, ModuleBackend.REPLACE_PREFS, extras)
            ?.getBoolean(ModuleBackend.KEY_OK, false) == true
        if (ok) {
            synchronized(written) {
                written.clear()
                Utils.xprefs?.all?.keys?.forEach { written[it] = null }
                written.putAll(entries)
            }
            (Utils.xprefs as? RemotePrefs)?.invalidate()
            pendingRestart = true
        }
        return ok
    }

    /** Every value as WhatsApp currently sees it, for a backup. */
    fun snapshot(): Map<String, Any?> {
        val all = HashMap<String, Any?>(Utils.xprefs?.all.orEmpty())
        synchronized(written) { all.putAll(written) }
        return all.filterValues { it != null }
    }

    fun clearPendingRestart() {
        pendingRestart = false
    }
}
