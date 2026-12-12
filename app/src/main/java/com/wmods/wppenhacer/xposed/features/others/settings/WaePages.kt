package com.wmods.wppenhacer.xposed.features.others.settings

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.text.format.DateUtils
import android.text.format.Formatter
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Toast
import com.wmods.wppenhacer.BuildConfig
import com.wmods.wppenhacer.R
import com.wmods.wppenhacer.provider.ModuleBackend
import com.wmods.wppenhacer.utils.FeatureCatalog
import com.wmods.wppenhacer.xposed.core.components.AlertDialogWpp
import com.wmods.wppenhacer.xposed.utils.Utils
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Builds the pages that are not plain option lists. */
class WaePages(
    private val activity: Activity,
    private val page: WaeSettingsPage,
    private val nav: WaeNav,
    private val host: Host,
) {
    /** What the pages need from the activity around them. */
    interface Host {
        fun askRestart()

        /** Adds an action to the toolbar; false when the toolbar takes no actions. */
        fun addToolbarAction(icon: Int, title: CharSequence, onClick: () -> Unit): Boolean
    }

    private val main = Handler(Looper.getMainLooper())
    private fun s(res: Int, vararg args: Any) = activity.getString(res, *args)
    private fun toast(text: CharSequence) = Toast.makeText(activity, text, Toast.LENGTH_LONG).show()

    // ---- home --------------------------------------------------------------------------

    fun root(searchInToolbar: Boolean) {
        if (!searchInToolbar) {
            page.addNavRow(R.drawable.ic_wae_search, s(R.string.wae_search), s(R.string.search_features_hint)) {
                nav.openPage(WaeSettingsHost.PAGE_SEARCH, s(R.string.wae_search))
            }
        }
        page.addNavRow(R.drawable.ic_wae_general, s(R.string.general), s(R.string.wae_general_sum)) {
            nav.openPage(WaeSettingsHost.PAGE_GENERAL, s(R.string.general))
        }
        page.addNavRow(R.drawable.ic_wae_privacy, s(R.string.privacy), s(R.string.wae_privacy_sum)) {
            nav.openPage(WaeSettingsHost.PAGE_PRIVACY, s(R.string.privacy))
        }
        page.addNavRow(R.drawable.ic_wae_media, s(R.string.media), s(R.string.wae_media_sum)) {
            nav.openPage(WaeSettingsHost.PAGE_MEDIA, s(R.string.media))
        }
        page.addNavRow(R.drawable.ic_wae_custom, s(R.string.perso), s(R.string.wae_custom_sum)) {
            nav.openPage(WaeSettingsHost.PAGE_CUSTOM, s(R.string.perso))
        }
        page.addNavRow(R.drawable.ic_wae_mic, s(R.string.wae_recordings), s(R.string.wae_recordings_sum)) {
            nav.withStorage { nav.openPage(WaeSettingsHost.PAGE_RECORDINGS, s(R.string.wae_recordings)) }
        }
        page.addDivider()
        page.addNavRow(R.drawable.ic_wae_backup, s(R.string.wae_backup), s(R.string.wae_backup_sum)) {
            nav.openPage(WaeSettingsHost.PAGE_BACKUP, s(R.string.wae_backup))
        }
        page.addNavRow(R.drawable.ic_wae_restart, s(R.string.wae_restart), s(R.string.wae_restart_sum)) {
            WaePrefStore.clearPendingRestart()
            Utils.doRestart(activity)
        }
        page.addNavRow(R.drawable.ic_wae_info, s(R.string.wae_about), s(R.string.version_s, BuildConfig.VERSION_NAME)) {
            nav.openPage(WaeSettingsHost.PAGE_ABOUT, s(R.string.wae_about))
        }
    }

    // ---- search ------------------------------------------------------------------------

    private class Action(val icon: Int, val title: String, val summary: String?, val tags: String, val run: () -> Unit)

    private fun actions() = listOf(
        Action(R.drawable.ic_wae_mic, s(R.string.wae_recordings), s(R.string.wae_recordings_sum), "call record audio") {
            nav.withStorage { nav.openPage(WaeSettingsHost.PAGE_RECORDINGS, s(R.string.wae_recordings)) }
        },
        Action(R.drawable.ic_wae_backup, s(R.string.wae_backup), s(R.string.wae_backup_sum), "export import reset json") {
            nav.openPage(WaeSettingsHost.PAGE_BACKUP, s(R.string.wae_backup))
        },
        Action(R.drawable.ic_wae_restart, s(R.string.wae_restart), s(R.string.wae_restart_sum), "reboot apply") {
            Utils.doRestart(activity)
        },
        Action(R.drawable.ic_wae_info, s(R.string.wae_about), null, "version update telegram github license contributors") {
            nav.openPage(WaeSettingsHost.PAGE_ABOUT, s(R.string.wae_about))
        },
        Action(R.drawable.ic_wae_custom, s(R.string.theme_manager), null, "css theme") {
            nav.withStorage { nav.openPage(WaeSettingsHost.PAGE_THEMES, s(R.string.theme_manager)) }
        },
    )

    private val tags: Map<String, String> by lazy {
        runCatching {
            FeatureCatalog.getAllFeatures(activity).associate { it.key to it.searchTags.joinToString(" ") }
        }.getOrDefault(emptyMap())
    }

    fun search(query: String) {
        page.clear()
        val tokens = FeatureCatalog.tokenize(query)
        if (tokens.isEmpty()) {
            page.addNote(s(R.string.search_start_typing), centered = true)
            return
        }
        fun matches(vararg fields: CharSequence?): Int? {
            val folded = fields.map { FeatureCatalog.fold(it?.toString().orEmpty()) }
            var score = 0
            for (token in tokens) {
                val title = folded[0]
                score += when {
                    title.startsWith(token) -> 120
                    title.split(' ').any { it.startsWith(token) } -> 90
                    title.contains(token) -> 60
                    folded.drop(1).any { it.contains(token) } -> 25
                    else -> return null
                }
            }
            return score
        }

        val actionHits = actions().mapNotNull { action ->
            matches(action.title, action.summary, action.tags)?.let { action to it }
        }.sortedByDescending { it.second }.map { it.first }

        val prefHits = WaePrefIndex.all(activity).mapNotNull { entry ->
            val pref = entry.pref
            val score = matches(
                pref.title, pref.summary, tags[pref.key], entry.path.joinToString(" "),
                pref.entries?.joinToString(" ")
            ) ?: return@mapNotNull null
            entry to score
        }.sortedByDescending { it.second }.take(80).map { it.first }

        if (actionHits.isEmpty() && prefHits.isEmpty()) {
            page.addNote(s(R.string.search_no_results), centered = true)
            return
        }
        if (actionHits.isNotEmpty()) {
            page.addHeader(s(R.string.app_name))
            actionHits.forEach { action ->
                page.addNavRow(action.icon, action.title, action.summary) { action.run() }
            }
        }
        // Group by page, keeping the order of the best match of each page.
        val groups = LinkedHashMap<String, MutableList<WaePref>>()
        for (entry in prefHits) {
            groups.getOrPut(entry.path.joinToString(" › ")) { mutableListOf() } += entry.pref
        }
        if (actionHits.isNotEmpty() && groups.isNotEmpty()) page.addDivider()
        page.addSearchResults(groups.map { it.key to it.value }, tokens)
    }

    // ---- backup ------------------------------------------------------------------------

    fun backup() {
        page.addNavRow(R.drawable.ic_wae_upload, s(R.string.wae_export), s(R.string.wae_export_sum)) {
            val date = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
            WaeResults.createDocument(activity, "wpp_enhacer_configs_$date.json", "application/json") { uri ->
                val text = WaeConfigFile.encode(WaePrefStore.snapshot())
                val ok = runCatching {
                    activity.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray()) }
                }.isSuccess
                toast(s(if (ok) R.string.configs_saved else R.string.wae_file_failed))
            }
        }
        page.addNavRow(R.drawable.ic_wae_download, s(R.string.wae_import), s(R.string.wae_import_sum)) {
            WaeResults.pickDocument(activity, arrayOf("application/json", "text/plain", "application/octet-stream")) { uri ->
                Utils.executor.execute {
                    val entries = runCatching {
                        val text = activity.contentResolver.openInputStream(uri)!!.use { it.bufferedReader().readText() }
                        WaeConfigFile.decode(text)
                    }
                    val ok = entries.getOrNull()?.let { WaePrefStore.replaceAll(activity, it) } == true
                    main.post {
                        if (ok) {
                            toast(s(R.string.configs_imported))
                            host.askRestart()
                        } else {
                            toast(entries.exceptionOrNull()?.message ?: s(R.string.wae_save_failed))
                        }
                    }
                }
            }
        }
        page.addNavRow(R.drawable.ic_wae_delete, s(R.string.reset_settings), s(R.string.wae_reset_sum)) {
            AlertDialogWpp(activity)
                .setTitle(s(R.string.reset_settings))
                .setMessage(s(R.string.wae_reset_confirm))
                .setNegativeButton(s(android.R.string.cancel), null)
                .setPositiveButton(s(R.string.wae_reset)) { _, _ ->
                    Utils.executor.execute {
                        val ok = WaePrefStore.replaceAll(activity, emptyMap())
                        main.post {
                            toast(s(if (ok) R.string.configs_reset else R.string.wae_save_failed))
                            if (ok) host.askRestart()
                        }
                    }
                }
                .show()
        }
        page.addNote(s(R.string.wae_backup_note))
    }

    // ---- about -------------------------------------------------------------------------

    private fun isSupported(version: String?, list: Array<String>) =
        version != null && list.any { version.startsWith(it.replace(".xx", "")) }

    private fun openLink(url: String) = runCatching {
        activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }

    fun about() {
        val waVersion = runCatching {
            activity.packageManager.getPackageInfo(activity.packageName, 0).versionName
        }.getOrNull()
        val isBusiness = activity.packageName.endsWith(".w4b")
        val supported = activity.resources.getStringArray(
            if (isBusiness) R.array.supported_versions_business else R.array.supported_versions_wpp
        )

        page.addNavRow(R.drawable.ic_wae_entry, s(R.string.app_name), s(R.string.version_s, BuildConfig.VERSION_NAME)) {}
        page.addNavRow(
            R.drawable.ic_wae_info, s(if (isBusiness) R.string.wae_whatsapp_business else R.string.wae_whatsapp),
            s(if (isSupported(waVersion, supported)) R.string.wae_version_supported else R.string.wae_version_untested, waVersion ?: "?"),
        ) {}
        val update = page.addNavRow(R.drawable.ic_wae_download, s(R.string.wae_updates), s(R.string.wae_update_checking)) {
            openLink("https://github.com/Waenhancer-Dev/WaEnhancer/releases")
        }
        checkUpdate { text -> update.setSummary(text) }
        val storage = page.addNavRow(R.drawable.ic_wae_folder, s(R.string.wae_storage_access), s(R.string.wae_update_checking)) {
            nav.withStorage { toast(s(R.string.wae_storage_granted)) }
        }
        page.onRefresh = {
            WaeModule.callAsync(activity, ModuleBackend.STATUS) { result ->
                storage.setSummary(
                    when {
                        result == null -> s(R.string.wae_module_unreachable)
                        result.getBoolean(ModuleBackend.KEY_STORAGE) -> s(R.string.wae_storage_granted)
                        else -> s(R.string.wae_storage_missing)
                    }
                )
            }
        }
        WaeCrash.lastReport(activity)?.let {
            page.addNavRow(R.drawable.ic_wae_warning, s(R.string.whatsapp_crash_report), s(R.string.wae_crash_sum)) {
                nav.openPage(WaeSettingsHost.PAGE_CRASH, s(R.string.whatsapp_crash_report))
            }
        }

        page.addDivider()
        page.addHeader(s(R.string.wae_links))
        page.addNavRow(R.drawable.ic_wae_open, "Telegram", "t.me/waenhancer") { openLink("https://t.me/waenhancer") }
        page.addNavRow(R.drawable.ic_wae_open, "GitHub", "Waenhancer-Dev/WaEnhancer") {
            openLink("https://github.com/Waenhancer-Dev/WaEnhancer")
        }

        page.addDivider()
        page.addHeader(s(R.string.wae_device))
        page.buildRow(null, s(R.string.device_model), "${Build.MANUFACTURER} ${Build.MODEL}".trim())
        page.buildRow(null, s(R.string.crash_android_version), "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        page.buildRow(null, s(R.string.wae_supported_versions), supported.joinToString(", "))

        page.addDivider()
        page.addHeader(s(R.string.contributors))
        CONTRIBUTORS.forEach { name ->
            page.addNavRow(null, name, "github.com/$name") { openLink("https://github.com/$name") }
        }

        page.addDivider()
        page.addHeader(s(R.string.license))
        page.addNote(s(R.string.license_desc))
    }

    private fun checkUpdate(onResult: (String) -> Unit) {
        Utils.executor.execute {
            val text = runCatching {
                val client = OkHttpClient.Builder()
                    .connectTimeout(10, TimeUnit.SECONDS)
                    .readTimeout(10, TimeUnit.SECONDS)
                    .build()
                val request = Request.Builder()
                    .url("https://api.github.com/repos/Waenhancer-Dev/WaEnhancer/releases/latest")
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@runCatching s(R.string.update_check_failed)
                    val tag = JSONObject(response.body.string()).optString("tag_name", "")
                    val hash = tag.split("-").getOrNull(1)?.trim().orEmpty()
                    if (hash.isNotEmpty() && !BuildConfig.VERSION_NAME.lowercase().contains(hash.lowercase())) {
                        s(R.string.update_available_summary, tag)
                    } else {
                        s(R.string.up_to_date)
                    }
                }
            }.getOrElse { s(R.string.update_check_failed) }
            main.post { onResult(text) }
        }
    }

    // ---- crash report ------------------------------------------------------------------

    fun crash() {
        val report = WaeCrash.lastReport(activity)
        if (report == null) {
            page.addNote(s(R.string.wae_crash_none), centered = true)
            return
        }
        page.addNavRow(R.drawable.ic_wae_share, s(R.string.share), null) { shareText(report) }
        page.addNavRow(R.drawable.ic_wae_copy, s(R.string.wae_copy), null) {
            val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText(s(R.string.whatsapp_crash_report), report))
            Toast.makeText(activity, R.string.copied_to_clipboard, Toast.LENGTH_SHORT).show()
        }
        page.addNavRow(R.drawable.ic_wae_delete, s(R.string.delete), null) {
            WaeCrash.clear(activity)
            activity.finish()
        }
        page.addDivider()
        page.addNote(report).apply {
            typeface = Typeface.MONOSPACE
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextIsSelectable(true)
        }
    }

    private fun shareText(text: String) {
        val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        runCatching { activity.startActivity(Intent.createChooser(intent, s(R.string.share))) }
    }

    // ---- call recordings ---------------------------------------------------------------

    private class Recording(val file: File, val contact: String, val date: Long) {
        var duration = 0L
        var size = 0L
    }

    private val audio = setOf("wav", "mp3", "aac", "m4a", "ogg", "opus")
    private val namePattern = Regex("Call_([+\\w\\s]+)_(\\d{8})_(\\d{6})\\.\\w+")

    private fun recordingDirs(): List<File> {
        val external = android.os.Environment.getExternalStorageDirectory()
        val configured = WaePrefStore.getString("call_recording_path", null)
        return listOfNotNull(
            File(external, "Download/WA Call Recordings"),
            configured?.takeIf { it.isNotEmpty() }?.let { File(it, "WA Call Recordings") },
            configured?.takeIf { it.isNotEmpty() }?.let { File(it) },
            File(external, "WA Call Recordings"),
            File(external, "Android/data/${activity.packageName}/files/Recordings"),
            File(external, "Music/WaEnhancer/Recordings"),
        ).distinctBy { it.absolutePath }
    }

    private fun collect(dir: File, into: MutableList<File>, depth: Int = 0) {
        if (depth > 3) return
        for (file in WaeFiles.list(dir)) {
            if (file.extension.lowercase() in audio) into += file
            else if (file.extension.isEmpty()) collect(file, into, depth + 1)
        }
    }

    private fun parse(file: File): Recording {
        val match = namePattern.matchEntire(file.name)
        val date = match?.let {
            runCatching {
                SimpleDateFormat("yyyyMMddHHmmss", Locale.US).parse(it.groupValues[2] + it.groupValues[3])?.time
            }.getOrNull()
        } ?: 0L
        return Recording(file, match?.groupValues?.get(1)?.trim() ?: file.nameWithoutExtension, date)
    }

    private fun measure(recording: Recording) {
        WaeFiles.open(recording.file, false)?.use { pfd ->
            recording.size = pfd.statSize
            runCatching {
                MediaMetadataRetriever().use { retriever ->
                    retriever.setDataSource(pfd.fileDescriptor)
                    recording.duration = retriever
                        .extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                }
            }
        }
    }

    fun recordings() {
        page.addNote(s(R.string.wae_loading), centered = true)
        Utils.executor.execute {
            val files = mutableListOf<File>()
            recordingDirs().forEach { collect(it, files) }
            val recordings = files.distinctBy { it.absolutePath }.map(::parse)
                .sortedByDescending { it.date }
            recordings.forEach(::measure)
            main.post { showRecordings(recordings) }
        }
    }

    private fun showRecordings(recordings: List<Recording>) {
        page.clear()
        if (recordings.isEmpty()) {
            page.addNote(s(R.string.no_recordings_found), centered = true)
            return
        }
        page.addHeader(s(R.string.recording_count, recordings.size))
        for (recording in recordings) {
            val parts = listOfNotNull(
                recording.date.takeIf { it > 0 }?.let {
                    DateUtils.formatDateTime(
                        activity, it,
                        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH
                    )
                },
                recording.duration.takeIf { it > 0 }?.let { DateUtils.formatElapsedTime(it / 1000) },
                recording.size.takeIf { it > 0 }?.let { Formatter.formatShortFileSize(activity, it) },
            )
            val more = page.newIcon(R.drawable.ic_wae_play, page.style.accent)
            page.addNavRow(
                R.drawable.ic_wae_mic, recording.contact, parts.joinToString(" · "), more,
                onLongClick = { recordingActions(recording) },
            ) { play(recording) }
        }
    }

    private fun recordingActions(recording: Recording) {
        page.showChoiceDialog(recording.contact, null, listOf(s(R.string.play), s(R.string.share), s(R.string.delete)), -1) {
            when (it) {
                0 -> play(recording)
                1 -> shareRecording(recording)
                2 -> deleteRecording(recording)
            }
        }
    }

    private fun shareRecording(recording: Recording) {
        val extras = Bundle().apply {
            putString(ModuleBackend.KEY_PATH, recording.file.absolutePath)
            putString(ModuleBackend.KEY_PACKAGE, activity.packageName)
        }
        WaeModule.callAsync(activity, ModuleBackend.SHARE_URI, extras) { result ->
            val uri = result?.getString(ModuleBackend.KEY_URI)?.let(Uri::parse)
                ?: return@callAsync toast(s(R.string.wae_module_unreachable))
            val intent = Intent(Intent.ACTION_SEND)
                .setType("audio/*")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            runCatching { activity.startActivity(Intent.createChooser(intent, s(R.string.share_recording))) }
        }
    }

    private fun deleteRecording(recording: Recording) {
        AlertDialogWpp(activity)
            .setMessage(s(R.string.delete_confirmation))
            .setNegativeButton(s(android.R.string.cancel), null)
            .setPositiveButton(s(R.string.delete)) { _, _ ->
                val extras = Bundle().apply { putString(ModuleBackend.KEY_PATH, recording.file.absolutePath) }
                WaeModule.callAsync(activity, ModuleBackend.DELETE_FILE, extras) { result ->
                    if (result?.getBoolean(ModuleBackend.KEY_OK, false) == true) recordings()
                    else toast(s(R.string.wae_file_failed))
                }
            }
            .show()
    }

    private fun play(recording: Recording) {
        val pfd = WaeFiles.open(recording.file, false) ?: return toast(s(R.string.wae_file_failed))
        val player = MediaPlayer()
        runCatching {
            player.setDataSource(pfd.fileDescriptor)
            player.prepare()
        }.onFailure {
            player.release()
            pfd.close()
            return toast(it.message ?: s(R.string.wae_file_failed))
        }

        val time = page.newText(false).apply { gravity = Gravity.CENTER }
        val seek = SeekBar(activity).apply {
            max = player.duration.coerceAtLeast(1)
            progressTintList = android.content.res.ColorStateList.valueOf(page.style.accent)
            thumbTintList = android.content.res.ColorStateList.valueOf(page.style.accent)
            setPadding(page.dp(8f), page.dp(16f), page.dp(8f), page.dp(8f))
        }
        val button = page.newIcon(R.drawable.ic_wae_pause, page.style.accent)
        fun label() {
            time.text = "${DateUtils.formatElapsedTime(player.currentPosition / 1000L)} / " +
                    DateUtils.formatElapsedTime(player.duration / 1000L)
        }

        val ticker = object : Runnable {
            override fun run() {
                runCatching {
                    seek.progress = player.currentPosition
                    label()
                }
                main.postDelayed(this, 250)
            }
        }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) player.seekTo(progress)
            }

            override fun onStartTrackingTouch(bar: SeekBar) = Unit
            override fun onStopTrackingTouch(bar: SeekBar) = Unit
        })
        button.setOnClickListener {
            if (player.isPlaying) player.pause() else player.start()
            button.setImageResource(if (player.isPlaying) R.drawable.ic_wae_pause else R.drawable.ic_wae_play)
        }
        player.setOnCompletionListener { button.setImageResource(R.drawable.ic_wae_play) }

        val body = page.dialogBody().apply {
            addView(seek)
            addView(LinearLayout(activity).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(button, LinearLayout.LayoutParams(page.dp(48f), page.dp(48f)))
                addView(time, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            })
        }
        val dialog = AlertDialogWpp(activity)
            .setTitle(recording.contact)
            .setView(body)
            .setNegativeButton(s(R.string.share)) { _, _ -> shareRecording(recording) }
            .setPositiveButton(s(R.string.close), null)
        val shown = dialog.create()
        shown.setOnDismissListener {
            main.removeCallbacks(ticker)
            runCatching { player.stop() }
            player.release()
            pfd.close()
        }
        shown.show()
        player.start()
        main.post(ticker)
    }

    // ---- themes ------------------------------------------------------------------------

    fun themes() {
        page.onRefresh = { buildThemes() }
        buildThemes()
    }

    private fun buildThemes() {
        page.clear()
        page.addNavRow(R.drawable.ic_wae_add, s(R.string.create_new_theme), null) {
            page.showInputDialog(s(R.string.new_theme_name), null, "") { name ->
                val clean = name.trim().replace('/', '_')
                if (clean.isEmpty()) return@showInputDialog
                val dir = File(WaeFiles.themes, clean)
                if (WaeFiles.mkdirs(dir) || WaeFiles.exists(dir)) {
                    WaeFiles.writeText(File(dir, "style.css"), "/* author: */\n")
                    nav.openPage(WaeSettingsHost.PAGE_THEME_EDIT, clean, mapOf(WaeSettingsHost.EXTRA_FOLDER to clean))
                } else toast(s(R.string.wae_folder_failed))
            }
        }
        page.addNavRow(R.drawable.ic_wae_download, s(R.string.import_theme), s(R.string.wae_import_theme_sum)) {
            WaeResults.pickDocument(activity, arrayOf("application/zip", "application/x-zip-compressed")) { uri ->
                Utils.executor.execute {
                    val ok = runCatching { unzipTheme(uri) }.isSuccess
                    main.post {
                        toast(s(if (ok) R.string.theme_imported_successfully else R.string.wae_file_failed))
                        buildThemes()
                    }
                }
            }
        }
        page.addDivider()

        val selected = WaePrefStore.getString("folder_theme", null)
        val check = { on: Boolean -> if (on) page.newIcon(R.drawable.ic_wae_check, page.style.accent) else null }
        page.addNavRow(null, s(R.string.wae_theme_default), null, check(selected.isNullOrEmpty() || selected == DEFAULT_THEME)) {
            selectTheme(DEFAULT_THEME, "")
        }
        val folders = WaeFiles.list(WaeFiles.themes).filter { WaeFiles.exists(File(it, "style.css")) }
            .sortedBy { it.name.lowercase() }
        for (folder in folders) {
            val css = WaeFiles.readText(File(folder, "style.css")).orEmpty()
            val author = Utils.getAuthorFromCss(css)
            val edit = page.newIcon(R.drawable.ic_wae_edit).apply {
                setOnClickListener {
                    nav.openPage(WaeSettingsHost.PAGE_THEME_EDIT, folder.name, mapOf(WaeSettingsHost.EXTRA_FOLDER to folder.name))
                }
            }
            val trailing = LinearLayout(activity).apply {
                gravity = Gravity.CENTER_VERTICAL
                check(folder.name == selected)?.let { addView(it) }
                addView(edit)
            }
            page.addNavRow(null, folder.name, author, trailing, onLongClick = { deleteTheme(folder) }) {
                selectTheme(folder.name, WaeFiles.readText(File(folder, "style.css")).orEmpty())
            }
        }
    }

    private fun selectTheme(name: String, css: String) {
        if (page.save("folder_theme", name) && page.save("custom_css", css)) buildThemes()
    }

    private fun deleteTheme(folder: File) {
        AlertDialogWpp(activity)
            .setTitle(folder.name)
            .setMessage(s(R.string.wae_delete_theme))
            .setNegativeButton(s(android.R.string.cancel), null)
            .setPositiveButton(s(R.string.delete)) { _, _ ->
                val extras = Bundle().apply { putString(ModuleBackend.KEY_PATH, folder.absolutePath) }
                WaeModule.callAsync(activity, ModuleBackend.DELETE_FILE, extras) { buildThemes() }
            }
            .show()
    }

    private fun unzipTheme(uri: Uri) {
        val fallback = uri.lastPathSegment?.substringAfterLast('/')?.removeSuffix(".zip")
            ?.takeIf { it.isNotBlank() } ?: "theme_${System.currentTimeMillis()}"
        activity.contentResolver.openInputStream(uri)!!.use { input ->
            ZipInputStream(input).use { zip ->
                var entry: ZipEntry? = zip.nextEntry
                while (entry != null) {
                    val name = entry.name.replace("..", "")
                    if (!entry.isDirectory) {
                        val path = if (name.contains('/')) name else "$fallback/$name"
                        val bytes = ByteArrayOutputStream().also { zip.copyTo(it) }.toByteArray()
                        WaeFiles.write(File(WaeFiles.themes, path), bytes.inputStream())
                    }
                    entry = zip.nextEntry
                }
            }
        }
    }

    // ---- theme editor ------------------------------------------------------------------

    fun themeEditor(folderName: String) {
        val folder = File(WaeFiles.themes, folderName)
        val cssFile = File(folder, "style.css")
        val editor = EditText(activity).apply {
            setText(WaeFiles.readText(cssFile).orEmpty())
            typeface = Typeface.MONOSPACE
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                    InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setHorizontallyScrolling(false)
            background = null
            setTextColor(page.style.primaryColor)
            setPadding(page.plainStart, page.dp(8f), page.style.rowEnd, page.dp(24f))
            minLines = 12
        }
        var dirty = false
        editor.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                dirty = true
            }
        })
        val save = {
            val css = editor.text.toString()
            if (WaeFiles.writeText(cssFile, css)) {
                if (WaePrefStore.getString("folder_theme", null) == folderName) page.save("custom_css", css)
                dirty = false
                Toast.makeText(activity, R.string.wae_saved, Toast.LENGTH_SHORT).show()
            } else toast(s(R.string.wae_file_failed))
        }
        if (!host.addToolbarAction(R.drawable.ic_wae_check, s(R.string.wae_save)) { save() }) {
            page.addNavRow(R.drawable.ic_wae_check, s(R.string.wae_save), null) { save() }
        }
        page.addNavRow(R.drawable.ic_wae_add, s(R.string.wae_add_file), s(R.string.wae_add_file_sum)) {
            WaeResults.pickDocument(activity, arrayOf("*/*")) { uri ->
                Utils.executor.execute {
                    val name = displayName(uri) ?: "file_${System.currentTimeMillis()}"
                    val ok = runCatching {
                        activity.contentResolver.openInputStream(uri)!!.use { WaeFiles.write(File(folder, name), it) }
                    }.getOrDefault(false)
                    main.post {
                        if (ok) {
                            editor.text.insert(editor.selectionStart.coerceAtLeast(0), "url('$name')")
                            toast(s(R.string.wae_file_added, name))
                        } else toast(s(R.string.wae_file_failed))
                    }
                }
            }
        }
        page.addNavRow(R.drawable.ic_wae_upload, s(R.string.export_as_zip), null) {
            if (dirty) save()
            WaeResults.createDocument(activity, "$folderName.zip", "application/zip") { uri ->
                Utils.executor.execute {
                    val ok = runCatching { zipTheme(folder, uri) }.isSuccess
                    main.post { toast(s(if (ok) R.string.exported else R.string.wae_file_failed)) }
                }
            }
        }
        page.addDivider()
        page.content.addView(editor, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
    }

    private fun displayName(uri: Uri): String? = runCatching {
        activity.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull()?.replace('/', '_')

    private fun zipTheme(folder: File, uri: Uri) {
        activity.contentResolver.openOutputStream(uri, "wt")!!.use { out ->
            ZipOutputStream(out).use { zip ->
                for (file in WaeFiles.list(folder)) {
                    val pfd = WaeFiles.open(file, false) ?: continue
                    pfd.use {
                        zip.putNextEntry(ZipEntry("${folder.name}/${file.name}"))
                        FileInputStream(it.fileDescriptor).use { input -> input.copyTo(zip) }
                        zip.closeEntry()
                    }
                }
            }
        }
    }

    companion object {
        const val DEFAULT_THEME = "Default Theme"

        val CONTRIBUTORS = listOf(
            "Dev4Mod", "frknkrc44", "mubashardev", "masbentoooredoo", "zhongerxll", "BryanGIG",
            "rizqi-developer", "pedroborraz", "ahmedtohamy1", "mohdafix", "maulana-kurniawan",
            "erzachn", "cvnertnc", "rkorossy", "StupidRepo", "Blank517", "astola-studio", "Strange-IPmart",
        )
    }
}
