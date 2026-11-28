package com.focuslock.app

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Fires when a reminder, alarm, task or the morning summary is due. */
class FireReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val id = i.getLongExtra("id", 0L)
        if (id == 0L) return
        val pr = goAsync()
        val app = c.applicationContext
        Thread {
            try {
                Timekeeper.fire(app, id)
            } catch (e: Exception) {
            } finally {
                pr.finish()
            }
        }.start()
    }
}

/** Done / Snooze buttons on notifications. */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val id = i.getLongExtra("id", 0L)
        val what = i.getStringExtra("act") ?: return
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(id.toInt())
        val x = AgentDb.get(c).item(id)
        if (what == "done") {
            if (x != null && x.kind == "todo") Timekeeper.completeTodo(c, id)
        } else if (what == "snooze" && x != null) {
            val label = if (x.kind == "todo") "📋 " + x.text else x.text
            Timekeeper.snooze(c, label, 10, "reminder")
        }
    }
}

/** Puts everything back on the clock after a reboot or an app update. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        try {
            Timekeeper.rescheduleAll(c.applicationContext)
        } catch (e: Exception) {
        }
        try {
            TelegramLink.start(c.applicationContext)
        } catch (e: Exception) {
        }
    }
}
