package com.jarvis.app

import android.content.Context
import androidx.core.content.edit

/** Lưu trong vùng riêng của app, không được sao lưu ra ngoài (allowBackup=false). */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    val server: String get() = prefs.getString("server", null) ?: DEFAULT_SERVER
    val token: String get() = prefs.getString("token", null).orEmpty()

    val wakeWords: String get() = prefs.getString("wakeWords", null) ?: WakeWord.DEFAULT
    var handsFree: Boolean
        get() = prefs.getBoolean("handsFree", false)
        set(value) = prefs.edit { putBoolean("handsFree", value) }

    fun save(server: String, token: String, wakeWords: String) = prefs.edit {
        putString("server", server.trim())
        putString("token", token.trim())
        if (wakeWords.isBlank()) remove("wakeWords") else putString("wakeWords", wakeWords.trim())
    }

    private companion object {
        const val DEFAULT_SERVER = "http://100.122.35.36:8787"
    }
}
