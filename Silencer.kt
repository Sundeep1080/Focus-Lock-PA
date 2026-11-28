package com.focuslock.app

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.session.MediaSessionManager
import android.provider.Settings
import android.view.KeyEvent

/** Stops music/video that keeps playing in the background from apps that are now locked. */
object Silencer {
    private var n = 0

    fun listenerOn(c: Context): Boolean {
        val s = Settings.Secure.getString(c.contentResolver, "enabled_notification_listeners") ?: return false
        return s.contains(c.packageName)
    }

    fun sweep(c: Context) {
        n++
        val locked = ArrayList(Store.lockedPackages())
        val total = Store.totalReached()
        if (total && n % 5 == 0) {
            try {
                val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                for (r in c.packageManager.queryIntentActivities(i, 0)) {
                    val p = r.activityInfo.packageName
                    if (Store.isLocked(p) && p !in locked) locked.add(p)
                }
            } catch (e: Exception) {
            }
        }
        if (locked.isEmpty() && !total) return
        if (listenerOn(c)) {
            try {
                val msm = c.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
                for (mc in msm.getActiveSessions(ComponentName(c, MediaGuard::class.java))) {
                    if (Store.isLocked(mc.packageName)) mc.transportControls.pause()
                }
            } catch (e: Exception) {
            }
        }
        val am = c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        for (p in locked) {
            try {
                am.killBackgroundProcesses(p)
            } catch (e: Exception) {
            }
        }
    }

    fun pausePkg(c: Context, pkg: String) {
        if (listenerOn(c)) {
            try {
                val msm = c.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
                for (mc in msm.getActiveSessions(ComponentName(c, MediaGuard::class.java))) {
                    if (mc.packageName == pkg) mc.transportControls.pause()
                }
            } catch (e: Exception) {
            }
        } else {
            pauseAny(c)
        }
    }

    /** Fallback when Notification access is not granted: press "pause" on whatever is playing. */
    fun pauseAny(c: Context) {
        val am = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (am.isMusicActive) {
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE))
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE))
        }
    }
}
