package com.focuslock.app

import android.app.ActivityManager
import android.app.AlarmManager
import android.app.PendingIntent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Build
import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.MediaStore
import android.view.KeyEvent
import java.util.Calendar

/** Starts a chosen song in Spotify / YouTube Music / YouTube at a scheduled time. */
object MusicPlayer {
    private val stops = HashMap<String, Long>()

    /** Set after a song is opened: the blocker service keeps trying to tap Play in this app for ~30 s. */
    @Volatile var pendingPkg: String? = null
    @Volatile var pendingUntil = 0L
    @Volatile var pendingFrom = 0L

    fun pkgOf(app: Int): String = when (app) {
        0 -> "com.spotify.music"
        1 -> "com.google.android.apps.youtube.music"
        else -> "com.google.android.youtube"
    }

    /** Turns any YouTube / youtu.be link into a YouTube Music link, keeping a playlist if there is one. */
    private fun ytMusicUrl(text: String): String {
        try {
            val u = Uri.parse(text)
            val host = u.host ?: return text
            val id = when {
                host.contains("youtu.be") -> u.lastPathSegment
                host.contains("youtube.com") && !host.startsWith("music.") -> u.getQueryParameter("v")
                else -> null
            } ?: return text
            val list = u.getQueryParameter("list")
            return "https://music.youtube.com/watch?v=" + id + (if (list != null) "&list=" + list else "")
        } catch (e: Exception) {
            return text
        }
    }

    // ---- exact alarm: wakes the phone at the scheduled time ----
    private fun nextTime(j: MusicJob): Long {
        for (add in 0..7) {
            val c2 = Calendar.getInstance()
            c2.add(Calendar.DAY_OF_YEAR, add)
            c2.set(Calendar.HOUR_OF_DAY, j.hour)
            c2.set(Calendar.MINUTE, j.min)
            c2.set(Calendar.SECOND, 0)
            c2.set(Calendar.MILLISECOND, 0)
            val d = (c2.get(Calendar.DAY_OF_WEEK) + 5) % 7
            if (((j.days shr d) and 1) == 1 && c2.timeInMillis > System.currentTimeMillis()) return c2.timeInMillis
        }
        return Long.MAX_VALUE
    }

    fun scheduleNext(c: Context) {
        val app = c.applicationContext
        val am = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = PendingIntent.getBroadcast(app, 7, Intent(app, MusicAlarmReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        var best = Long.MAX_VALUE
        for (j in Store.musicJobs()) if (j.on) best = minOf(best, nextTime(j))
        am.cancel(pi)
        if (best == Long.MAX_VALUE) return
        try {
            if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, best, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, best, pi)
            }
        } catch (e: Exception) {
        }
    }

    // ---- play an audio file stored on the phone (works with the phone locked) ----
    private var player: MediaPlayer? = null

    fun stopLocal() {
        try {
            player?.stop()
        } catch (e: Exception) {
        }
        try {
            player?.release()
        } catch (e: Exception) {
        }
        player = null
    }

    private fun playLocal(c: Context, j: MusicJob): Boolean {
        stopLocal()
        val uri = Uri.parse(j.text.substringBefore("||"))
        try {
            val mp = MediaPlayer()
            mp.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            mp.setWakeMode(c.applicationContext, PowerManager.PARTIAL_WAKE_LOCK)
            mp.setDataSource(c.applicationContext, uri)
            mp.setOnPreparedListener { it.start() }
            mp.setOnCompletionListener { stopLocal() }
            mp.setOnErrorListener { _, _, _ ->
                stopLocal()
                true
            }
            mp.prepareAsync()
            player = mp
        } catch (e: Exception) {
            return false
        }
        if (j.durationMin > 0) stops["local"] = System.currentTimeMillis() + j.durationMin * 60000L
        return true
    }

    /** Called every few seconds by the blocker service. */
    fun check(c: Context) {
        val cal = Calendar.getInstance()
        val nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val d = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7
        val key = cal.get(Calendar.YEAR).toString() + "-" + cal.get(Calendar.DAY_OF_YEAR)
        for (j in Store.musicJobs()) {
            if (!j.on || ((j.days shr d) and 1) != 1 || j.lastDay == key) continue
            val t = j.hour * 60 + j.min
            if (nowMin >= t && nowMin < t + 5) {
                Store.markFired(c, j.id, key)
                fire(c, j)
            }
        }
        val now = System.currentTimeMillis()
        val it = stops.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            if (now >= e.value) {
                if (e.key == "local") stopLocal() else Silencer.pausePkg(c, e.key)
                it.remove()
            }
        }
    }

    fun fire(c: Context, j: MusicJob): Boolean {
        if (j.app == 3) return playLocal(c, j)
        val pkg = pkgOf(j.app)
        if (Store.isLocked(pkg)) return false
        if (c.packageManager.getLaunchIntentForPackage(pkg) == null) return false
        val isLink = j.text.startsWith("http") || j.text.startsWith("spotify:")
        val i: Intent
        if (isLink) {
            i = Intent(Intent.ACTION_VIEW, Uri.parse(if (j.app == 1) ytMusicUrl(j.text) else j.text))
        } else {
            i = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
            i.putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
            i.putExtra(SearchManager.QUERY, j.text)
        }
        i.setPackage(pkg)
        // Fresh task: never reuse the page or song the app had open before.
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        try {
            val pm = c.getSystemService(Context.POWER_SERVICE) as PowerManager
            val wl = pm.newWakeLock(PowerManager.SCREEN_DIM_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "focuslock:music")
            wl.acquire(10000L)
        } catch (e: Exception) {
        }
        // Clean start: stop whatever the app was playing and drop its old state.
        Silencer.pausePkg(c, pkg)
        try {
            (c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).killBackgroundProcesses(pkg)
        } catch (e: Exception) {
        }
        val now = System.currentTimeMillis()
        pendingPkg = pkg
        pendingFrom = now + 6000L
        pendingUntil = now + 40000L
        Handler(Looper.getMainLooper()).postDelayed({
            try {
                c.startActivity(i)
            } catch (e: Exception) {
            }
        }, 1500L)
        if (j.durationMin > 0) stops[pkg] = now + j.durationMin * 60000L + 2000L
        return true
    }
}
