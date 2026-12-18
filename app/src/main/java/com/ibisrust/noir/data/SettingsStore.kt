package com.ibisrust.noir.data

import android.app.ActivityManager
import android.content.Context

/** Persistent, low-overhead preferences used by the editor and main menu. */
class SettingsStore(context: Context) {
    private val preferences = context.getSharedPreferences("ibisrust_settings", Context.MODE_PRIVATE)
    private val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    private val lowRam = activityManager.isLowRamDevice || activityManager.memoryClass <= 128

    var autoSave: Boolean
        get() = preferences.getBoolean(KEY_AUTO_SAVE, true)
        set(value) = preferences.edit().putBoolean(KEY_AUTO_SAVE, value).apply()

    var autoSaveIntervalSeconds: Int
        get() = preferences.getInt(KEY_AUTO_SAVE_INTERVAL, 30).coerceIn(15, 300)
        set(value) = preferences.edit().putInt(KEY_AUTO_SAVE_INTERVAL, value.coerceIn(15, 300)).apply()

    var reduceMotion: Boolean
        get() = preferences.getBoolean(KEY_REDUCE_MOTION, false)
        set(value) = preferences.edit().putBoolean(KEY_REDUCE_MOTION, value).apply()

    var keepScreenOn: Boolean
        get() = preferences.getBoolean(KEY_KEEP_SCREEN_ON, true)
        set(value) = preferences.edit().putBoolean(KEY_KEEP_SCREEN_ON, value).apply()

    var historyEntries: Int
        get() = preferences.getInt(KEY_HISTORY_ENTRIES, if (lowRam) 16 else 32).coerceIn(4, 64)
        set(value) = preferences.edit().putInt(KEY_HISTORY_ENTRIES, value.coerceIn(4, 64)).apply()

    var historyMegabytes: Int
        get() = preferences.getInt(KEY_HISTORY_MEGABYTES, if (lowRam) 24 else 64).coerceIn(8, 256)
        set(value) = preferences.edit().putInt(KEY_HISTORY_MEGABYTES, value.coerceIn(8, 256)).apply()

    val historyBytes: Long get() = historyMegabytes.toLong() * 1024L * 1024L

    companion object {
        private const val KEY_AUTO_SAVE = "auto_save"
        private const val KEY_AUTO_SAVE_INTERVAL = "auto_save_interval"
        private const val KEY_REDUCE_MOTION = "reduce_motion"
        private const val KEY_KEEP_SCREEN_ON = "keep_screen_on"
        private const val KEY_HISTORY_ENTRIES = "history_entries"
        private const val KEY_HISTORY_MEGABYTES = "history_megabytes"
    }
}
