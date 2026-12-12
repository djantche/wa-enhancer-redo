package com.wmods.wppenhacer.xposed.features.others.settings

import android.annotation.SuppressLint
import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputFilter
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import com.wmods.wppenhacer.R
import com.wmods.wppenhacer.utils.FeatureCatalog
import com.wmods.wppenhacer.xposed.core.components.AlertDialogWpp
import java.util.Locale
import kotlin.math.roundToInt

/** What a page asks of its host: navigation and the options with their own editor. */
interface WaeNav {
    fun openPage(page: String, title: CharSequence, extras: Map<String, String> = emptyMap())

    /** Summary of an option edited by [onSpecial], or null to keep the XML summary. */
    fun specialSummary(pref: WaePref): CharSequence?

    /** True when [pref] has its own editor; it is then opened. */
    fun onSpecial(page: WaeSettingsPage, pref: WaePref): Boolean

    /** Runs [action] once the module can reach shared storage, after asking if needed. */
    fun withStorage(action: () -> Unit)
}

/** A row built by the page, kept to update it later. */
class WaeRow(
    val view: LinearLayout,
    val title: TextView,
    val summary: TextView,
    val pref: WaePref?,
    val toggle: CompoundButton? = null,
    val trailing: TextView? = null,
    val swatch: View? = null,
) {
    fun setSummary(value: CharSequence?) {
        summary.text = value
        summary.visibility = if (value.isNullOrEmpty()) View.GONE else View.VISIBLE
    }
}

/**
 * One page of WA Enhancer settings inside a WhatsApp activity, built from the measurements
 * and styles captured from WhatsApp's own settings screens.
 */
