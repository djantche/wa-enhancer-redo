package com.wmods.wppenhacer.xposed.features.others.settings

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.ImageView
import android.widget.Switch
import android.widget.TextView

/** How one kind of WhatsApp text looks, copied from a live WhatsApp view. */
class WaeTextStyle(
    val sizePx: Float,
    val colors: ColorStateList?,
    val typeface: Typeface?,
    val letterSpacing: Float,
    val lineExtra: Float,
    val lineMult: Float,
) {
    fun applyTo(view: TextView) {
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, sizePx)
        colors?.let(view::setTextColor)
        view.typeface = typeface
        view.letterSpacing = letterSpacing
        view.setLineSpacing(lineExtra, lineMult)
    }

    companion object {
        fun of(view: TextView) = WaeTextStyle(
            view.textSize, view.textColors, view.typeface, view.letterSpacing,
            view.lineSpacingExtra, view.lineSpacingMultiplier
        )
    }
}

/**
 * Measurements and styles of WhatsApp's own settings rows. They are read from WhatsApp's
 * screens at run time, so the injected settings follow WhatsApp's design, its light and dark
 * themes and any future redesign, instead of imitating them. Defaults match WhatsApp 2.27.
 */
class WaeStyle(private val context: Context) {

    private fun dp(value: Float) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, value, context.resources.displayMetrics
    ).toInt()

    var textStart = dp(72f)
    var rowTop = dp(15f)
    var rowBottom = dp(15f)
    var rowEnd = dp(16f)
    var toggleGap = dp(24f)
    var iconStart = dp(16f)
    var iconBox = dp(40f)
    var headerStart = dp(24f)
    var headerTop = dp(12f)
    var headerBottom = dp(4f)
    var dividerHeight = 1
    var titleGap = 0

    var title: WaeTextStyle? = null
    var summary: WaeTextStyle? = null
    var header: WaeTextStyle? = null
    var rowBackground: Drawable.ConstantState? = null
    var dividerBackground: Drawable.ConstantState? = null
    var iconTint: ColorStateList? = null
    var chevron: Drawable.ConstantState? = null
    var toggleClass: Class<out View>? = null
    var accent: Int = 0xFF1DAA61.toInt()

    val secondaryColor: Int
        get() = summary?.colors?.defaultColor ?: 0xFF667781.toInt()

    val primaryColor: Int
        get() = title?.colors?.defaultColor ?: 0xFF111B21.toInt()

    fun newRowBackground(): Drawable? =
        rowBackground?.newDrawable(context.resources)?.mutate() ?: selectableBackground()

    private fun selectableBackground(): Drawable? {
        val value = TypedValue()
        if (!context.theme.resolveAttribute(android.R.attr.selectableItemBackground, value, true)) {
            return null
        }
        return runCatching { context.getDrawable(value.resourceId) }.getOrNull()
    }

    @SuppressLint("UseSwitchCompatOrMaterialCode")
    fun newToggle(): CompoundButton {
        val cls = toggleClass
        if (cls != null) {
            val made = runCatching {
                cls.getConstructor(Context::class.java).newInstance(context) as? CompoundButton
            }.getOrNull()
            if (made != null) return made
        }
        return Switch(context).apply {
            thumbTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(accent, 0xFFF1F1F1.toInt())
            )
            trackTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(accent and 0x80FFFFFF.toInt(), 0x42000000)
            )
        }
    }

    companion object {
        /** The style captured from the most recent WhatsApp settings screen. */
        @Volatile
        var last: WaeStyle? = null

        private fun id(activity: Activity, name: String): Int =
            activity.resources.getIdentifier(name, "id", activity.packageName)

        /** First laid-out view with this id and type; ids repeat across rows and stubs. */
        private inline fun <reified T : View> View.find(activity: Activity, name: String): T? =
            findTyped(this, id(activity, name), T::class.java)

        private fun <T : View> findTyped(root: View, id: Int, type: Class<T>): T? {
            if (id == 0) return null
            var fallback: T? = null
            val queue = ArrayDeque<View>().apply { add(root) }
            while (queue.isNotEmpty()) {
                val view = queue.removeFirst()
                if (view.id == id && type.isInstance(view)) {
                    val typed = type.cast(view)!!
                    if (view.isShown && view.width > 0) return typed
                    if (fallback == null) fallback = typed
                }
                if (view is ViewGroup) for (i in 0 until view.childCount) queue.add(view.getChildAt(i))
            }
            return fallback
        }

        private fun View.xIn(ancestor: View): Int {
            val a = IntArray(2)
            val b = IntArray(2)
            getLocationInWindow(a)
            ancestor.getLocationInWindow(b)
            return a[0] - b[0]
        }

        private fun View.yIn(ancestor: View): Int {
            val a = IntArray(2)
            val b = IntArray(2)
            getLocationInWindow(a)
            ancestor.getLocationInWindow(b)
            return a[1] - b[1]
        }

        /** Walks up from [view] to the first ancestor spanning [width] pixels. */
        private fun fullWidthAncestor(view: View, width: Int): View? {
            var current: View? = view
            while (current != null) {
                if (current.width >= width) return current
                current = current.parent as? View
            }
            return null
        }

        /**
         * Reads WhatsApp's chat settings screen (already laid out). Every lookup is optional:
         * whatever is missing keeps the default.
         */
        fun capture(activity: Activity, root: View): WaeStyle {
            val style = WaeStyle(activity)
            val screenWidth = root.width.takeIf { it > 0 } ?: activity.resources.displayMetrics.widthPixels

            // Rows with a toggle.
            val switchTitle = root.find<TextView>(activity, "switch_view_title")
            val switchDesc = root.find<TextView>(activity, "switch_view_description")
            val toggle = root.find<View>(activity, "switch_view_toggle")
                ?: root.find(activity, "enter_key_preference_switch")
            if (toggle != null) style.toggleClass = toggle.javaClass
            if (switchTitle != null) {
                style.title = WaeTextStyle.of(switchTitle)
                val row = fullWidthAncestor(switchTitle, screenWidth)
                if (row != null) {
                    style.textStart = switchTitle.xIn(row)
                    style.rowTop = switchTitle.yIn(row)
                    style.rowBackground = row.background?.constantState
                    if (switchDesc != null && switchDesc.height > 0) {
                        style.rowBottom = row.height - (switchDesc.yIn(row) + switchDesc.height)
                        style.titleGap = switchDesc.yIn(row) - (switchTitle.yIn(row) + switchTitle.height)
                    }
                    if (toggle != null && toggle.width > 0) {
                        style.rowEnd = row.width - (toggle.xIn(row) + toggle.width)
                        val textParent = switchTitle.parent as? View
                        if (textParent != null) {
                            style.toggleGap = toggle.xIn(row) - (textParent.xIn(row) + textParent.width)
                        }
                    }
                }
            }
            if (switchDesc != null) style.summary = WaeTextStyle.of(switchDesc)

            // Section headers.
            val headerText = root.find<TextView>(activity, "header_textview")
            if (headerText != null) {
                style.header = WaeTextStyle.of(headerText)
                val header = headerText.parent as? View
                if (header != null) {
                    style.headerStart = headerText.xIn(root)
                    style.headerTop = headerText.yIn(header).coerceAtLeast(0)
                    style.headerBottom = (header.height - headerText.yIn(header) - headerText.height)
                        .coerceAtLeast(0)
                }
            }

            // Rows with a leading icon and a trailing chevron.
            val icon = root.find<ImageView>(activity, "row_addon_start")
            if (icon != null && icon.width > 0) {
                val row = fullWidthAncestor(icon, screenWidth)
                if (row != null) style.iconStart = icon.xIn(row)
                style.iconBox = icon.width
                style.iconTint = icon.imageTintList
            }
            root.find<ImageView>(activity, "row_addon_end")?.drawable?.constantState?.let {
                style.chevron = it
            }

            // Dividers between sections.
            root.find<View>(activity, "read_later_setting_divider")?.let { divider ->
                style.dividerBackground = divider.background?.constantState
                if (divider.height > 0) style.dividerHeight = divider.height
            }

            val accent = TypedValue()
            if (activity.theme.resolveAttribute(android.R.attr.colorAccent, accent, true) &&
                accent.type >= TypedValue.TYPE_FIRST_COLOR_INT &&
                accent.type <= TypedValue.TYPE_LAST_COLOR_INT
            ) {
                style.accent = accent.data
            }

            last = style
            return style
        }

        /** Fallback when no WhatsApp screen could be read. */
        fun fallback(activity: Activity): WaeStyle = last ?: WaeStyle(activity)
    }
}

/** Utility to clear a container but keep WhatsApp's own views alive, just hidden. */
internal fun ViewGroup.hideChildren() {
    for (i in 0 until childCount) getChildAt(i).visibility = View.GONE
}
