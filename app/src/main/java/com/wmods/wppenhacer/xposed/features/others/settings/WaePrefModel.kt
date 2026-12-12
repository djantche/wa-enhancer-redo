package com.wmods.wppenhacer.xposed.features.others.settings

import android.content.res.Resources
import android.content.res.XmlResourceParser
import org.xmlpull.v1.XmlPullParser

/** One option read from the module's preference XML. */
data class WaePref(
    val type: Type,
    val key: String?,
    val title: CharSequence?,
    val summary: CharSequence?,
    val summaryOn: CharSequence?,
    val summaryOff: CharSequence?,
    val defaultValue: String?,
    val entries: Array<CharSequence>?,
    val entryValues: Array<CharSequence>?,
    val dependency: String?,
    val min: Float,
    val max: Float,
    val fragment: String?,
    val enabled: Boolean,
    /** The preference class, without package, for options with their own editor. */
    val tag: String,
    val directory: Boolean,
    val maxLength: Int,
) {
    enum class Type { SWITCH, LIST, MULTI_LIST, TEXT, SEEKBAR, FLOAT_SEEKBAR, COLOR, LINK, EXTERNAL }
}

/** A titled group of options; [title] is null for the options above the first category. */
data class WaeSection(val title: CharSequence?, val prefs: List<WaePref>)

/**
 * Reads the module's own preference screens so the in-WhatsApp settings always show
 * exactly the options the module offers, without a second copy to maintain.
 */
object WaePrefModel {

    fun parse(res: Resources, xmlRes: Int): List<WaeSection> {
        val sections = mutableListOf<WaeSection>()
        var currentTitle: CharSequence? = null
        var current = mutableListOf<WaePref>()
        val parser = res.getXml(xmlRes)
        parser.use { xml ->
            while (true) {
                val event = xml.next()
                if (event == XmlPullParser.END_DOCUMENT) break
                if (event != XmlPullParser.START_TAG) continue
                val tag = xml.name
                if (tag == "PreferenceScreen") continue
                if (tag == "PreferenceCategory") {
                    if (current.isNotEmpty() || currentTitle != null) {
                        sections += WaeSection(currentTitle, current)
                    }
                    currentTitle = text(res, xml, "title")
                    current = mutableListOf()
                    continue
                }
                val pref = readPref(res, xml, typeOf(tag) ?: continue, tag.substringAfterLast('.'))
                if (pref.key !in WaeRules.HIDDEN) current += pref
            }
        }
        if (current.isNotEmpty() || currentTitle != null) sections += WaeSection(currentTitle, current)
        return sections.filter { it.prefs.isNotEmpty() }
    }

    private fun typeOf(tag: String): WaePref.Type? = when (tag.substringAfterLast('.')) {
        "MaterialSwitchPreference", "SwitchPreference", "SwitchPreferenceCompat" -> WaePref.Type.SWITCH
        "ListPreference" -> WaePref.Type.LIST
        "MultiSelectListPreference" -> WaePref.Type.MULTI_LIST
        "EditTextPreference", "LimitedEditTextPreference" -> WaePref.Type.TEXT
        "SeekBarPreference" -> WaePref.Type.SEEKBAR
        "FloatSeekBarPreference" -> WaePref.Type.FLOAT_SEEKBAR
        "FeatureColorPreferenceCompat", "ColorPreferenceCompat" -> WaePref.Type.COLOR
        "Preference" -> WaePref.Type.LINK
        // File pickers, contact pickers, theme browser: handled by the module app.
        else -> WaePref.Type.EXTERNAL
    }

    private fun readPref(res: Resources, xml: XmlResourceParser, type: WaePref.Type, tag: String): WaePref {
        val isFloat = type == WaePref.Type.FLOAT_SEEKBAR
        return WaePref(
            type = type,
            key = string(res, xml, "key"),
            title = text(res, xml, "title"),
            summary = text(res, xml, "summary"),
            summaryOn = text(res, xml, "summaryOn"),
            summaryOff = text(res, xml, "summaryOff"),
            defaultValue = string(res, xml, "defaultValue"),
            entries = array(res, xml, "entries"),
            entryValues = array(res, xml, "entryValues"),
            dependency = string(res, xml, "dependency"),
            min = number(res, xml, if (isFloat) "minValue" else "min") ?: 0f,
            max = number(res, xml, if (isFloat) "maxValue" else "max") ?: 100f,
            fragment = string(res, xml, "fragment"),
            enabled = string(res, xml, "enabled") != "false",
            tag = tag,
            directory = string(res, xml, "directory") == "true",
            maxLength = number(res, xml, "maxLength")?.toInt() ?: 0,
        )
    }

    private fun index(xml: XmlResourceParser, name: String): Int {
        for (i in 0 until xml.attributeCount) {
            if (xml.getAttributeName(i) == name) return i
        }
        return -1
    }

    private fun text(res: Resources, xml: XmlResourceParser, name: String): CharSequence? {
        val i = index(xml, name)
        if (i < 0) return null
        val id = xml.getAttributeResourceValue(i, 0)
        if (id != 0) return runCatching { res.getText(id) }.getOrNull()
        return xml.getAttributeValue(i)
    }

    private fun string(res: Resources, xml: XmlResourceParser, name: String): String? {
        val i = index(xml, name)
        if (i < 0) return null
        val id = xml.getAttributeResourceValue(i, 0)
        if (id != 0) {
            return runCatching { res.getString(id) }.getOrNull()
                ?: runCatching { res.getInteger(id).toString() }.getOrNull()
                ?: runCatching { res.getBoolean(id).toString() }.getOrNull()
        }
        return xml.getAttributeValue(i)
    }

    private fun number(res: Resources, xml: XmlResourceParser, name: String): Float? =
        string(res, xml, name)?.toFloatOrNull()

    private fun array(res: Resources, xml: XmlResourceParser, name: String): Array<CharSequence>? {
        val i = index(xml, name)
        if (i < 0) return null
        val id = xml.getAttributeResourceValue(i, 0)
        if (id == 0) return null
        return runCatching { res.getTextArray(id) }.getOrNull()
    }
}
