package com.focuslock.app

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.graphics.Rect
import android.media.AudioManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.view.inputmethod.InputMethodManager

class BlockerService : AccessibilityService() {
    companion object {
        @Volatile var instance: BlockerService? = null
    }

    private val h = Handler(Looper.getMainLooper())
    private var cur: String? = null
    private var since = 0L
    private var lastKick = 0L
    private var ime: Set<String> = emptySet()

    private val tick = object : Runnable {
        override fun run() {
            try {
                syncUsage()
                syncForeground()
                account()
                enforce()
                try {
                    ShortsGuard.check(this@BlockerService, cur)
                } catch (e: Exception) {
                }
                logState()
                try {
                    Silencer.sweep(this@BlockerService)
                } catch (e: Exception) {
                }
                try {
                    MusicPlayer.check(this@BlockerService)
                } catch (e: Exception) {
                }
                try {
                    tryPlay()
                } catch (e: Exception) {
                }
            } catch (e: Exception) {
            } finally {
                h.postDelayed(this, 3000)
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        Store.init(this)
        Store.refreshEssentials(this)
        instance = this
        MusicPlayer.scheduleNext(this)
        ime = try {
            (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager)
                .enabledInputMethodList.map { it.packageName }.toSet()
        } catch (e: Exception) {
            emptySet()
        }
        h.removeCallbacks(tick)
        h.post(tick)
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        if (e == null || e.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val p = e.packageName?.toString() ?: return
        if (p == "com.android.systemui" || p == "android" || p in ime) return
        if (p != cur) {
            account()
            DebugLog.add("now on " + p.substringAfterLast('.'))
            cur = p
            since = SystemClock.elapsedRealtime()
        }
        enforce()
    }

    // After a scheduled song is opened, tap the Play button if the app did not start playing by itself.
    private fun tryPlay() {
        val p = MusicPlayer.pendingPkg ?: return
        if (System.currentTimeMillis() < MusicPlayer.pendingFrom) return
        if (System.currentTimeMillis() > MusicPlayer.pendingUntil) {
            MusicPlayer.pendingPkg = null
            return
        }
        val am = getSystemService(AUDIO_SERVICE) as AudioManager
        if (am.isMusicActive) {
            MusicPlayer.pendingPkg = null
            return
        }
        try {
            val root = rootInActiveWindow ?: return
            if (root.packageName?.toString() != p) return
            val btn = findPlay(root) ?: return
            btn.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        } catch (e: Exception) {
        }
    }

    // The big Play button on the song page is the largest one; the mini-player's is small.
    private fun findPlay(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var best: AccessibilityNodeInfo? = null
        var bestArea = -1
        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null) return
            val d = n.contentDescription?.toString()?.trim()
            val t = n.text?.toString()?.trim()
            if (n.isVisibleToUser && (d.equals("Play", true) || d.equals("Play video", true) || t.equals("Play", true))) {
                var x: AccessibilityNodeInfo? = n
                while (x != null && !x.isClickable) x = x.parent
                if (x != null) {
                    val r = Rect()
                    x.getBoundsInScreen(r)
                    val area = r.width() * r.height()
                    if (area > bestArea) {
                        bestArea = area
                        best = x
                    }
                }
            }
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(root)
        return best
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        if (instance === this) instance = null
        h.removeCallbacks(tick)
        super.onDestroy()
    }

    /** The top real app window (floating game panels and overlays are not app windows). */
    fun foregroundNow(): String? {
        if (UsageTracker.hasAccess(this)) {
            val u = UsageTracker.currentForeground()
            if (u != null) return u
        }
        try {
            var best: AccessibilityWindowInfo? = null
            for (w in windows) {
                if (w.type == AccessibilityWindowInfo.TYPE_APPLICATION) {
                    val b = best
                    if (b == null || (w.isActive && !b.isActive) || (w.isActive == b.isActive && w.layer > b.layer)) best = w
                }
            }
            val p = best?.root?.packageName?.toString()
            if (p != null) return p
        } catch (e: Exception) {
        }
        return try {
            rootInActiveWindow?.packageName?.toString()
        } catch (e: Exception) {
            null
        }
    }

    // Window-change events can be missed or hijacked by game overlays, so re-check the real foreground app.
    private fun syncForeground() {
        val p = foregroundNow() ?: return
        if (p == "com.android.systemui" || p == "android" || p in ime) return
        if (p != cur) {
            account()
            DebugLog.add("now on " + p.substringAfterLast('.'))
            cur = p
            since = SystemClock.elapsedRealtime()
        }
    }

    private var logN = 0

    private fun logState() {
        val c = cur ?: return
        logN++
        if (logN % 5 != 0) return
        val r = Store.get(c)
        DebugLog.add(c.substringAfterLast('.') + " used=" + ((r?.usedMs ?: 0L) / 1000L) + "s of " + (r?.limitMin ?: 0) + "m locked=" + Store.isLocked(c))
    }

    // Use Android's own usage log (if allowed) as the authoritative count.
    private fun syncUsage() {
        if (!UsageTracker.hasAccess(this)) return
        UsageTracker.update(this)
        val fg = foregroundNow()
        for (t in Store.limitedRules()) Store.syncUsage(t.first, UsageTracker.todayMs(t.first, fg))
        Store.syncTotal(UsageTracker.sum(fg) { Store.isEssential(it) })
    }

    // Credit the time the current app has been on screen (only while the screen is on).
    private fun account() {
        val c = cur ?: return
        val now = SystemClock.elapsedRealtime()
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        val km = getSystemService(KEYGUARD_SERVICE) as KeyguardManager
        if (pm.isInteractive && !km.isKeyguardLocked) {
            Store.addUsage(c, now - since)
            Store.addTotal(c, now - since)
        }
        since = now
    }

    private fun enforce() {
        val c = cur ?: return
        if (!Store.isLocked(c)) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastKick < 2500L) return
        lastKick = now
        DebugLog.add("KICK " + c.substringAfterLast('.'))
        performGlobalAction(GLOBAL_ACTION_HOME)
        if (!Silencer.listenerOn(this)) Silencer.pauseAny(this)
        val i = Intent(this, BlockedActivity::class.java)
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        i.putExtra("pkg", c)
        startActivity(i)
    }
}
