package com.wmods.wppenhacer.xposed.features.others.settings

import android.os.Build

/** Option rules of the module, beyond the plain dependencies declared in the XML. */
object WaeRules {

    /** Options of the removed module app (its theme, language and launcher icon). */
    val HIDDEN = setOf("thememode", "wae_color_mode", "wae_color_preset", "force_english", "hide_launcher_icon")

    /** Options that need the module's storage access when turned on. */
    val NEEDS_STORAGE = setOf("downloadstatus", "downloadviewonce")

    private fun on(key: String) = WaePrefStore.getBoolean(key, WaePrefIndex.defaultBoolean(key))

    fun isAllowed(key: String?): Boolean {
        key ?: return true
        val monet = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        return when (key) {
            "changecolor_mode" -> on("changecolor") && monet
            "primary_color", "background_color", "text_color" ->
                on("changecolor") && !(monet && WaePrefStore.getString("changecolor_mode", "manual") == "monet")

            "oldstatus" -> !on("igstatus")
            "verticalstatus", "channels", "status_style", "igstatus" -> !on("oldstatus")
            "removechannel_rec" -> !on("oldstatus") && !on("channels")
            "showonlinetext", "dotonline" -> !on("freezelastseen")
            "filtergroups" -> !on("separategroups")
            "separategroups" -> !on("filtergroups")
            "floating_bottom_bar" -> !on("native_floating_navigation")
            "native_floating_navigation" -> !on("floating_bottom_bar")
            "call_block_contacts" -> WaePrefStore.getString("call_privacy", "0") == "3"
            "call_white_contacts" -> WaePrefStore.getString("call_privacy", "0") == "4"
            else -> true
        }
    }
}
