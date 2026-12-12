package com.wmods.wppenhacer.xposed.features.others.settings

import android.app.Activity
import android.content.Context
import com.wmods.wppenhacer.R
import com.wmods.wppenhacer.xposed.core.components.AlertDialogWpp
import java.io.File

/**
 * Crash reports, kept in WhatsApp's own storage and shown in WhatsApp on the next start,
 * instead of in a screen of the module app.
 */
object WaeCrash {

    private fun file(context: Context) = File(context.filesDir, "wae_crash_report.txt")
    private fun seenMarker(context: Context) = File(context.filesDir, "wae_crash_report.seen")

    /** Called from the crash handler: must be quick and must not throw. */
    fun save(context: Context, report: String) {
        runCatching {
            file(context).writeText(report)
            seenMarker(context).delete()
        }
    }

    fun lastReport(context: Context): String? =
        runCatching { file(context).takeIf { it.isFile }?.readText() }.getOrNull()

    fun clear(context: Context) {
        file(context).delete()
        seenMarker(context).delete()
    }

    /** Offers the report once, on the first screen after a crash. */
    fun offer(activity: Activity) {
        val report = lastReport(activity) ?: return
        val marker = seenMarker(activity)
        if (marker.exists()) return
        runCatching { marker.createNewFile() }
        runCatching {
            AlertDialogWpp(activity)
                .setTitle(activity.getString(R.string.whatsapp_crash_report))
                .setMessage(activity.getString(R.string.wae_crash_offer))
                .setNegativeButton(activity.getString(R.string.close), null)
                .setPositiveButton(activity.getString(R.string.wae_crash_view)) { _, _ ->
                    WaeSettingsHost.open(activity, WaeSettingsHost.PAGE_CRASH, activity.getString(R.string.whatsapp_crash_report))
                }
                .show()
        }
    }
}
