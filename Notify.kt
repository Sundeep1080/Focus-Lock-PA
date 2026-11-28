package com.focuslock.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon

/** Notifications for reminders, tasks and the morning summary. */
object Notify {
    const val CH = "agent"
    const val CH_ALARM = "alarm"
    const val CH_LINK = "link"

    fun channels(c: Context) {
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CH, "Reminders and tasks", NotificationManager.IMPORTANCE_HIGH))
        val a = NotificationChannel(CH_ALARM, "Ringing alarms", NotificationManager.IMPORTANCE_HIGH)
        a.setSound(null, null)
        nm.createNotificationChannel(a)
        nm.createNotificationChannel(NotificationChannel(CH_LINK, "Telegram link", NotificationManager.IMPORTANCE_LOW))
    }

    private fun action(c: Context, itemId: Long, what: String, n: Int, label: String): Notification.Action {
        val i = Intent(c, ActionReceiver::class.java)
        i.action = what + itemId
        i.putExtra("id", itemId)
        i.putExtra("act", what)
        val pi = PendingIntent.getBroadcast(c, (itemId * 10 + n).toInt(), i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return Notification.Action.Builder(Icon.createWithResource(c, R.drawable.ic_launcher), label, pi).build()
    }

    fun post(c: Context, itemId: Long, title: String, text: String, canDone: Boolean, canSnooze: Boolean) {
        channels(c)
        val open = PendingIntent.getActivity(c, 0, Intent(c, AssistantActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val b = Notification.Builder(c, CH)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
        if (canDone) b.addAction(action(c, itemId, "done", 1, "Done"))
        if (canSnooze) b.addAction(action(c, itemId, "snooze", 2, "Snooze 10 min"))
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(itemId.toInt(), b.build())
    }
}
