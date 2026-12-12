package com.wmods.wppenhacer.xposed.features.others.settings

import org.json.JSONArray
import org.json.JSONObject

/** The settings backup format, unchanged so older backups still import. */
object WaeConfigFile {

    fun encode(entries: Map<String, Any?>): String {
        val json = JSONObject()
        for ((key, value) in entries.toSortedMap()) {
            val stored: Any = when (value) {
                null -> continue
                is Set<*> -> JSONArray(ArrayList(value))
                else -> value
            }
            json.put(key, JSONObject().apply {
                put("type", stored.javaClass.simpleName)
                put("value", stored)
            })
        }
        return json.toString(4)
    }

    fun decode(text: String): Map<String, Any> {
        val json = JSONObject(text)
        val result = LinkedHashMap<String, Any>()
        for (key in json.keys()) {
            var raw: Any? = json.opt(key)
            var type: String? = null
            if (raw is JSONObject) {
                type = raw.optString("type").ifEmpty { null }
                raw = raw.opt("value")
            }
            if (raw == null || raw == JSONObject.NULL) continue
            convert(type, raw)?.let { result[key] = it }
        }
        return result
    }

    private fun convert(type: String?, raw: Any): Any? {
        if (raw is JSONArray) {
            return LinkedHashSet<String>().apply { for (i in 0 until raw.length()) add(raw.getString(i)) }
        }
        val text = raw.toString()
        return when (type?.lowercase()) {
            "boolean" -> raw as? Boolean ?: text.toBooleanStrictOrNull()
            "integer", "int" -> (raw as? Number)?.toInt() ?: text.toIntOrNull()
            "long" -> (raw as? Number)?.toLong() ?: text.toLongOrNull()
            "float", "double" -> (raw as? Number)?.toFloat() ?: text.toFloatOrNull()
            "string" -> text
            else -> when (raw) {
                is Boolean, is Int, is Long -> raw
                is Number -> raw.toFloat()
                else -> text
            }
        }
    }
}
