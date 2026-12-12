package com.wmods.wppenhacer.xposed.features.others.settings

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.core.net.toUri
import com.wmods.wppenhacer.BuildConfig
import com.wmods.wppenhacer.xposed.utils.Utils
import com.wmods.wppenhacer.xposed.utils.YukiLog

/** Calls the module's backend from WhatsApp. */
object WaeModule {

    private val uri = "content://${BuildConfig.APPLICATION_ID}.preferences".toUri()
    private val main = Handler(Looper.getMainLooper())

    /**
     * Calls the module directly, or through the system bridge when WhatsApp cannot see the
     * module package. Blocking: call it off the main thread for slow methods.
     */
    fun call(context: Context, method: String, extras: Bundle? = null): Bundle? {
        val resolver = context.contentResolver
        return runCatching { resolver.call(uri, method, null, extras) }.getOrNull()
            ?: runCatching {
                resolver.call(Settings.System.CONTENT_URI, "WaEnhancer", method, extras)
            }.onFailure { YukiLog.log(it) }.getOrNull()
    }

    /** Runs [method] in the background and hands the result back on the main thread. */
    fun callAsync(context: Context, method: String, extras: Bundle? = null, onResult: (Bundle?) -> Unit) {
        Utils.executor.execute {
            val result = call(context, method, extras)
            main.post { onResult(result) }
        }
    }
}
