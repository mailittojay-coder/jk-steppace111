package com.steppace.core

import java.util.Locale

/** Minimal RFC 4180 CSV writer. Doubles get a fixed three decimals and a dot separator. */
object Csv {
    fun escape(value: Any?): String {
        val text = when (value) {
            null -> ""
            is Double -> if (value.isFinite()) String.format(Locale.US, "%.3f", value) else ""
            else -> value.toString()
        }
        val needsQuotes = text.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        return if (needsQuotes) "\"" + text.replace("\"", "\"\"") + "\"" else text
    }

    fun build(header: List<String>, rows: List<List<Any?>>): String = buildString {
        append(header.joinToString(",") { escape(it) }).append("\r\n")
        for (row in rows) {
            append(row.joinToString(",") { escape(it) }).append("\r\n")
        }
    }
}
