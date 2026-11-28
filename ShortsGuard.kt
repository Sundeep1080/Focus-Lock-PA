package com.focuslock.app

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import java.util.Calendar

/**
 * Blocks or limits Shorts / Reels / Spotlight inside YouTube, Instagram, Facebook and Snapchat while the rest of the app stays usable.
 * It recognises those screens by the ids and the selected bottom tab that the apps expose to the accessibility service.
 * The apps change these ids now and then, so there is a debug mode that logs what a screen contains (see shorts_debug).
 */
object ShortsGuard {
    class Target(val pkg: String, val name: String, val ids: List<String>, val tabs: List<String>)

    val targets = listOf(
        Target("com.google.android.youtube", "YouTube Shorts", listOf("reel_player_page_container", "reel_recycler", "reel_watch_fragment_root", "shorts_player"), listOf("shorts")),
        Target("com.instagram.android", "Instagram Reels", listOf("clips_viewer_view_pager", "clips_viewer_container"), listOf("reels")),
        Target("com.facebook.katana", "Facebook Reels", listOf("reels_viewer", "reel_viewer"), listOf("reels")),
        Target("com.snapchat.android", "Snapchat Spotlight", listOf("spotlight_feed", "spotlight_viewer"), listOf("spotlight"))
    )

    @Volatile
    var debugUntil = 0L
    private var lastKick = 0L
    private var lastSeen = 0L
    private val logged = HashSet<String>()

    private fun sp(c: Context) = c.applicationContext.getSharedPreferences("shorts", Context.MODE_PRIVATE)

    private fun dayKey(): String {
        val cal = Calendar.getInstance()
        cal.add(Calendar.MINUTE, -240)
        return cal.get(Calendar.YEAR).toString() + "-" + cal.get(Calendar.DAY_OF_YEAR)
    }

    private fun roll(c: Context) {
        val s = sp(c)
        if (s.getString("day", "") != dayKey()) {
            val e = s.edit().putString("day", dayKey())
            for (t in targets) e.putLong("u_" + t.pkg, 0L)
            e.apply()
        }
    }

    fun mode(c: Context, pkg: String): String = sp(c).getString("m_$pkg", "allow") ?: "allow"
    fun limitMin(c: Context, pkg: String): Int = sp(c).getInt("l_$pkg", 0)

    fun usedMs(c: Context, pkg: String): Long {
        roll(c)
        return sp(c).getLong("u_$pkg", 0L)
    }

    fun set(c: Context, pkg: String, mode: String, minutes: Int) {
        sp(c).edit().putString("m_$pkg", mode).putInt("l_$pkg", minutes).apply()
    }

    private fun addUsed(c: Context, pkg: String, ms: Long) {
        roll(c)
        val s = sp(c)
        s.edit().putLong("u_$pkg", s.getLong("u_$pkg", 0L) + ms).apply()
    }

    fun describe(c: Context, t: Target): String {
        val m = mode(c, t.pkg)
        return when (m) {
            "block" -> t.name + ": blocked"
            "limit" -> t.name + ": " + (usedMs(c, t.pkg) / 60000L) + " of " + limitMin(c, t.pkg) + " min used today"
            else -> t.name + ": allowed"
        }
    }

    /** Called every few seconds by the blocker service with the app that is on screen. */
    fun check(svc: AccessibilityService, pkg: String?) {
        if (pkg == null) return
        val t = targets.firstOrNull { it.pkg == pkg } ?: return
        val dbg = System.currentTimeMillis() < debugUntil
        val m = mode(svc, pkg)
        if (m == "allow" && !dbg) return
        val root = (try {
            svc.rootInActiveWindow
        } catch (e: Exception) {
            null
        }) ?: return
        if (root.packageName?.toString() != pkg) return
        val on = scan(root, t, dbg)
        val now = SystemClock.elapsedRealtime()
        if (!on) {
            lastSeen = 0L
            return
        }
        if (m == "allow") return
        if (m == "limit") {
            if (lastSeen != 0L) addUsed(svc, pkg, minOf(now - lastSeen, 5000L))
            lastSeen = now
            if (usedMs(svc, pkg) < limitMin(svc, pkg) * 60000L) return
        }
        if (now - lastKick < 2500L) return
        lastKick = now
        DebugLog.add("SHORTS blocked in " + t.name)
        svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
        Toast.makeText(svc, t.name + (if (m == "limit") " time is used up for today" else " is blocked"), Toast.LENGTH_LONG).show()
    }

    private fun scan(root: AccessibilityNodeInfo, t: Target, dbg: Boolean): Boolean {
        val stack = ArrayList<AccessibilityNodeInfo>()
        stack.add(root)
        var n = 0
        var hit = false
        while (stack.isNotEmpty() && n < 900) {
            val x = stack.removeAt(stack.size - 1)
            n++
            val id = x.viewIdResourceName?.lowercase()
            if (id != null) {
                if (dbg && logged.add(id)) DebugLog.add("ID " + id.substringAfter(":id/"))
                for (f in t.ids) if (id.contains(f)) hit = true
            }
            if (x.isSelected) {
                val d = (x.contentDescription?.toString() ?: x.text?.toString() ?: "").lowercase().trim()
                if (d.isNotEmpty()) {
                    if (dbg && logged.add("sel:$d")) DebugLog.add("SELECTED " + d.take(30))
                    for (tab in t.tabs) if (d == tab || d.startsWith("$tab,") || d.startsWith("$tab tab")) hit = true
                }
            }
            if (hit && !dbg) return true
            for (i in 0 until x.childCount) {
                val ch = x.getChild(i)
                if (ch != null) stack.add(ch)
            }
        }
        return hit
    }
}