class WaeSettingsPage(
    val activity: Activity,
    val style: WaeStyle,
    private val nav: WaeNav,
) {
    private val rows = mutableListOf<WaeRow>()
    val content = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

    /** Runs when the page shows again, for pages with their own data. */
    var onRefresh: (() -> Unit)? = null

    fun dp(value: Float) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, value, activity.resources.displayMetrics
    ).toInt()

    /** Start of rows without an icon: a little past the section titles. */
    val plainStart: Int get() = style.headerStart + dp(12f)

    fun wrapInScroll(): ScrollView = ScrollView(activity).apply {
        isFillViewport = true
        clipToPadding = false
        addView(content, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        content.setPadding(0, dp(8f), 0, dp(24f))
    }

    fun clear() {
        content.removeAllViews()
        rows.clear()
    }

    // ---- building blocks -------------------------------------------------------------

    fun addHeader(title: CharSequence) {
        val header = TextView(activity).apply {
            text = title
            style.header?.applyTo(this) ?: run {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(style.secondaryColor)
            }
            setPadding(style.headerStart, style.headerTop, style.headerStart, style.headerBottom)
        }
        content.addView(header, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
    }

    fun addDivider() {
        val divider = View(activity).apply {
            background = style.dividerBackground?.newDrawable(activity.resources)
                ?: GradientDrawable().apply { setColor(style.secondaryColor and 0x26FFFFFF) }
        }
        content.addView(divider, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, style.dividerHeight
        ).apply { setMargins(0, dp(8f), 0, dp(8f)) })
    }

    /** Secondary text, for explanations and empty states. */
    fun addNote(text: CharSequence, centered: Boolean = false): TextView {
        val note = newText(false).apply {
            this.text = text
            if (centered) gravity = Gravity.CENTER
            val side = if (centered) dp(32f) else plainStart
            setPadding(side, dp(16f), if (centered) side else style.rowEnd, dp(16f))
        }
        content.addView(note, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        return note
    }

    fun newText(isTitle: Boolean) = TextView(activity).apply {
        val textStyle = if (isTitle) style.title else style.summary
        textStyle?.applyTo(this) ?: run {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isTitle) 17f else 14f)
            setTextColor(if (isTitle) style.primaryColor else style.secondaryColor)
        }
    }

    /** A small trailing icon in WhatsApp's secondary color. */
    fun newIcon(res: Int, tint: Int = style.secondaryColor) = ImageView(activity).apply {
        setImageResource(res)
        scaleType = ImageView.ScaleType.CENTER
        imageTintList = ColorStateList.valueOf(tint)
        minimumWidth = dp(40f)
        minimumHeight = dp(40f)
    }

    /** One WhatsApp-like row: optional icon, title, summary and a trailing view. */
    fun buildRow(
        icon: Int?,
        title: CharSequence?,
        summary: CharSequence?,
        trailing: View? = null,
        alignTrailingTop: Boolean = false,
        pref: WaePref? = null,
        toggle: CompoundButton? = null,
        trailingText: TextView? = null,
        swatch: View? = null,
    ): WaeRow {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(64f)
            background = style.newRowBackground()
            isClickable = true
            isFocusable = true
            setPadding(0, style.rowTop, 0, style.rowBottom)
        }
        if (icon != null) {
            val iconView = ImageView(activity).apply {
                setImageResource(icon)
                scaleType = ImageView.ScaleType.CENTER
                imageTintList = style.iconTint ?: ColorStateList.valueOf(style.secondaryColor)
            }
            row.addView(iconView, LinearLayout.LayoutParams(style.iconBox, style.iconBox).apply {
                marginStart = style.iconStart
                marginEnd = (style.textStart - style.iconStart - style.iconBox).coerceAtLeast(0)
            })
        }
        val texts = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val titleView = newText(true).apply { text = title }
        val summaryView = newText(false)
        texts.addView(titleView)
        texts.addView(summaryView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = style.titleGap.coerceAtLeast(0) })
        row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            if (icon == null) marginStart = plainStart
            marginEnd = if (trailing == null) style.rowEnd else 0
        })
        if (trailing != null) {
            row.addView(trailing, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = if (trailing is ImageView) dp(8f) else style.toggleGap.coerceAtLeast(dp(16f))
                marginEnd = if (trailing is ImageView) (style.rowEnd - dp(8f)).coerceAtLeast(0) else style.rowEnd
                gravity = if (alignTrailingTop) Gravity.TOP else Gravity.CENTER_VERTICAL
            })
        }
        content.addView(row, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        return WaeRow(row, titleView, summaryView, pref, toggle, trailingText, swatch).also {
            it.setSummary(summary)
        }
    }

    /** A navigation or action row, as on the WA Enhancer home page. */
    fun addNavRow(
        icon: Int?,
        title: CharSequence,
        summary: CharSequence?,
        trailing: View? = null,
        onLongClick: (() -> Unit)? = null,
        onClick: () -> Unit,
    ): WaeRow {
        val row = buildRow(icon, title, summary, trailing)
        row.view.setOnClickListener { onClick() }
        if (onLongClick != null) row.view.setOnLongClickListener { onLongClick(); true }
        return row
    }

    // ---- preference rows ---------------------------------------------------------------

    fun addSections(sections: List<WaeSection>) {
        sections.forEachIndexed { index, section ->
            if (index > 0) addDivider()
            section.title?.let(::addHeader)
            section.prefs.forEach { addPref(it) }
        }
        refresh()
    }

    /** Search results: live rows under the path of the page they belong to. */
    fun addSearchResults(groups: List<Pair<CharSequence, List<WaePref>>>, tokens: List<String>) {
        groups.forEachIndexed { index, (path, prefs) ->
            if (index > 0) addDivider()
            addHeader(path)
            prefs.forEach { addPref(it, tokens) }
        }
        refresh()
    }

    private fun highlight(text: CharSequence?, tokens: List<String>): CharSequence? {
        if (text.isNullOrEmpty() || tokens.isEmpty()) return text
        val folded = FeatureCatalog.foldPreservingLength(text.toString())
        val spannable = SpannableString(text)
        for (token in tokens) {
            var start = folded.indexOf(token)
            while (start >= 0) {
                val end = start + token.length
                spannable.setSpan(ForegroundColorSpan(style.accent), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                spannable.setSpan(StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                start = folded.indexOf(token, end)
            }
        }
        return spannable
    }

    fun addPref(pref: WaePref, tokens: List<String> = emptyList()) {
        val title = highlight(pref.title, tokens)
        val isSpecial = pref.type == WaePref.Type.EXTERNAL ||
                (pref.type == WaePref.Type.LINK && pref.fragment == null)
        when {
            isSpecial -> {
                val row = buildRow(null, title, pref.summary, pref = pref)
                rows += row
                row.view.setOnClickListener {
                    if (!nav.onSpecial(this, pref)) {
                        Toast.makeText(activity, pref.title, Toast.LENGTH_SHORT).show()
                    }
                }
            }

            pref.type == WaePref.Type.SWITCH -> {
                val toggle = style.newToggle().apply {
                    isClickable = false
                    isFocusable = false
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }
                val row = buildRow(null, title, pref.summary, toggle, true, pref, toggle)
                rows += row
                row.view.setOnClickListener {
                    val key = pref.key ?: return@setOnClickListener
                    val next = !toggle.isChecked
                    val apply = {
                        if (save(key, next)) {
                            toggle.isChecked = next
                            refresh()
                            if (next && key == "force_disable_emojis") {
                                AlertDialogWpp(activity)
                                    .setTitle(activity.getString(R.string.force_disable_emojis_alert_title))
                                    .setMessage(activity.getString(R.string.force_disable_emojis_alert_msg))
                                    .setPositiveButton(activity.getString(android.R.string.ok), null)
                                    .show()
                            }
                        }
                    }
                    if (next && key in WaeRules.NEEDS_STORAGE) nav.withStorage(apply) else apply()
                }
            }

            pref.type == WaePref.Type.SEEKBAR || pref.type == WaePref.Type.FLOAT_SEEKBAR -> {
                val value = newText(false)
                val row = buildRow(null, title, pref.summary, value, pref = pref, trailingText = value)
                rows += row
                row.view.setOnClickListener { showSeekDialog(pref) }
            }

            pref.type == WaePref.Type.COLOR -> {
                val swatch = View(activity)
                val holder = FrameLayout(activity).apply {
                    addView(swatch, FrameLayout.LayoutParams(dp(28f), dp(28f), Gravity.CENTER))
                }
                val row = buildRow(null, title, pref.summary, holder, pref = pref, swatch = swatch)
                rows += row
                row.view.setOnClickListener { showColorDialog(pref) }
            }

            pref.type == WaePref.Type.LINK -> {
                val chevron = style.chevron?.newDrawable(activity.resources)?.let { drawable ->
                    ImageView(activity).apply { setImageDrawable(drawable.mutate()) }
                }
                val row = buildRow(null, title, pref.summary, chevron, pref = pref)
                rows += row
                row.view.setOnClickListener {
                    val page = WaeSettingsHost.pageForFragment(pref.fragment) ?: return@setOnClickListener
                    nav.openPage(page, pref.title ?: "")
                }
            }

            else -> {
                val row = buildRow(null, title, pref.summary, pref = pref)
                rows += row
                row.view.setOnClickListener {
                    when (pref.type) {
                        WaePref.Type.LIST -> showListDialog(pref)
                        WaePref.Type.MULTI_LIST -> showMultiDialog(pref)
                        else -> showTextDialog(pref)
                    }
                }
            }
        }
    }

    /** Re-reads every value, for example when coming back from a sub-page. */
    fun refresh() {
        for (row in rows) {
            val pref = row.pref ?: continue
            val key = pref.key
            val special = pref.type == WaePref.Type.EXTERNAL ||
                    (pref.type == WaePref.Type.LINK && pref.fragment == null)
            when {
                special -> nav.specialSummary(pref)?.let(row::setSummary)

                pref.type == WaePref.Type.SWITCH && key != null -> {
                    val checked = WaePrefStore.getBoolean(key, pref.defaultValue == "true")
                    row.toggle?.isChecked = checked
                    row.setSummary((if (checked) pref.summaryOn else pref.summaryOff) ?: pref.summary)
                }

                pref.type == WaePref.Type.LIST && key != null -> {
                    val entry = entryFor(pref, WaePrefStore.getString(key, pref.defaultValue))
                    row.setSummary(
                        when {
                            pref.summary?.contains("%s") == true -> pref.summary.toString().replace("%s", entry ?: "")
                            entry != null -> entry
                            else -> pref.summary
                        }
                    )
                }

                pref.type == WaePref.Type.MULTI_LIST && key != null -> {
                    val values = currentSet(pref)
                    val labels = pref.entryValues?.indices
                        ?.filter { pref.entryValues[it].toString() in values }
                        ?.mapNotNull { pref.entries?.getOrNull(it) }
                        .orEmpty()
                    row.setSummary(if (labels.isEmpty()) pref.summary else TextUtils.join(", ", labels))
                }

                pref.type == WaePref.Type.TEXT && key != null -> {
                    val value = WaePrefStore.getString(key, pref.defaultValue)
                    row.setSummary(if (value.isNullOrEmpty()) pref.summary else value)
                }

                (pref.type == WaePref.Type.SEEKBAR || pref.type == WaePref.Type.FLOAT_SEEKBAR) && key != null ->
                    row.trailing?.text = formatNumber(pref, currentNumber(pref))

                pref.type == WaePref.Type.COLOR && key != null -> {
                    val color = WaePrefStore.getInt(key, 0)
                    row.swatch?.background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(color)
                        setStroke(dp(1f), style.secondaryColor and 0x66FFFFFF)
                    }
                    row.swatch?.visibility = if (color == 0) View.INVISIBLE else View.VISIBLE
                    row.setSummary(if (color == 0) activity.getString(R.string.wae_color_default) else pref.summary)
                }
            }
            val allowed = WaeRules.isAllowed(key)
            if (!allowed && pref.type == WaePref.Type.SWITCH && key != null && row.toggle?.isChecked == true) {
                // Same as the module app: an option ruled out by another one is switched off.
                if (WaePrefStore.put(activity, key, false)) row.toggle.isChecked = false
            }
            val enabled = pref.enabled && allowed && isDependencyMet(pref)
            row.view.isEnabled = enabled
            row.view.alpha = if (enabled) 1f else 0.38f
        }
        onRefresh?.invoke()
    }

    private fun isDependencyMet(pref: WaePref): Boolean {
        val dependency = pref.dependency ?: return true
        return WaePrefStore.getBoolean(dependency, WaePrefIndex.defaultBoolean(dependency))
    }

    private fun entryFor(pref: WaePref, value: String?): String? {
        val index = pref.entryValues?.indexOfFirst { it.toString() == value } ?: -1
        return pref.entries?.getOrNull(index)?.toString()
    }

    private fun currentSet(pref: WaePref): Set<String> {
        val key = pref.key ?: return emptySet()
        if (WaePrefStore.has(key)) return WaePrefStore.getStringSet(key)
        // Multi-select defaults point to an array.
        return pref.entryValues?.takeIf { pref.defaultValue != null }?.map { it.toString() }?.toSet().orEmpty()
    }

    fun save(key: String, value: Any?): Boolean {
        val ok = WaePrefStore.put(activity, key, value)
        if (!ok) Toast.makeText(activity, R.string.wae_save_failed, Toast.LENGTH_LONG).show()
        return ok
    }

    // ---- dialogs -----------------------------------------------------------------------

    fun dialogBody(): LinearLayout = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(24f), dp(8f), dp(24f), 0)
    }

    /** A single-choice list with radio buttons, like WhatsApp's own setting dialogs. */
    fun showChoiceDialog(
        title: CharSequence?,
        message: CharSequence?,
        labels: List<CharSequence>,
        checked: Int,
        onChoice: (Int) -> Unit,
    ) {
        val body = dialogBody().apply { setPadding(dp(8f), dp(8f), dp(24f), 0) }
        if (!message.isNullOrEmpty()) {
            body.addView(newText(false).apply {
                text = message
                setPadding(dp(16f), 0, 0, dp(8f))
            })
        }
        val group = RadioGroup(activity)
        val tint = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(style.accent, style.secondaryColor)
        )
        var dialog: AlertDialogWpp? = null
        labels.forEachIndexed { index, label ->
            val button = RadioButton(activity).apply {
                id = View.generateViewId()
                text = label
                buttonTintList = tint
                style.title?.applyTo(this)
                minHeight = dp(52f)
                setPadding(dp(16f), 0, 0, 0)
                isChecked = index == checked
            }
            group.addView(button)
            button.setOnClickListener {
                dialog?.dismiss()
                onChoice(index)
            }
        }
        body.addView(group)
        dialog = AlertDialogWpp(activity)
            .setTitle(title?.toString())
            .setView(ScrollView(activity).apply { addView(body) })
            .setNegativeButton(activity.getString(android.R.string.cancel), null)
        dialog.show()
    }

    private fun showListDialog(pref: WaePref) {
        val key = pref.key ?: return
        val entries = pref.entries ?: return
        val values = pref.entryValues ?: return
        val current = WaePrefStore.getString(key, pref.defaultValue)
        val message = pref.summary?.takeIf { !it.contains("%s") }
        showChoiceDialog(pref.title, message, entries.toList(), values.indexOfFirst { it.toString() == current }) { index ->
            val value = values.getOrNull(index)?.toString() ?: return@showChoiceDialog
            if (save(key, value)) refresh()
        }
    }

    private fun showMultiDialog(pref: WaePref) {
        val key = pref.key ?: return
        val entries = pref.entries?.map { it.toString() }?.toTypedArray() ?: return
        val values = pref.entryValues?.map { it.toString() } ?: return
        val selected = currentSet(pref).toMutableSet()
        val checked = BooleanArray(values.size) { values[it] in selected }
        AlertDialogWpp(activity)
            .setTitle(pref.title?.toString())
            .setMultiChoiceItems(entries, checked) { _, which, isChecked ->
                if (isChecked) selected += values[which] else selected -= values[which]
            }
            .setNegativeButton(activity.getString(android.R.string.cancel), null)
            .setPositiveButton(activity.getString(android.R.string.ok)) { _, _ ->
                if (save(key, selected.toSet())) refresh()
            }
            .show()
    }

    fun newInput(value: String?) = EditText(activity).apply {
        setText(value)
        setSelection(text.length)
        style.title?.applyTo(this)
        backgroundTintList = ColorStateList.valueOf(style.accent)
        highlightColor = style.accent and 0x55FFFFFF
    }

    /** A text prompt in a WhatsApp dialog. */
    fun showInputDialog(
        title: CharSequence?,
        message: CharSequence?,
        value: String?,
        hint: CharSequence? = null,
        maxLength: Int = 0,
        extra: View? = null,
        onDone: (String) -> Unit,
    ): EditText {
        val input = newInput(value).apply {
            this.hint = hint
            if (maxLength > 0) filters = arrayOf(InputFilter.LengthFilter(maxLength))
        }
        val body = dialogBody()
        if (!message.isNullOrEmpty()) body.addView(newText(false).apply { text = message })
        body.addView(input)
        extra?.let(body::addView)
        AlertDialogWpp(activity)
            .setTitle(title?.toString())
            .setView(body)
            .setNegativeButton(activity.getString(android.R.string.cancel), null)
            .setPositiveButton(activity.getString(android.R.string.ok)) { _, _ -> onDone(input.text.toString()) }
            .show()
        input.requestFocus()
        return input
    }

    private fun showTextDialog(pref: WaePref) {
        val key = pref.key ?: return
        showInputDialog(
            pref.title, pref.summary, WaePrefStore.getString(key, pref.defaultValue),
            maxLength = pref.maxLength,
        ) { text -> if (save(key, text)) refresh() }
    }

    private fun currentNumber(pref: WaePref): Float {
        val key = pref.key ?: return pref.min
        val def = pref.defaultValue?.toFloatOrNull() ?: pref.min
        return if (pref.type == WaePref.Type.FLOAT_SEEKBAR) WaePrefStore.getFloat(key, def)
        else WaePrefStore.getInt(key, def.roundToInt()).toFloat()
    }

    private fun formatNumber(pref: WaePref, value: Float): String =
        if (pref.type == WaePref.Type.FLOAT_SEEKBAR) String.format(Locale.getDefault(), "%.2f", value)
        else value.roundToInt().toString()

    @SuppressLint("SetTextI18n")
    private fun showSeekDialog(pref: WaePref) {
        val key = pref.key ?: return
        val isFloat = pref.type == WaePref.Type.FLOAT_SEEKBAR
        val steps = if (isFloat) 100 else (pref.max - pref.min).roundToInt().coerceAtLeast(1)
        fun toValue(progress: Int) = if (isFloat) pref.min + (pref.max - pref.min) * progress / steps
        else pref.min + progress

        fun toProgress(value: Float) = if (isFloat) ((value - pref.min) / (pref.max - pref.min) * steps).roundToInt()
        else (value - pref.min).roundToInt()

        val label = newText(true).apply { gravity = Gravity.CENTER }
        val seek = SeekBar(activity).apply {
            max = steps
            progress = toProgress(currentNumber(pref))
            progressTintList = ColorStateList.valueOf(style.accent)
            thumbTintList = ColorStateList.valueOf(style.accent)
            setPadding(dp(8f), dp(16f), dp(8f), dp(8f))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                    label.text = formatNumber(pref, toValue(progress))
                }

                override fun onStartTrackingTouch(bar: SeekBar) = Unit
                override fun onStopTrackingTouch(bar: SeekBar) = Unit
            })
        }
        label.text = formatNumber(pref, toValue(seek.progress))
        val body = dialogBody()
        if (!pref.summary.isNullOrEmpty()) body.addView(newText(false).apply { text = pref.summary })
        body.addView(label, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(16f) })
        body.addView(seek)
        AlertDialogWpp(activity)
            .setTitle(pref.title?.toString())
            .setView(body)
            .setNegativeButton(activity.getString(android.R.string.cancel), null)
            .setPositiveButton(activity.getString(android.R.string.ok)) { _, _ ->
                val value = toValue(seek.progress)
                val stored: Any = if (isFloat) value else value.roundToInt()
                if (save(key, stored)) refresh()
            }
            .show()
    }

    private fun showColorDialog(pref: WaePref) {
        val key = pref.key ?: return
        val current = WaePrefStore.getInt(key, 0)
        val preview = View(activity)
        val input = newInput(if (current == 0) "" else String.format("#%08X", current)).apply {
            hint = activity.getString(R.string.wae_color_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
        }

        fun parse(): Int? = runCatching {
            val raw = input.text.toString().trim()
            if (raw.isEmpty()) 0 else Color.parseColor(if (raw.startsWith("#")) raw else "#$raw")
        }.getOrNull()

        fun paint() {
            preview.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(parse() ?: 0)
                setStroke(dp(1f), style.secondaryColor and 0x66FFFFFF)
            }
        }
        input.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun afterTextChanged(s: android.text.Editable?) = paint()
        })
        paint()

        val swatches = LinearLayout(activity).apply { setPadding(0, dp(16f), 0, dp(8f)) }
        val presets = intArrayOf(
            0xFF1DAA61.toInt(), 0xFF25D366.toInt(), 0xFF53BDEB.toInt(), 0xFF7F66FF.toInt(),
            0xFFFF5C93.toInt(), 0xFFFFA930.toInt(), 0xFF111B21.toInt(), 0xFFFFFFFF.toInt(),
        )
        for (color in presets) {
            val dot = View(activity).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(color)
                    setStroke(dp(1f), style.secondaryColor and 0x66FFFFFF)
                }
                setOnClickListener { input.setText(String.format("#%08X", color)) }
            }
            swatches.addView(dot, LinearLayout.LayoutParams(0, dp(32f), 1f).apply { marginEnd = dp(8f) })
        }
        val line = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(preview, LinearLayout.LayoutParams(dp(32f), dp(32f)).apply { marginEnd = dp(16f) })
            addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        val body = dialogBody().apply {
            addView(line)
            addView(swatches)
        }
        AlertDialogWpp(activity)
            .setTitle(pref.title?.toString())
            .setView(body)
            .setNegativeButton(activity.getString(R.string.wae_color_default)) { _, _ ->
                if (save(key, 0)) refresh()
            }
            .setPositiveButton(activity.getString(android.R.string.ok)) { _, _ ->
                val color = parse()
                if (color == null) {
                    Toast.makeText(activity, R.string.wae_color_hint, Toast.LENGTH_SHORT).show()
                } else if (save(key, color)) {
                    refresh()
                }
            }
            .show()
    }
}
