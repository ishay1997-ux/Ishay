package com.example.data

import android.content.Context

class PreferenceManager(context: Context) {
    private val prefs = context.getSharedPreferences("cajon_prompter_prefs", Context.MODE_PRIVATE)

    fun isDarkMode(): Boolean {
        // Default to dark mode (Stage Mode) which is ideal for musicians on dark stages
        return prefs.getBoolean("dark_mode", true)
    }

    fun setDarkMode(enabled: Boolean) {
        prefs.edit().putBoolean("dark_mode", enabled).apply()
    }
}
