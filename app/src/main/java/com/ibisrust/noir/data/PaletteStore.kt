package com.ibisrust.noir.data

import android.content.Context
import java.util.Locale

/** Persistent custom colors and recently applied colors. */
class PaletteStore(context: Context) {
    private val preferences = (context.applicationContext ?: context).getSharedPreferences(
        "ibisrust_palettes", Context.MODE_PRIVATE
    )

    fun colors(): List<Int> = readColors(KEY_COLORS, MAX_CUSTOM_COLORS)

    fun recentColors(): List<Int> = readColors(KEY_RECENT_COLORS, MAX_RECENT_COLORS)

    /** Adds a custom color and returns false when it already exists or the palette is full. */
    fun add(color: Int): Boolean {
        val current = colors().toMutableList()
        if (color in current || current.size >= MAX_CUSTOM_COLORS) return false
        current += color
        writeColors(KEY_COLORS, current)
        return true
    }

    fun remove(color: Int): Boolean {
        val current = colors()
        if (color !in current) return false
        writeColors(KEY_COLORS, current.filter { it != color })
        return true
    }

    /** Stores the most recently applied color first, without duplicates. */
    fun recordRecent(color: Int) {
        val current = recentColors()
        val updated = (listOf(color) + current.filter { it != color }).take(MAX_RECENT_COLORS)
        if (updated != current) writeColors(KEY_RECENT_COLORS, updated)
    }

    fun clearRecent() {
        preferences.edit().remove(KEY_RECENT_COLORS).apply()
    }

    private fun readColors(key: String, limit: Int): List<Int> {
        val value = preferences.getString(key, "") ?: return emptyList()
        if (value.isBlank()) return emptyList()
        return value.split(',').mapNotNull { part ->
            val digits = part.trim()
            if (digits.length != 6 && digits.length != 8) return@mapNotNull null
            if (!digits.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
                return@mapNotNull null
            }
            val parsed = digits.toLongOrNull(16) ?: return@mapNotNull null
            if (digits.length == 6) (0xff000000L or parsed).toInt() else parsed.toInt()
        }.distinct().take(limit)
    }

    private fun writeColors(key: String, colors: List<Int>) {
        val encoded = colors.joinToString(",") { String.format(Locale.US, "%08X", it) }
        preferences.edit().putString(key, encoded).apply()
    }

    companion object {
        private const val KEY_COLORS = "custom_colors"
        private const val KEY_RECENT_COLORS = "recent_colors"
        private const val MAX_CUSTOM_COLORS = 24
        private const val MAX_RECENT_COLORS = 32
    }
}
