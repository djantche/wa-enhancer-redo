package com.wmods.wppenhacer.xposed.features.others.settings

import android.os.Environment
import android.os.ParcelFileDescriptor
import com.wmods.wppenhacer.xposed.core.WppCore
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream

/**
 * Files under shared storage, reached through the module process, which holds the storage
 * access WhatsApp lacks.
 */
object WaeFiles {

    val root: File
        get() = File(Environment.getExternalStorageDirectory(), "Download/WaEnhancer")

    val themes: File get() = File(root, "themes")
    val files: File get() = File(root, "files")

    private fun bridge() = runCatching { WppCore.getClientBridge() }.getOrNull()

    fun exists(file: File): Boolean = runCatching { bridge()?.exists(file.absolutePath) }.getOrNull()
        ?: file.exists()

    fun mkdirs(dir: File): Boolean = runCatching { bridge()?.createDir(dir.absolutePath) }.getOrNull()
        ?: dir.mkdirs()

    fun list(dir: File): List<File> = runCatching {
        @Suppress("UNCHECKED_CAST")
        (bridge()?.listFiles(dir.absolutePath) as? List<File>)
    }.getOrNull() ?: dir.listFiles()?.toList().orEmpty()

    fun open(file: File, create: Boolean): ParcelFileDescriptor? =
        runCatching { bridge()?.openFile(file.absolutePath, create) }.getOrNull()
            ?: runCatching {
                if (create) file.parentFile?.mkdirs()
                ParcelFileDescriptor.open(
                    file,
                    ParcelFileDescriptor.MODE_READ_WRITE or
                            (if (create) ParcelFileDescriptor.MODE_CREATE else 0)
                )
            }.getOrNull()

    fun readText(file: File): String? = open(file, false)?.use { pfd ->
        FileInputStream(pfd.fileDescriptor).bufferedReader().readText()
    }

    /** Replaces the file's content. */
    fun write(file: File, input: InputStream): Boolean {
        file.parentFile?.let { if (!exists(it)) mkdirs(it) }
        val pfd = open(file, true) ?: return false
        return pfd.use {
            FileOutputStream(it.fileDescriptor).use { out ->
                out.channel.truncate(0)
                input.copyTo(out)
                out.flush()
            }
            true
        }
    }

    fun writeText(file: File, text: String): Boolean = write(file, text.byteInputStream())
}
