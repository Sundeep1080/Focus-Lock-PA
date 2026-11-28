package com.focuslock.app

import android.content.Context

/** Small settings store for the assistant (AI key or proxy, model, monthly budget). */
object AgentPrefs {
    private fun sp(c: Context) = c.applicationContext.getSharedPreferences("agent", Context.MODE_PRIVATE)

    fun get(c: Context, k: String, d: String = ""): String = sp(c).getString(k, d) ?: d

    fun put(c: Context, k: String, v: String) {
        sp(c).edit().putString(k, v).apply()
    }

    fun apiKey(c: Context): String = get(c, "key").trim()
    fun proxyUrl(c: Context): String = get(c, "proxy").trim().trimEnd('/')
    fun proxyToken(c: Context): String = get(c, "token").trim()
    fun model(c: Context): String = get(c, "model", "gemini-3.5-flash-lite").trim().ifEmpty { "gemini-3.5-flash-lite" }
    fun budget(c: Context): Double = get(c, "budget", "0").toDoubleOrNull() ?: 0.0
}
