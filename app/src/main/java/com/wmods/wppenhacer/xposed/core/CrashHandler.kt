package com.wmods.wppenhacer.xposed.core

import android.app.Application
import android.os.Build
import android.os.Looper
import android.util.Log
import com.wmods.wppenhacer.BuildConfig
import com.wmods.wppenhacer.R
import com.wmods.wppenhacer.xposed.features.others.settings.WaeCrash
import com.wmods.wppenhacer.xposed.utils.YukiLog

internal object CrashHandler {
    private var installed = false

    fun install(application: Application, whatsAppVersion: String) {
        if (installed) return
        installed = true

        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                YukiLog.log(throwable)
                val isMainThread = Looper.getMainLooper().thread == thread
                if (isMainThread || throwable is Error) {
                    // Shown in WhatsApp on the next start: the module app has no screens.
                    WaeCrash.save(
                        application,
                        buildCrashInfo(application, whatsAppVersion) + "\n\n" + Log.getStackTraceString(throwable)
                    )
                }
            } catch (e: Throwable) {
                YukiLog.log(e)
            } finally {
                previousHandler?.uncaughtException(thread, throwable) ?: Runtime.getRuntime().exit(2)
            }
        }
    }

    private fun buildCrashInfo(application: Application, whatsAppVersion: String): String {
        val androidVersion = "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
        val deviceModel = listOf(Build.MANUFACTURER, Build.MODEL)
            .filter { it.isNotBlank() }
            .joinToString(" ")

        return listOf(
            "${application.getString(R.string.whatsapp_version)}: $whatsAppVersion",
            "${application.getString(R.string.whatsapp_package)}: ${application.packageName}",
            "${application.getString(R.string.wae_version)}: ${BuildConfig.VERSION_NAME}",
            "${application.getString(R.string.crash_android_version)}: $androidVersion",
            "${application.getString(R.string.device_model)}: $deviceModel"
        ).joinToString("\n")
    }
}
