package com.wmods.wppenhacer.xposed.features.media

import android.app.Activity
import android.app.Dialog
import android.content.DialogInterface
import android.os.Handler
import android.os.Looper
import android.text.format.Formatter
import android.view.View
import android.widget.LinearLayout
import android.view.Gravity
import android.widget.ProgressBar
import android.widget.TextView
import com.wmods.wppenhacer.xposed.utils.WaeUi
import com.wmods.wppenhacer.R
import com.wmods.wppenhacer.xposed.core.components.AlertDialogWpp
import com.wmods.wppenhacer.xposed.utils.Utils

class StatusDownloadProgress(
    private val activity: Activity?,
    private val transfer: StatusMediaDownloader.Transfer,
    private val title: String
) : StatusMediaDownloader.Listener {

    private val handler = Handler(Looper.getMainLooper())
    private var dialog: Dialog? = null
    private var labelText: TextView? = null
    private var percentText: TextView? = null
    private var sizeText: TextView? = null
    private var fileBar: ProgressBar? = null

    @Volatile
    private var lastPercent = -1

    fun show() {
        val host = activity ?: return
        handler.post {
            if (host.isFinishing || host.isDestroyed) return@post
            val root = LinearLayout(host).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(Utils.dipToPixels(24f), Utils.dipToPixels(12f), Utils.dipToPixels(24f), 0)
            }
            val row = LinearLayout(host).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            row.addView(WaeUi.iconChip(host, R.drawable.download))
            val column = LinearLayout(host).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
                ).apply { marginStart = Utils.dipToPixels(16f) }
            }
            labelText = WaeUi.text(host, 13f, WaeUi.textSecondary).apply {
                text = Utils.getString(R.string.downloading).trim()
            }.also(column::addView)
            percentText = WaeUi.text(host, 26f, WaeUi.textPrimary, bold = true).apply {
                text = "0%"
            }.also(column::addView)
            row.addView(column)
            root.addView(row)
            fileBar = WaeUi.progressBar(host).apply {
                isIndeterminate = true
                (layoutParams as LinearLayout.LayoutParams).topMargin = Utils.dipToPixels(18f)
            }.also(root::addView)
            sizeText = WaeUi.text(host, 12f, WaeUi.textSecondary).apply {
                gravity = Gravity.END
                visibility = View.INVISIBLE
                text = " "
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = Utils.dipToPixels(8f) }
            }.also(root::addView)
            dialog = AlertDialogWpp(host)
                .setTitle(title)
                .setView(root)
                .setNegativeButton(
                    Utils.getString(R.string.cancel),
                    DialogInterface.OnClickListener { _, _ -> transfer.cancel() }
                )
                .create()
                .apply {
                    setCancelable(false)
                    setCanceledOnTouchOutside(false)
                    show()
                }
        }
    }

    override fun onDownloadProgress(read: Long, total: Long) {
        val percent = if (total > 0) (read * 100 / total).toInt() else -1
        if (percent == lastPercent && total > 0) return
        lastPercent = percent
        handler.post {
            val host = activity ?: return@post
            val readSize = Formatter.formatShortFileSize(host, read)
            labelText?.text = Utils.getString(R.string.downloading).trim()
            percentText?.text = if (total > 0) "$percent%" else readSize
            sizeText?.apply {
                text = if (total > 0) {
                    "$readSize / ${Formatter.formatShortFileSize(host, total)}"
                } else ""
                visibility = if (total > 0) View.VISIBLE else View.INVISIBLE
            }
            fileBar?.apply {
                isIndeterminate = total <= 0
                if (total > 0) progress = percent
            }
        }
    }

    override fun onDecrypting() {
        handler.post {
            labelText?.text = Utils.getString(R.string.decrypting)
            percentText?.text = "…"
            sizeText?.visibility = View.INVISIBLE
            fileBar?.isIndeterminate = true
        }
    }

    fun dismiss() {
        handler.post {
            runCatching { dialog?.dismiss() }
            dialog = null
        }
    }
}
