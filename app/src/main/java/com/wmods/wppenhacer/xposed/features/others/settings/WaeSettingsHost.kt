package com.wmods.wppenhacer.xposed.features.others.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.highcapable.kavaref.KavaRef.Companion.resolve
import com.highcapable.yukihookapi.extension.kavaref.hook
import com.wmods.wppenhacer.BuildConfig
import com.wmods.wppenhacer.R
import com.wmods.wppenhacer.provider.ModuleBackend
import com.wmods.wppenhacer.xposed.core.Feature
import com.wmods.wppenhacer.xposed.core.WppCore
import com.wmods.wppenhacer.xposed.core.components.AlertDialogWpp
import com.wmods.wppenhacer.xposed.utils.Utils
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/**
 * WA Enhancer lives inside WhatsApp: a "Wa Enhancer" row in WhatsApp's settings opens the
 * module's settings in WhatsApp's own screens, with WhatsApp's toolbar, rows, switches,
 * dialogs and theme. The module app has no screens of its own.
 */
class WaeSettingsHost(classLoader: ClassLoader, preferences: SharedPreferences) :
    Feature(classLoader, preferences) {

    override fun getPluginName() = "WA Enhancer Settings"

    private val pages = WeakHashMap<Activity, WaeSettingsPage>()

    @Volatile
    private var crashChecked = false

    override fun doHook() {
        WppCore.addListenerActivity { activity, type ->
            runCatching { onActivityEvent(activity, type) }.onFailure(::log)
        }
        Activity::class.java.resolve().firstMethod {
            name = "onActivityResult"
            parameters(Int::class, Int::class, Intent::class.java)
        }.hook {
            after {
                val activity = instance as? Activity ?: return@after
                runCatching {
                    WaeResults.dispatch(activity, args[0] as Int, args[1] as Int, args[2] as Intent?)
                }.onFailure(::log)
            }
        }
    }

    private fun onActivityEvent(activity: Activity, type: WppCore.ActivityChangeState.ChangeType) {
        val name = activity.javaClass.name
        if (type == WppCore.ActivityChangeState.ChangeType.RESUMED && !crashChecked) {
            crashChecked = true
            activity.window?.decorView?.postDelayed({ WaeCrash.offer(activity) }, 1500)
        }
        if (type == WppCore.ActivityChangeState.ChangeType.RESUMED &&
            !(name == HOST_ACTIVITY && activity.intent?.hasExtra(EXTRA_PAGE) == true)
        ) watchForSettings(activity)
        when {
            name == HOST_ACTIVITY && activity.intent?.hasExtra(EXTRA_PAGE) == true -> when (type) {
                WppCore.ActivityChangeState.ChangeType.CREATED -> hijack(activity)
                WppCore.ActivityChangeState.ChangeType.RESUMED -> pages[activity]?.refresh()
                WppCore.ActivityChangeState.ChangeType.PAUSED ->
                    if (activity.isFinishing && activity.intent.getStringExtra(EXTRA_PAGE) == PAGE_ROOT &&
                        WaePrefStore.pendingRestart
                    ) {
                        // FeatureLoader asks to restart WhatsApp on the next screen.
                        WaePrefStore.clearPendingRestart()
                        WppCore.setPrivBoolean("need_restart", true)
                    }

                WppCore.ActivityChangeState.ChangeType.DESTROYED -> pages.remove(activity)
                else -> Unit
            }
        }
    }

    // ---- the entry in WhatsApp settings --------------------------------------------------

    /**
     * WhatsApp's settings list differs with its settings style: a screen of its own, or a
     * "You" tab inside the home screen, each with its own row components. The entry goes
     * after the "Privacy" row wherever and whenever that row shows up.
     */
    private fun watchForSettings(activity: Activity) {
        val decor = activity.window?.decorView ?: return
        if (decor.getTag(WATCH_TAG_KEY) != null) return
        val privacyId = id(activity, "privacy_preference").takeIf { it != 0 } ?: return
        val activityRef = WeakReference(activity)
        decor.setTag(WATCH_TAG_KEY, true)
        decor.viewTreeObserver.addOnGlobalLayoutListener {
            val host = activityRef.get() ?: return@addOnGlobalLayoutListener
            val template = decor.findViewById<View>(privacyId) ?: return@addOnGlobalLayoutListener
            val container = template.parent as? ViewGroup ?: return@addOnGlobalLayoutListener
            if (template.width == 0 || container.findViewWithTag<View>(ENTRY_TAG) != null) return@addOnGlobalLayoutListener
            decor.post {
                if (container.findViewWithTag<View>(ENTRY_TAG) != null) return@post
                runCatching {
                    val entry = buildEntry(host, template) ?: return@post
                    container.addView(entry, container.indexOfChild(template) + 1)
                }.onFailure(::log)
            }
        }
    }

    private fun buildEntry(activity: Activity, template: View): View? {
        // Classic rows and WDS list items name their parts differently.
        fun <T : View> part(type: Class<T>, vararg names: String): T? = names.firstNotNullOfOrNull { name ->
            id(activity, name).takeIf { it != 0 }?.let { template.findViewById<View>(it) }
                ?.takeIf { type.isInstance(it) && it.visibility == View.VISIBLE }?.let(type::cast)
        }
        val shown = mutableListOf<View>()
        fun walk(view: View) {
            if (view.visibility != View.VISIBLE) return
            if (view is TextView || view is ImageView) shown += view
            if (view is ViewGroup) for (i in 0 until view.childCount) walk(view.getChildAt(i))
        }
        walk(template)
        val texts0 = shown.filterIsInstance<TextView>().filter { !it.text.isNullOrEmpty() }
        val title = part(TextView::class.java, "row_text", "list_item_title") ?: texts0.firstOrNull() ?: return null
        val subtitle = part(TextView::class.java, "row_subtext", "list_item_description")
            ?: texts0.firstOrNull { it !== title }
        val icon = part(ImageView::class.java, "row_addon_start", "list_item_icon")
            ?: shown.filterIsInstance<ImageView>().firstOrNull { it.drawable != null && xOfStatic(it, template) < xOfStatic(title, template) }

        fun xOf(view: View): Int {
            val a = IntArray(2)
            val b = IntArray(2)
            view.getLocationInWindow(a)
            template.getLocationInWindow(b)
            return a[0] - b[0]
        }

        val row = LinearLayout(activity).apply {
            tag = ENTRY_TAG
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = template.height
            background = template.background?.constantState?.newDrawable(activity.resources)?.mutate()
                ?: TypedValue().let { value ->
                    // WDS list items draw their ripple themselves.
                    activity.theme.resolveAttribute(android.R.attr.selectableItemBackground, value, true)
                    activity.getDrawable(value.resourceId)
                }
            isClickable = true
            isFocusable = true
            contentDescription = activity.getString(R.string.app_name)
            setOnClickListener { open(activity, PAGE_ROOT, activity.getString(R.string.app_name)) }
        }
        val textStart = xOf(title)
        if (icon != null && icon.width > 0) {
            val iconStart = xOf(icon)
            row.addView(ImageView(activity).apply {
                setImageResource(R.drawable.ic_wae_entry)
                scaleType = ImageView.ScaleType.CENTER
                imageTintList = icon.imageTintList
                    ?: ColorStateList.valueOf(subtitle?.currentTextColor ?: title.currentTextColor)
            }, LinearLayout.LayoutParams(icon.width, icon.height).apply {
                marginStart = iconStart
                marginEnd = (textStart - iconStart - icon.width).coerceAtLeast(0)
            })
        }
        val texts = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(activity).apply {
            WaeTextStyle.of(title).applyTo(this)
            text = activity.getString(R.string.app_name)
        })
        val gap = if (subtitle != null && subtitle.height > 0) {
            val a = IntArray(2)
            val b = IntArray(2)
            subtitle.getLocationInWindow(a)
            title.getLocationInWindow(b)
            (a[1] - b[1] - title.height).coerceAtLeast(0)
        } else 0
        texts.addView(TextView(activity).apply {
            if (subtitle != null) WaeTextStyle.of(subtitle).applyTo(this)
            else setTextColor(title.currentTextColor and 0xA0FFFFFF.toInt())
            text = activity.getString(R.string.wae_entry_sum)
        }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = gap })
        val end = (template.width - (xOf(title) + title.width)).coerceIn(dp(activity, 16f), dp(activity, 32f))
        row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            if (icon == null) marginStart = textStart
            marginEnd = end
        })
        return row
    }

    // ---- the settings screens ------------------------------------------------------------

    /**
     * Takes over WhatsApp's chat settings screen once it is laid out: its rows give the exact
     * WhatsApp look, then its list is replaced by the WA Enhancer page. The toolbar, the
     * window, the theme and back navigation all stay WhatsApp's.
     */
    private fun hijack(activity: Activity) {
        val decor = activity.window?.decorView ?: return
        val activityRef = WeakReference(activity)
        decor.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                val host = activityRef.get()
                val scroll = host?.let { it.findViewById<View>(id(it, "settings_chat_scroll_root")) }
                if (host == null || scroll == null || scroll.width == 0) {
                    if (host == null) decor.viewTreeObserver.removeOnPreDrawListener(this)
                    return true
                }
                decor.viewTreeObserver.removeOnPreDrawListener(this)
                runCatching { install(host, scroll) }.onFailure(::log)
                return false
            }
        })
    }

    private fun install(activity: Activity, original: View) {
        val style = WaeStyle.capture(activity, original)
        val pageId = activity.intent.getStringExtra(EXTRA_PAGE) ?: PAGE_ROOT
        val title = activity.intent.getCharSequenceExtra(EXTRA_TITLE)
            ?: activity.getString(R.string.app_name)
        setToolbarTitle(activity, title)
        WaePrefIndex.all(activity)

        val screen = Screen(activity)
        val page = WaeSettingsPage(activity, style, screen)
        screen.page = page
        val builder = WaePages(activity, page, screen, screen)

        when (pageId) {
            PAGE_ROOT -> builder.root(
                searchInToolbar = screen.addToolbarAction(R.drawable.ic_wae_search, activity.getString(R.string.wae_search)) {
                    open(activity, PAGE_SEARCH, activity.getString(R.string.wae_search))
                }
            )

            PAGE_SEARCH -> installSearch(activity, page, builder)
            PAGE_RECORDINGS -> builder.recordings()
            PAGE_BACKUP -> builder.backup()
            PAGE_ABOUT -> builder.about()
            PAGE_THEMES -> builder.themes()
            PAGE_THEME_EDIT -> builder.themeEditor(activity.intent.getStringExtra(EXTRA_FOLDER).orEmpty())
            PAGE_CRASH -> builder.crash()
            else -> WaePrefIndex.XML_PAGES[pageId]?.let {
                page.addSections(WaePrefModel.parse(activity.resources, it))
            }
        }

        val parent = original.parent as? ViewGroup ?: return
        val scroll: ScrollView = page.wrapInScroll()
        val params = when (val lp = original.layoutParams) {
            is LinearLayout.LayoutParams -> LinearLayout.LayoutParams(lp)
            is ViewGroup.MarginLayoutParams -> ViewGroup.MarginLayoutParams(lp)
            else -> ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        scroll.setPadding(original.paddingLeft, original.paddingTop, original.paddingRight, original.paddingBottom)
        original.visibility = View.GONE
        parent.addView(scroll, parent.indexOfChild(original) + 1, params)
        pages[activity] = page
    }

    /** The search field replaces the toolbar title, as in WhatsApp's own searches. */
    private fun installSearch(activity: Activity, page: WaeSettingsPage, builder: WaePages) {
        val field = EditText(activity).apply {
            hint = activity.getString(R.string.search_features_hint)
            page.style.title?.applyTo(this)
            setHintTextColor(page.style.secondaryColor)
            background = null
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            inputType = InputType.TYPE_CLASS_TEXT
            setPadding(0, 0, page.dp(16f), 0)
        }
        val toolbar = toolbar(activity)
        if (toolbar != null) {
            textViews(toolbar).forEach { it.visibility = View.GONE }
            toolbar.addView(field)
            field.layoutParams = field.layoutParams.apply { width = ViewGroup.LayoutParams.MATCH_PARENT }
        } else {
            page.content.addView(field, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(page.plainStart, 0, page.style.rowEnd, 0) })
        }
        val pending = Runnable { builder.search(field.text.toString()) }
        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                field.removeCallbacks(pending)
                field.postDelayed(pending, 150)
            }
        })
        builder.search("")
        field.post {
            field.requestFocus()
            (activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                .showSoftInput(field, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun toolbar(activity: Activity): ViewGroup? =
        id(activity, "toolbar").takeIf { it != 0 }?.let { activity.findViewById<View>(it) as? ViewGroup }

    private fun textViews(group: ViewGroup): List<TextView> {
        val labels = mutableListOf<TextView>()
        fun walk(view: ViewGroup) {
            for (i in 0 until view.childCount) {
                when (val child = view.getChildAt(i)) {
                    is EditText -> Unit
                    is TextView -> if (!child.text.isNullOrEmpty()) labels += child
                    is ViewGroup -> walk(child)
                }
            }
        }
        walk(group)
        return labels
    }

    private fun setToolbarTitle(activity: Activity, title: CharSequence) {
        val oldTitle = activity.title?.toString()
        activity.title = title
        val labels = textViews(toolbar(activity) ?: return)
        (labels.firstOrNull { it.text.toString() == oldTitle } ?: labels.firstOrNull())?.text = title
    }

    /** Navigation, toolbar and module access for one hijacked activity. */
    private inner class Screen(private val activity: Activity) : WaeNav, WaePages.Host {
        lateinit var page: WaeSettingsPage
        private val special = WaeSpecialPrefs(activity, this)

        override fun openPage(page: String, title: CharSequence, extras: Map<String, String>) =
            open(activity, page, title, extras)

        override fun specialSummary(pref: WaePref) = special.summary(pref)

        override fun onSpecial(page: WaeSettingsPage, pref: WaePref) = special.open(page, pref)

        override fun withStorage(action: () -> Unit) {
            WaeModule.callAsync(activity, ModuleBackend.STATUS) { result ->
                if (result == null || result.getBoolean(ModuleBackend.KEY_STORAGE, false)) {
                    action()
                    return@callAsync
                }
                AlertDialogWpp(activity)
                    .setTitle(activity.getString(R.string.storage_permission))
                    .setMessage(activity.getString(R.string.wae_storage_needed))
                    .setNegativeButton(activity.getString(android.R.string.cancel), null)
                    .setPositiveButton(activity.getString(R.string.allow)) { _, _ ->
                        val target = Uri.fromParts("package", BuildConfig.APPLICATION_ID, null)
                        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, target)
                        } else {
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, target)
                        }
                        runCatching { activity.startActivity(intent) }.onFailure(::log)
                    }
                    .show()
            }
        }

        override fun askRestart() {
            AlertDialogWpp(activity)
                .setMessage(activity.getString(R.string.restart_wpp))
                .setNegativeButton(activity.getString(R.string.no), null)
                .setPositiveButton(activity.getString(R.string.yes)) { _, _ -> Utils.doRestart(activity) }
                .show()
        }

        override fun addToolbarAction(icon: Int, title: CharSequence, onClick: () -> Unit): Boolean {
            val toolbar = toolbar(activity) ?: return false
            val getMenu = generateSequence<Class<*>>(toolbar.javaClass) { it.superclass }
                .flatMap { it.declaredMethods.asSequence() }
                .firstOrNull {
                    it.name == "getMenu" && it.parameterCount == 0 && Menu::class.java.isAssignableFrom(it.returnType)
                } ?: return false
            val menu = runCatching {
                getMenu.isAccessible = true
                getMenu.invoke(toolbar) as? Menu
            }.getOrNull() ?: return false
            val navButton = activity.findViewById<View>(id(activity, "wds_toolbar_nav_button")) as? ImageButton
            val tint = navButton?.imageTintList
                ?: ColorStateList.valueOf(textViews(toolbar).firstOrNull()?.currentTextColor ?: page.style.primaryColor)
            val drawable = activity.getDrawable(icon)?.mutate()?.apply { setTintList(tint) }
            menu.add(title).apply {
                this.icon = drawable
                setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
                setOnMenuItemClickListener { onClick(); true }
            }
            return true
        }
    }

    companion object {
        private val WATCH_TAG_KEY = R.id.wae_settings_watch

        private fun xOfStatic(view: View, template: View): Int {
            val a = IntArray(2)
            val b = IntArray(2)
            view.getLocationInWindow(a)
            template.getLocationInWindow(b)
            return a[0] - b[0]
        }

        const val HOST_ACTIVITY = "com.whatsapp.settings.ui.chats.SettingsChat"
        const val EXTRA_PAGE = "wae_settings_page"
        const val EXTRA_TITLE = "wae_settings_title"
        const val EXTRA_FOLDER = "wae_settings_folder"
        private const val ENTRY_TAG = "wae_settings_entry"

        const val PAGE_ROOT = "root"
        const val PAGE_GENERAL = "general"
        const val PAGE_PRIVACY = "privacy"
        const val PAGE_MEDIA = "media"
        const val PAGE_CUSTOM = "customization"
        const val PAGE_SEARCH = "search"
        const val PAGE_RECORDINGS = "recordings"
        const val PAGE_BACKUP = "backup"
        const val PAGE_ABOUT = "about"
        const val PAGE_THEMES = "themes"
        const val PAGE_THEME_EDIT = "theme_edit"
        const val PAGE_CRASH = "crash"

        private fun id(activity: Activity, name: String) =
            activity.resources.getIdentifier(name, "id", activity.packageName)

        private fun dp(activity: Activity, value: Float) = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, value, activity.resources.displayMetrics
        ).toInt()

        /** Opens a WA Enhancer page in WhatsApp. */
        fun open(activity: Activity, page: String, title: CharSequence, extras: Map<String, String> = emptyMap()) {
            val intent = Intent().setClassName(activity, HOST_ACTIVITY)
                .putExtra(EXTRA_PAGE, page)
                .putExtra(EXTRA_TITLE, title)
            extras.forEach { (key, value) -> intent.putExtra(key, value) }
            runCatching { activity.startActivity(intent) }.onFailure { Utils.showToast(it.message, 0) }
        }

        fun pageForFragment(fragment: String?): String? = when (fragment?.substringAfterLast('$')) {
            "HomeGeneralPreference" -> "general_home"
            "HomeScreenGeneralPreference" -> "general_homescreen"
            "ConversationGeneralPreference" -> "general_conversation"
            else -> null
        }
    }
}
