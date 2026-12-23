package com.boppi.app.data

import android.content.Context

object ThemePreference {
    fun read(context: Context): Boolean =
        context.getSharedPreferences("boppi", Context.MODE_PRIVATE).getBoolean("dark_theme", true)

    fun write(context: Context, darkTheme: Boolean) {
        context.getSharedPreferences("boppi", Context.MODE_PRIVATE)
            .edit().putBoolean("dark_theme", darkTheme).apply()
    }
}
