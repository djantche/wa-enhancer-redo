package com.wmods.wppenhacer.provider

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import androidx.core.content.FileProvider
import androidx.preference.PreferenceManager
import com.topjohnwu.superuser.Shell
import com.wmods.wppenhacer.BuildConfig
import com.wmods.wppenhacer.utils.StickerRestore
import java.io.File

/**
 * The module app has no screens: WA Enhancer is configured from WhatsApp's settings.
 * This backend runs in the module process the few tasks WhatsApp cannot do itself:
 * root commands, files under the module's storage access, and bulk preference writes.
 * PrefsProvider only forwards calls from WhatsApp.
 */
object ModuleBackend {

    const val REPLACE_PREFS = "replacePrefs"
    const val STATUS = "moduleStatus"
    const val CHECK_ROOT = "checkRoot"
    const val STICKER_TARGETS = "stickerTargets"
    const val STICKER_PREVIEW = "stickerPreview"
    const val STICKER_RESTORE = "stickerRestore"
    const val SHARE_URI = "shareUri"
    const val DELETE_FILE = "deleteFile"

    val METHODS = setOf(
        REPLACE_PREFS, STATUS, CHECK_ROOT, STICKER_TARGETS, STICKER_PREVIEW,
        STICKER_RESTORE, SHARE_URI, DELETE_FILE
    )

    const val KEY_OK = "ok"
    const val KEY_PATH = "path"
    const val KEY_PACKAGE = "pkg"
    const val KEY_URI = "uri"
    const val KEY_STORAGE = "storage"
    const val KEY_VERSION = "version"
    const val KEY_TARGETS = "targets"
    const val KEY_TOTAL = "total"
    const val KEY_STARRED = "starred"
    const val KEY_TO_RESTORE = "toRestore"
    const val KEY_RESTORED = "restored"
    const val KEY_ERROR = "error"

    fun handle(context: Context, method: String, extras: Bundle?): Bundle = runCatching {
        when (method) {
            REPLACE_PREFS -> replacePrefs(context, extras)
            STATUS -> status(context)
            CHECK_ROOT -> ok(checkRoot())
            STICKER_TARGETS -> stickerTargets()
            STICKER_PREVIEW -> stickerPreview(context, extras)
            STICKER_RESTORE -> stickerRestore(context, extras)
            SHARE_URI -> shareUri(context, extras)
            DELETE_FILE -> ok(extras?.getString(KEY_PATH)?.let { File(it).deleteRecursively() } == true)
            else -> ok(false)
        }
    }.getOrElse { error ->
        Bundle().apply {
            putBoolean(KEY_OK, false)
            putString(KEY_ERROR, error.message ?: error.javaClass.simpleName)
        }
    }

    private fun ok(value: Boolean) = Bundle().apply { putBoolean(KEY_OK, value) }

    /** Replaces every preference: used to import a backup, or with nothing to reset. */
    private fun replacePrefs(context: Context, extras: Bundle?): Bundle {
        val values = extras?.getBundle(PrefsProvider.KEY_VALUES) ?: Bundle()
        val sets = extras?.getBundle(PrefsProvider.KEY_SETS) ?: Bundle()
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        val editor = prefs.edit().clear()
        @Suppress("DEPRECATION")
        for (key in values.keySet()) {
            when (val value = values.get(key)) {
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is Long -> editor.putLong(key, value)
                is Float -> editor.putFloat(key, value)
                is String -> editor.putString(key, value)
            }
        }
        for (key in sets.keySet()) {
            editor.putStringSet(key, sets.getStringArrayList(key)?.toSet().orEmpty())
        }
        return ok(editor.commit())
    }

    private fun status(context: Context) = Bundle().apply {
        val storage = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                    PackageManager.PERMISSION_GRANTED
        }
        putBoolean(KEY_OK, true)
        putBoolean(KEY_STORAGE, storage)
        putString(KEY_VERSION, BuildConfig.VERSION_NAME)
    }

    private fun checkRoot(): Boolean =
        runCatching { Shell.cmd("id").exec().out.joinToString().contains("uid=0") }.getOrDefault(false)

    private fun StickerRestore.StickerTarget.toBundle() = Bundle().apply {
        putString("packageName", packageName)
        putInt("userId", userId)
        putString("dir", dir)
        putString("accountId", accountId)
        putString("name", name)
        putString("phone", phone)
        putBoolean("isActive", isActive)
    }

    private fun Bundle.toTarget() = StickerRestore.StickerTarget(
        packageName = getString("packageName")!!,
        userId = getInt("userId"),
        dir = getString("dir")!!,
        accountId = getString("accountId"),
        name = getString("name"),
        phone = getString("phone"),
        isActive = getBoolean("isActive"),
    )

    private fun stickerTargets() = Bundle().apply {
        if (!StickerRestore.isRootAvailable) {
            putBoolean(KEY_OK, false)
            return@apply
        }
        putBoolean(KEY_OK, true)
        putParcelableArrayList(KEY_TARGETS, ArrayList(StickerRestore.findTargets().map { it.toBundle() }))
    }

    private fun stickerPreview(context: Context, extras: Bundle?): Bundle {
        val target = extras?.getBundle(KEY_TARGETS)?.toTarget() ?: return ok(false)
        val preview = StickerRestore.preview(context, target)
        return Bundle().apply {
            putBoolean(KEY_OK, true)
            putInt(KEY_TOTAL, preview.total)
            putInt(KEY_STARRED, preview.starred)
            putInt(KEY_TO_RESTORE, preview.toRestore)
        }
    }

    /** Restoring stops WhatsApp; it is opened again once the stickers are back. */
    private fun stickerRestore(context: Context, extras: Bundle?): Bundle {
        val target = extras?.getBundle(KEY_TARGETS)?.toTarget() ?: return ok(false)
        val restored = StickerRestore.restore(context, target)
        runCatching {
            Shell.cmd(
                "monkey --user ${target.userId} -p ${target.packageName} " +
                        "-c android.intent.category.LAUNCHER 1"
            ).exec()
        }
        return Bundle().apply {
            putBoolean(KEY_OK, true)
            putInt(KEY_RESTORED, restored)
        }
    }

    /** Lets WhatsApp share a file the module can read, such as a call recording. */
    private fun shareUri(context: Context, extras: Bundle?): Bundle {
        val path = extras?.getString(KEY_PATH) ?: return ok(false)
        val pkg = extras.getString(KEY_PACKAGE)?.takeIf { it in PrefsProvider.WRITERS } ?: return ok(false)
        val uri = FileProvider.getUriForFile(context, "${BuildConfig.APPLICATION_ID}.fileprovider", File(path))
        context.grantUriPermission(pkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return Bundle().apply {
            putBoolean(KEY_OK, true)
            putString(KEY_URI, uri.toString())
        }
    }
}
