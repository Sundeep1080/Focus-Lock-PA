package com.focuslock.app

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import java.util.Calendar

/**
 * Reads Android's own app-usage log (needs "Usage access"). It is the authoritative record of how long each app
 * was on screen today, and of which app is on screen right now.
 */
object UsageTracker {
    private var dayKey = ""
    private var dayStart = 0L
    private var lastTs = 0L
    private val acc = HashMap<String, Long>()
    private val open = HashMap<String, Long>()
    private val seen = HashMap<String, Long>()

    fun hasAccess(c: Context): Boolean {
        return try {
            val ops = c.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), c.packageName) == AppOpsManager.MODE_ALLOWED
        } catch (e: Exception) {
            false
        }
    }

    @Synchronized
    fun update(c: Context) {
        if (!hasAccess(c)) return
        val cal = Calendar.getInstance()
        cal.add(Calendar.MINUTE, -Store.limitStartMin())
        val key = cal.get(Calendar.YEAR).toString() + "-" + cal.get(Calendar.DAY_OF_YEAR)
        val now = System.currentTimeMillis()
        if (key != dayKey) {
            dayKey = key
            acc.clear()
            open.clear()
            seen.clear()
            cal.set(Calendar.HOUR_OF_DAY, 0)
            cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            cal.add(Calendar.MINUTE, Store.limitStartMin())
            dayStart = cal.timeInMillis
            lastTs = dayStart
        }
        try {
            // Re-read the last 30 s every time: Android can publish events a little late. Duplicates are skipped.
            val from = maxOf(dayStart, lastTs - 30000L)
            val usm = c.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val ev = usm.queryEvents(from, now) ?: return
            val e = UsageEvents.Event()
            while (ev.hasNextEvent()) {
                ev.getNextEvent(e)
                val ts = e.timeStamp
                val pk = e.packageName ?: ""
                val k = ts.toString() + "|" + e.eventType + "|" + pk
                if (seen.containsKey(k)) continue
                seen[k] = ts
                when (e.eventType) {
                    UsageEvents.Event.MOVE_TO_FOREGROUND -> {
                        if (pk.isNotEmpty() && !open.containsKey(pk)) open[pk] = ts
                    }
                    UsageEvents.Event.MOVE_TO_BACKGROUND -> {
                        if (pk.isNotEmpty()) {
                            val s = open.remove(pk)
                            if (s != null && ts > s) acc[pk] = (acc[pk] ?: 0L) + (ts - s)
                        }
                    }
                    16 -> { // screen went off: close everything that was open
                        for ((p, s) in open) if (ts > s) acc[p] = (acc[p] ?: 0L) + (ts - s)
                        open.clear()
                    }
                    else -> {}
                }
            }
            lastTs = now
            val cut = now - 120000L
            val it = seen.entries.iterator()
            while (it.hasNext()) if (it.next().value < cut) it.remove()
        } catch (ex: Exception) {
        }
    }

    /** The app that most recently came to the foreground and has not gone away. */
    @Synchronized
    fun currentForeground(): String? {
        var best: String? = null
        var bt = -1L
        for ((p, s) in open) {
            if (s > bt) {
                bt = s
                best = p
            }
        }
        return best
    }

    /** Foreground time today for one app. [fg] = the app really on screen (null = unknown). */
    @Synchronized
    fun todayMs(pkg: String, fg: String?): Long {
        var t = acc[pkg] ?: 0L
        val s = open[pkg]
        if (s != null && (fg == null || fg == pkg)) t += System.currentTimeMillis() - s
        return t
    }

    @Synchronized
    fun sum(fg: String?, skip: (String) -> Boolean): Long {
        var t = 0L
        val keys = HashSet<String>(acc.keys)
        keys.addAll(open.keys)
        for (k in keys) if (!skip(k)) t += todayMs(k, fg)
        return t
    }
}
