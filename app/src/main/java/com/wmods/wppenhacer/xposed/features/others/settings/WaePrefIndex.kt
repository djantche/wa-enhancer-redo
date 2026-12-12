package com.wmods.wppenhacer.xposed.features.others.settings

import android.content.Context
import com.wmods.wppenhacer.R

/** Every option of every page, read once, for search and for defaults across pages. */
object WaePrefIndex {

    class Entry(val pref: WaePref, val page: String, val path: List<CharSequence>)

    /** Pages built from the module's XML, and their place under the home page. */
    val XML_PAGES = linkedMapOf(
        WaeSettingsHost.PAGE_GENERAL to R.xml.fragment_general,
        "general_home" to R.xml.preference_general_home,
        "general_homescreen" to R.xml.preference_general_homescreen,
        "general_conversation" to R.xml.preference_general_conversation,
        WaeSettingsHost.PAGE_PRIVACY to R.xml.fragment_privacy,
        WaeSettingsHost.PAGE_MEDIA to R.xml.fragment_media,
        WaeSettingsHost.PAGE_CUSTOM to R.xml.fragment_customization,
    )

    @Volatile
    private var entries: List<Entry>? = null
    private val defaults = HashMap<String, String?>()

    fun pageTitle(context: Context, page: String): CharSequence = when (page) {
        WaeSettingsHost.PAGE_GENERAL -> context.getString(R.string.general)
        "general_home" -> context.getString(R.string.general)
        "general_homescreen" -> context.getString(R.string.home_screen)
        "general_conversation" -> context.getString(R.string.conversation)
        WaeSettingsHost.PAGE_PRIVACY -> context.getString(R.string.privacy)
        WaeSettingsHost.PAGE_MEDIA -> context.getString(R.string.media)
        WaeSettingsHost.PAGE_CUSTOM -> context.getString(R.string.perso)
        else -> context.getString(R.string.app_name)
    }

    private fun pagePath(context: Context, page: String): List<CharSequence> =
        if (page.startsWith("general_")) listOf(context.getString(R.string.general), pageTitle(context, page))
        else listOf(pageTitle(context, page))

    fun all(context: Context): List<Entry> {
        entries?.let { return it }
        synchronized(this) {
            entries?.let { return it }
            val list = mutableListOf<Entry>()
            for ((page, xml) in XML_PAGES) {
                val sections = runCatching { WaePrefModel.parse(context.resources, xml) }.getOrDefault(emptyList())
                for (section in sections) for (pref in section.prefs) {
                    if (pref.title.isNullOrEmpty()) continue
                    if (pref.type == WaePref.Type.LINK && pref.fragment != null) continue
                    val path = pagePath(context, page) + listOfNotNull(section.title)
                    list += Entry(pref, page, path)
                    pref.key?.let { defaults[it] = pref.defaultValue }
                }
            }
            entries = list
            return list
        }
    }

    fun defaultValue(key: String): String? = synchronized(this) { defaults[key] }

    fun defaultBoolean(key: String): Boolean = defaultValue(key) == "true"
}
