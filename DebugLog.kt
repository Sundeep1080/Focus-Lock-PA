package com.focuslock.app

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Small in-memory log shown in Settings > Check blocking status, to see what the service is doing. */
object DebugLog {
    private val lines = ArrayList<String>()
    private val fmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    @Synchronized
    fun add(s: String) {
        lines.add(fmt.format(Date()) + " " + s)
        if (lines.size > 80) lines.removeAt(0)
    }

    @Synchronized
    fun last(n: Int): String = lines.takeLast(n).joinToString("\n")
}
