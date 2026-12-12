package com.wmods.wppenhacer.xposed.features.others.settings

import android.app.Activity
import android.net.Uri
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.Toast
import com.wmods.wppenhacer.R
import com.wmods.wppenhacer.provider.ModuleBackend
import com.wmods.wppenhacer.utils.WhatsAppContactPickerLauncher
import com.wmods.wppenhacer.xposed.core.components.AlertDialogWpp
import com.wmods.wppenhacer.xposed.utils.Utils
import java.io.File
import java.io.StringWriter
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult

/**
 * Options that had their own editor in the module app (folders, files, contacts, themes,
 * root tools), rebuilt with WhatsApp dialogs and pickers.
 */
class WaeSpecialPrefs(private val activity: Activity, private val nav: WaeNav) {

    private fun string(res: Int, vararg args: Any) = activity.getString(res, *args)

    fun summary(pref: WaePref): CharSequence? {
        val key = pref.key ?: return null
        return when (pref.tag) {
            "FileSelectPreference" -> WaePrefStore.getString(key, pref.defaultValue)
                ?.takeIf { it.isNotEmpty() } ?: pref.summary

            "FileReaderPreference" -> if (WaePrefStore.getString(key, null)?.trim()?.startsWith("<") == true) {
                string(R.string.wae_keybox_loaded)
            } else pref.summary

            "ThemePreference" -> WaePrefStore.getString(key, null)?.takeIf { it.isNotEmpty() }
                ?: string(R.string.wae_theme_default)

            "ContactPickerPreference" -> {
                val count = contacts(key).size
                if (count > 0) pref.summaryOn?.toString()?.let { String.format(it, count) }
                else pref.summaryOff
            }

            else -> when (key) {
                "call_recording_settings" -> string(
                    if (WaePrefStore.getBoolean("call_recording_use_root", false)) R.string.root_mode
                    else R.string.non_root_mode
                )

                else -> null
            }
        }
    }

    fun open(page: WaeSettingsPage, pref: WaePref): Boolean {
        val key = pref.key ?: return false
        when (pref.tag) {
            "FileSelectPreference" -> if (pref.directory) pickDirectory(page, pref) else pickImage(page, pref)
            "FileReaderPreference" -> pickXml(page, pref)
            "ThemePreference" -> nav.withStorage {
                nav.openPage(WaeSettingsHost.PAGE_THEMES, pref.title ?: string(R.string.theme_manager))
            }

            "ContactPickerPreference" -> pickContacts(page, key)
            else -> when (key) {
                "call_recording_settings" -> chooseRecordingMode(page)
                "restore_stickers" -> WaeStickers(activity, page).start()
                else -> return false
            }
        }
        return true
    }

    // ---- folders and files -------------------------------------------------------------

