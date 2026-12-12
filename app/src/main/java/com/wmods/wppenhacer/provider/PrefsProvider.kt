package com.wmods.wppenhacer.provider

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import androidx.preference.PreferenceManager

class PrefsProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method == METHOD_PUT) return put(extras)
        if (method in ModuleBackend.METHODS) {
            val context = context ?: return null
            if (!isTrustedWriter()) return null
            return ModuleBackend.handle(context, method, extras)
        }
        if (method != METHOD_GET_ALL) return null
        val context = context ?: return null
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)

        val values = Bundle()
        val sets = Bundle()
        for ((key, value) in prefs.all) {
            when (value) {
                is Boolean -> values.putBoolean(key, value)
                is Int -> values.putInt(key, value)
                is Long -> values.putLong(key, value)
                is Float -> values.putFloat(key, value)
                is String -> values.putString(key, value)
                is Set<*> -> sets.putStringArrayList(key, ArrayList(value.filterIsInstance<String>()))
            }
        }
        return Bundle().apply {
            putBundle(KEY_VALUES, values)
            putBundle(KEY_SETS, sets)
        }
    }

    /**
     * Writes one preference on behalf of the settings screens injected into WhatsApp.
     * Only WhatsApp itself, or the system bridge that forwards WhatsApp's calls, may write.
     */
    private fun put(extras: Bundle?): Bundle? {
        val context = context ?: return null
        if (!isTrustedWriter()) return null
        val key = extras?.getString(KEY_KEY)?.takeIf { it.isNotBlank() } ?: return null
        val editor = PreferenceManager.getDefaultSharedPreferences(context).edit()
        @Suppress("DEPRECATION")
        when (val value = extras.get(KEY_VALUE)) {
            null -> editor.remove(key)
            is Boolean -> editor.putBoolean(key, value)
            is Int -> editor.putInt(key, value)
            is Long -> editor.putLong(key, value)
            is Float -> editor.putFloat(key, value)
            is String -> editor.putString(key, value)
            is ArrayList<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toSet())
            else -> return null
        }
        val ok = editor.commit()
        return Bundle().apply { putBoolean(KEY_OK, ok) }
    }

    private fun isTrustedWriter(): Boolean {
        if (Binder.getCallingUid() == Process.SYSTEM_UID) return true
        return callingPackage in WRITERS
    }

    override fun query(
        uri: Uri,
        projection: Array<String?>?,
        selection: String?,
        selectionArgs: Array<String?>?,
        sortOrder: String?
    ): Cursor? = null

    override fun getType(uri: Uri): String = ""

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String?>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<String?>?
    ): Int = 0

    companion object {
        const val METHOD_GET_ALL = "getAll"
        const val METHOD_PUT = "putPrefs"
        const val KEY_KEY = "key"
        const val KEY_VALUE = "value"
        const val KEY_OK = "ok"
        val WRITERS = setOf("com.whatsapp", "com.whatsapp.w4b")

        /** Methods WhatsApp may call, through the system bridge when it cannot see the module. */
        val WHATSAPP_METHODS = ModuleBackend.METHODS + METHOD_PUT
        const val KEY_VALUES = "values"
        const val KEY_SETS = "sets"
    }
}
