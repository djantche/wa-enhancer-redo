package com.wmods.wppenhacer.xposed.utils

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.graphics.ColorUtils

/**
 * Small WhatsApp-styled building blocks for the UI the module injects into the host app
 * (dialogs, progress, confirmations). Built in code so it works with the host's theme and
 * does not depend on the host shipping any particular widget library.
 */
object WaeUi {

    val accent: Int
        get() = if (DesignUtils.isNightMode()) 0xFF25D366.toInt() else 0xFF1DAA61.toInt()

    val textPrimary: Int
        get() = if (DesignUtils.isNightMode()) 0xFFE9EDEF.toInt() else 0xFF111B21.toInt()

    val textSecondary: Int
        get() = if (DesignUtils.isNightMode()) 0xFF8696A0.toInt() else 0xFF667781.toInt()

    private val track: Int
        get() = if (DesignUtils.isNightMode()) 0xFF2A3942.toInt() else 0xFFE9EDEF.toInt()

    private fun dp(value: Int) = Utils.dipToPixels(value)

    /** Round tonal icon badge, like the avatars in WhatsApp's settings. */
    fun iconChip(context: Context, iconRes: Int, sizeDp: Int = 44): View {
        val size = dp(sizeDp)
        val chip = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(size, size)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(ColorUtils.setAlphaComponent(accent, 36))
            }
        }
        val icon = ImageView(context).apply {
            layoutParams = FrameLayout.LayoutParams(dp(sizeDp / 2), dp(sizeDp / 2), Gravity.CENTER)
            setImageDrawable(DesignUtils.getDrawable(iconRes).mutate())
            setColorFilter(accent)
        }
        chip.addView(icon)
        return chip
    }

    fun text(context: Context, sizeSp: Float, color: Int, bold: Boolean = false) =
        TextView(context).apply {
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, sizeSp)
            setTextColor(color)
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        }

    /** Rounded progress bar (pill track + pill fill) in the WhatsApp green. */
    fun styleProgress(bar: ProgressBar) {
        val radius = dp(8).toFloat()
        val bg = GradientDrawable().apply { cornerRadius = radius; setColor(track) }
        val fill = ClipDrawable(
            GradientDrawable().apply { cornerRadius = radius; setColor(accent) },
            Gravity.START, ClipDrawable.HORIZONTAL
        )
        bar.progressDrawable = LayerDrawable(arrayOf(bg, fill)).apply {
            setId(0, android.R.id.background)
            setId(1, android.R.id.progress)
        }
        bar.indeterminateTintList = android.content.res.ColorStateList.valueOf(accent)
    }

    fun progressBar(context: Context): ProgressBar =
        ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(8)
            )
            styleProgress(this)
        }

    /** Dialog body made of an icon badge next to a message. */
    fun messageView(context: Context, iconRes: Int, message: CharSequence): View =
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(24), dp(12), dp(24), dp(4))
            addView(iconChip(context, iconRes))
            addView(text(context, 16f, textPrimary).apply {
                this.text = message
                setLineSpacing(0f, 1.15f)
                layoutParams = LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
                ).apply { marginStart = dp(16) }
            })
        }

    @Suppress("unused")
    fun transparent() = Color.TRANSPARENT
}