    private fun pickDirectory(page: WaeSettingsPage, pref: WaePref) {
        val key = pref.key ?: return
        val root = android.os.Environment.getExternalStorageDirectory().absolutePath
        val choices = listOfNotNull(
            pref.defaultValue,
            "$root/Download",
            "$root/Download/WaEnhancer",
            "$root/Music/WaEnhancer/Recordings",
            "$root/Documents",
            "$root/DCIM",
        ).map { it.replace("/sdcard", root) }.distinct()

        val quick = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, page.dp(12f), 0, 0)
        }
        lateinit var input: android.widget.EditText
        for (path in choices) {
            quick.addView(page.newText(false).apply {
                text = path.removePrefix("$root/")
                setPadding(0, page.dp(10f), 0, page.dp(10f))
                setOnClickListener { input.setText(path) }
            })
        }
        nav.withStorage {
            input = page.showInputDialog(
                pref.title, null, WaePrefStore.getString(key, pref.defaultValue), extra = quick,
            ) { value ->
                val path = value.trim().trimEnd('/')
                if (path.isEmpty()) return@showInputDialog
                val dir = File(path)
                if (!WaeFiles.exists(dir) && !WaeFiles.mkdirs(dir)) {
                    Toast.makeText(activity, R.string.wae_folder_failed, Toast.LENGTH_LONG).show()
                    return@showInputDialog
                }
                if (page.save(key, path)) page.refresh()
            }
        }
    }

    private fun pickImage(page: WaeSettingsPage, pref: WaePref) {
        val key = pref.key ?: return
        val mime = pref.entryValues?.firstOrNull()?.toString() ?: "image/*"
        nav.withStorage {
            WaeResults.pickDocument(activity, arrayOf(mime)) { uri ->
                Utils.executor.execute {
                    val ext = activity.contentResolver.getType(uri)?.substringAfter('/') ?: "jpg"
                    val target = File(WaeFiles.files, "$key.$ext")
                    val ok = runCatching {
                        activity.contentResolver.openInputStream(uri)!!.use { WaeFiles.write(target, it) }
                    }.getOrDefault(false)
                    activity.runOnUiThread {
                        if (!ok) {
                            Toast.makeText(activity, R.string.wae_file_failed, Toast.LENGTH_LONG).show()
                        } else if (page.save(key, target.absolutePath)) {
                            page.refresh()
                        }
                    }
                }
            }
        }
    }

    private fun pickXml(page: WaeSettingsPage, pref: WaePref) {
        val key = pref.key ?: return
        WaeResults.pickDocument(activity, arrayOf("text/xml", "application/xml")) { uri ->
            Utils.executor.execute {
                val content = runCatching { normalizeXml(uri) }
                activity.runOnUiThread {
                    content.onSuccess { xml ->
                        if (page.save(key, xml)) page.refresh()
                    }.onFailure {
                        Toast.makeText(activity, it.message, Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    private fun normalizeXml(uri: Uri): String = activity.contentResolver.openInputStream(uri)!!.use { input ->
        val factory = DocumentBuilderFactory.newInstance().apply { isExpandEntityReferences = false }
        val doc = factory.newDocumentBuilder().parse(input)
        doc.documentElement.normalize()
        StringWriter().also { writer ->
            TransformerFactory.newInstance().newTransformer().transform(DOMSource(doc), StreamResult(writer))
        }.toString()
    }

    // ---- contacts ----------------------------------------------------------------------

    private fun contacts(key: String): ArrayList<String> {
        val raw = WaePrefStore.getString(key, "").orEmpty()
        if (raw.length <= 2) return arrayListOf()
        return ArrayList(raw.substring(1, raw.length - 1).split(", ").map(String::trim).filter { it.isNotEmpty() })
    }

    private fun pickContacts(page: WaeSettingsPage, key: String) {
        val intent = runCatching {
            WhatsAppContactPickerLauncher.createPickerIntent(activity, activity.packageName, key, contacts(key))
        }.getOrElse {
            Toast.makeText(activity, it.message, Toast.LENGTH_SHORT).show()
            return
        }
        WaeResults.start(activity, intent) { code, data ->
            if (code != Activity.RESULT_OK || data == null) return@start
            val selected = data.getStringArrayListExtra("contacts") ?: arrayListOf()
            if (page.save(key, selected.toString())) page.refresh()
        }
    }

    // ---- call recording ----------------------------------------------------------------

    private fun chooseRecordingMode(page: WaeSettingsPage) {
        val useRoot = WaePrefStore.getBoolean("call_recording_use_root", false)
        val labels = listOf(
            "${string(R.string.root_mode)}\n${string(R.string.root_mode_description)}",
            "${string(R.string.non_root_mode)}\n${string(R.string.non_root_mode_description)}",
        )
        page.showChoiceDialog(
            string(R.string.select_recording_mode), string(R.string.recording_mode_description),
            labels, if (useRoot) 0 else 1,
        ) { index ->
            if (index == 1) {
                if (page.save("call_recording_use_root", false)) {
                    Toast.makeText(activity, R.string.non_root_mode_enabled, Toast.LENGTH_SHORT).show()
                    page.refresh()
                }
                return@showChoiceDialog
            }
            Toast.makeText(activity, R.string.wae_checking_root, Toast.LENGTH_SHORT).show()
            WaeModule.callAsync(activity, ModuleBackend.CHECK_ROOT) { result ->
                val granted = result?.getBoolean(ModuleBackend.KEY_OK, false) == true
                page.save("call_recording_use_root", granted)
                Toast.makeText(
                    activity,
                    if (granted) R.string.root_access_granted else R.string.root_access_denied,
                    Toast.LENGTH_LONG,
                ).show()
                page.refresh()
            }
        }
    }
}

/** Restores saved stickers to Favorites, done by the module with root. */
private class WaeStickers(private val activity: Activity, private val page: WaeSettingsPage) {

    private fun failed(result: Bundle?) {
        val error = result?.getString(ModuleBackend.KEY_ERROR) ?: activity.getString(R.string.wae_module_unreachable)
        Toast.makeText(activity, activity.getString(R.string.restore_stickers_failed, error), Toast.LENGTH_LONG).show()
    }

    fun start() {
        Toast.makeText(activity, R.string.restore_stickers_loading, Toast.LENGTH_SHORT).show()
        WaeModule.callAsync(activity, ModuleBackend.STICKER_TARGETS) { result ->
            if (result == null || result.containsKey(ModuleBackend.KEY_ERROR)) return@callAsync failed(result)
            if (!result.getBoolean(ModuleBackend.KEY_OK, false)) {
                Toast.makeText(activity, R.string.restore_stickers_no_root, Toast.LENGTH_LONG).show()
                return@callAsync
            }
            @Suppress("DEPRECATION")
            val targets = result.getParcelableArrayList<Bundle>(ModuleBackend.KEY_TARGETS).orEmpty()
                .filter { it.getString("packageName") == activity.packageName }
            when {
                targets.isEmpty() -> Toast.makeText(activity, R.string.restore_stickers_not_found, Toast.LENGTH_LONG).show()
                targets.size == 1 -> preview(targets[0])
                else -> {
                    val labels = targets.map { target ->
                        buildString {
                            append(
                                target.getString("name")
                                    ?: target.getString("accountId")?.let { activity.getString(R.string.restore_stickers_account, it) }
                                    ?: activity.getString(R.string.restore_stickers_main_account)
                            )
                            target.getString("phone")?.let { append(" · ").append(it) }
                            if (target.getBoolean("isActive")) append(' ').append(activity.getString(R.string.restore_stickers_active))
                        }
                    }
                    page.showChoiceDialog(activity.getString(R.string.restore_stickers_choose_account), null, labels, -1) {
                        preview(targets[it])
                    }
                }
            }
        }
    }

    private fun preview(target: Bundle) {
        val extras = Bundle().apply { putBundle(ModuleBackend.KEY_TARGETS, target) }
        WaeModule.callAsync(activity, ModuleBackend.STICKER_PREVIEW, extras) { result ->
            if (result?.getBoolean(ModuleBackend.KEY_OK, false) != true) return@callAsync failed(result)
            val toRestore = result.getInt(ModuleBackend.KEY_TO_RESTORE)
            if (toRestore == 0) {
                AlertDialogWpp(activity)
                    .setTitle(activity.getString(R.string.restore_stickers))
                    .setMessage(activity.getString(R.string.restore_stickers_nothing))
                    .setPositiveButton(activity.getString(android.R.string.ok), null)
                    .show()
                return@callAsync
            }
            val message = activity.getString(
                R.string.restore_stickers_preview, toRestore,
                result.getInt(ModuleBackend.KEY_TOTAL), result.getInt(ModuleBackend.KEY_STARRED),
            ) + "\n\n" + activity.getString(R.string.restore_stickers_warning) +
                    "\n\n" + activity.getString(R.string.wae_stickers_restart)
            AlertDialogWpp(activity)
                .setTitle(activity.getString(R.string.restore_stickers))
                .setMessage(message)
                .setNegativeButton(activity.getString(android.R.string.cancel), null)
                .setPositiveButton(activity.getString(R.string.restore_stickers_confirm)) { _, _ ->
                    // The module stops WhatsApp, restores, then opens it again.
                    WaeModule.callAsync(activity, ModuleBackend.STICKER_RESTORE, extras) { done ->
                        if (done?.getBoolean(ModuleBackend.KEY_OK, false) != true) failed(done)
                    }
                }
                .show()
        }
    }
}
