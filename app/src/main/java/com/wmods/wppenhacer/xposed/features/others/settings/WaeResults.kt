package com.wmods.wppenhacer.xposed.features.others.settings

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.widget.Toast
import java.util.WeakHashMap

/** startActivityForResult for the injected screens; results come from a hook on Activity. */
object WaeResults {

    private const val FIRST_CODE = 0x5AE0
    private var next = FIRST_CODE
    private val pending = WeakHashMap<Activity, MutableMap<Int, (Int, Intent?) -> Unit>>()

    fun start(activity: Activity, intent: Intent, onResult: (resultCode: Int, data: Intent?) -> Unit) {
        val code = next
        next = if (next >= FIRST_CODE + 0xFF) FIRST_CODE else next + 1
        pending.getOrPut(activity) { HashMap() }[code] = onResult
        try {
            activity.startActivityForResult(intent, code)
        } catch (e: ActivityNotFoundException) {
            pending[activity]?.remove(code)
            Toast.makeText(activity, e.message, Toast.LENGTH_SHORT).show()
        }
    }

    /** Called from the Activity.onActivityResult hook; true when the result was ours. */
    fun dispatch(activity: Activity, requestCode: Int, resultCode: Int, data: Intent?): Boolean {
        val callback = pending[activity]?.remove(requestCode) ?: return false
        callback(resultCode, data)
        return true
    }

    fun pickDocument(activity: Activity, mimeTypes: Array<String>, onPicked: (android.net.Uri) -> Unit) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType(if (mimeTypes.size == 1) mimeTypes[0] else "*/*")
            .putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes)
        start(activity, intent) { code, data ->
            val uri = data?.data
            if (code == Activity.RESULT_OK && uri != null) onPicked(uri)
        }
    }

    fun createDocument(activity: Activity, name: String, mime: String, onCreated: (android.net.Uri) -> Unit) {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType(mime)
            .putExtra(Intent.EXTRA_TITLE, name)
        start(activity, intent) { code, data ->
            val uri = data?.data
            if (code == Activity.RESULT_OK && uri != null) onCreated(uri)
        }
    }
}
