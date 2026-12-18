package com.ibisrust.noir.data

import android.content.Context
import java.util.Locale

/** Persistent custom colors, stored as eight-digit ARGB hex values. */
class PaletteStore(context: Context) {
    private val preferences = context.getSharedPreferences("ibisrust_palettes", Context.MODE_PRIVATE)

    fun colors(): List<Int> {
        val value = preferences.getString(KEY_COLORS, "") ?: return emptyList()
        if (value.isBlank()) return emptyList()
        return value.split(',').mapNotNull { part ->
            val color = part.toLongOrNull(16) ?: return@mapNotNull null
            color.toInt()
        }.distinct()
    }

    fun add(color: Int) {
        val colors = colors().toMutableList()
        if (color !in colors && colors.size < 24) colors += color
        val encoded = colors.joinToString(",") { String.format(Locale.US, "%08X", it) }
        preferences.edit().putString(KEY_COLORS, encoded).apply()
    }

    companion object {
        private const val KEY_COLORS = "custom_colors"
    }
}
