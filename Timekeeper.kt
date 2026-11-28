package com.focuslock.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Schedules reminders, ringing alarms, task pings and the morning summary with the system AlarmManager. Works offline. */
object Timekeeper {
    private val zone: ZoneId get() = ZoneId.systemDefault()
    private val hmFmt = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
    private val repRe = Regex("^(\\d+)([dwMy])$")

    private fun pending(c: Context, id: Long): PendingIntent {
        val i = Intent(c, FireReceiver::class.java)
        i.action = "fire"
        i.putExtra("id", id)
        return PendingIntent.getBroadcast(c, id.toInt(), i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    fun hm(ms: Long): String = Instant.ofEpochMilli(ms).atZone(zone).format(hmFmt)

    fun schedule(c: Context, x: Item) {
        if (x.done || x.fireAt <= System.currentTimeMillis()) return
        val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = pending(c, x.id)
        try {
            if (x.kind == "alarm") {
                val show = PendingIntent.getActivity(c, 0, Intent(c, AssistantActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
                am.setAlarmClock(AlarmManager.AlarmClockInfo(x.fireAt, show), pi)
            } else if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, x.fireAt, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, x.fireAt, pi)
            }
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, x.fireAt, pi)
        }
    }

    fun cancel(c: Context, id: Long) {
        val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = pending(c, id)
        am.cancel(pi)
        pi.cancel()
    }

    /** Delete a reminder or alarm (and anything linked to it). */
    fun remove(c: Context, id: Long) {
        cancel(c, id)
        AgentDb.get(c).delete(id)
    }

    /** Finish a task: stop its pings and any alarm that was set for it. */
    fun completeTodo(c: Context, id: Long) {
        val db = AgentDb.get(c)
        for (l in db.linked("todo:$id")) remove(c, l.id)
        remove(c, id)
    }

    fun snooze(c: Context, text: String, minutes: Int, kind: String) {
        val db = AgentDb.get(c)
        val at = System.currentTimeMillis() + minutes * 60000L
        val id = db.addItem(kind, text, at)
        db.item(id)?.let { schedule(c, it) }
    }

    /** Next time after [after] for a repeating item, or 0 if it does not repeat. Updates x.k for interval repeats. */
    fun next(x: Item, after: Long): Long {
        val z = zone
        if (x.days.isNotEmpty()) {
            val base = Instant.ofEpochMilli(x.anchor).atZone(z)
            val want = x.days.split(",").mapNotNull { it.trim().toIntOrNull() }.toSet()
            val start = Instant.ofEpochMilli(after).atZone(z).toLocalDate()
            for (i in 0..8) {
                val cand = ZonedDateTime.of(start.plusDays(i.toLong()), base.toLocalTime(), z)
                val dow = cand.dayOfWeek.value % 7 + 1
                val t = cand.toInstant().toEpochMilli()
                if (dow in want && t > after) return t
            }
            return 0L
        }
        val m = repRe.find(x.rep) ?: return 0L
        val n = m.groupValues[1].toLong()
        val unit = when (m.groupValues[2]) {
            "d" -> ChronoUnit.DAYS
            "w" -> ChronoUnit.WEEKS
            "M" -> ChronoUnit.MONTHS
            else -> ChronoUnit.YEARS
        }
        val anchor = Instant.ofEpochMilli(x.anchor).atZone(z)
        var k = x.k
        var t: Long
        do {
            k += 1
            t = anchor.plus(n * k, unit).toInstant().toEpochMilli()
        } while (t <= after)
        x.k = k
        return t
    }

    private fun advance(c: Context, x: Item) {
        val db = AgentDb.get(c)
        val repeats = x.days.isNotEmpty() || x.rep.isNotEmpty()
        if (x.kind == "todo") {
            // Nudge again every 3 hours (between 8 AM and 9 PM), up to 6 times, until it is ticked off.
            if (x.anchor > 0L && x.k < 6) {
                var t = ZonedDateTime.now(zone).plusHours(3)
                if (t.hour >= 21) t = t.plusDays(1).withHour(8).withMinute(0).withSecond(0)
                else if (t.hour < 8) t = t.withHour(8).withMinute(0).withSecond(0)
                x.k += 1
                x.fireAt = t.toInstant().toEpochMilli()
                db.update(x)
                schedule(c, x)
            } else {
                x.fireAt = 0L
                db.update(x)
            }
            return
        }
        if (!repeats) {
            db.markDone(x.id)
            return
        }
        val nx = next(x, System.currentTimeMillis())
        if (nx <= 0L) {
            db.markDone(x.id)
            return
        }
        x.fireAt = nx
        db.update(x)
        schedule(c, x)
    }

    /** Called by the alarm receiver when something is due. */
    fun fire(c: Context, id: Long) {
        val db = AgentDb.get(c)
        val x = db.item(id) ?: return
        if (x.done) return
        when (x.kind) {
            "alarm" -> AlarmService.start(c, x.id, x.text)
            "todo" -> {
                val again = x.k > 0
                Notify.post(c, x.id, if (again) "📌 Still pending" else "📋 Task due", x.text, true, true)
                TelegramLink.push(c, (if (again) "📌 Still pending: " else "📋 Task due: ") + x.text)
            }
            "digest" -> {
                val s = summary(c)
                if (s.isNotEmpty()) {
                    Notify.post(c, x.id, "☀️ Your day", s, false, false)
                    TelegramLink.push(c, "☀️ Your day\n" + s)
                }
            }
            else -> {
                Notify.post(c, x.id, "⏰ Reminder", x.text, false, true)
                TelegramLink.push(c, "⏰ Reminder: " + x.text)
            }
        }
        advance(c, x)
    }

    /** After a reboot or an app update: put every pending item back on the clock. */
    fun rescheduleAll(c: Context) {
        val db = AgentDb.get(c)
        val now = System.currentTimeMillis()
        for (x in db.pending()) {
            if (x.fireAt > now) {
                schedule(c, x)
            } else if (x.days.isNotEmpty() || x.rep.isNotEmpty()) {
                val nx = next(x, now)
                if (nx > 0L) {
                    x.fireAt = nx
                    db.update(x)
                    schedule(c, x)
                } else {
                    db.markDone(x.id)
                }
            } else if (x.kind == "reminder" || x.kind == "todo") {
                Notify.post(c, x.id, "Missed " + (if (x.kind == "todo") "task" else "reminder"), x.text, x.kind == "todo", false)
                advance(c, x)
            } else {
                db.markDone(x.id)
            }
        }
    }

    /** Creates the daily 8:00 AM summary the first time the assistant opens. */
    fun ensureDigest(c: Context) {
        val db = AgentDb.get(c)
        if (db.items("digest").isNotEmpty()) return
        val z = zone
        var t = LocalDate.now(z).atTime(8, 0).atZone(z)
        if (t.toInstant().toEpochMilli() <= System.currentTimeMillis()) t = t.plusDays(1)
        val id = db.addItem("digest", "Morning summary", t.toInstant().toEpochMilli(), "", "1,2,3,4,5,6,7")
        db.item(id)?.let { schedule(c, it) }
    }

    fun summary(c: Context): String {
        val db = AgentDb.get(c)
        val z = zone
        val endOfDay = LocalDate.now(z).plusDays(1).atStartOfDay(z).toInstant().toEpochMilli()
        val now = System.currentTimeMillis()
        val sb = StringBuilder()
        try {
            val w = Weather.brief(c)
            if (w.isNotEmpty()) sb.append(w).append("\n\n")
        } catch (e: Exception) {
        }
        try {
            if (c.checkSelfPermission(android.Manifest.permission.READ_CALENDAR) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                val start = LocalDate.now(z).atStartOfDay(z).toInstant().toEpochMilli()
                val ev = CalendarTools.agenda(c, start, endOfDay)
                if (ev.isNotEmpty()) {
                    sb.append("Calendar today:\n")
                    for (e in ev.take(8)) sb.append("• ").append(e).append("\n")
                }
            }
        } catch (e: Exception) {
        }
        val rem = db.items("reminder").filter { it.fireAt < endOfDay }
        if (rem.isNotEmpty()) {
            sb.append("Reminders today:\n")
            for (r in rem) sb.append("• ").append(hm(r.fireAt)).append(" ").append(r.text).append("\n")
        }
        val alarms = db.items("alarm").filter { it.fireAt < endOfDay }
        if (alarms.isNotEmpty()) {
            sb.append("Alarms today:\n")
            for (a in alarms) sb.append("• ").append(hm(a.fireAt)).append(" ").append(a.text).append("\n")
        }
        val todos = db.items("todo")
        val overdue = todos.filter { it.anchor in 1 until now }
        val today = todos.filter { it.anchor in now until endOfDay }
        val later = todos.filter { it.anchor >= endOfDay }
        val nodue = todos.filter { it.anchor == 0L }
        if (overdue.isNotEmpty()) {
            sb.append("Overdue tasks:\n")
            for (t in overdue) sb.append("• ").append(t.text).append("\n")
        }
        if (today.isNotEmpty()) {
            sb.append("Tasks due today:\n")
            for (t in today) sb.append("• ").append(hm(t.anchor)).append(" ").append(t.text).append("\n")
        }
        if (later.isNotEmpty() || nodue.isNotEmpty()) {
            sb.append("Other tasks: ").append(later.size + nodue.size).append("\n")
        }
        return sb.toString().trim()
    }
}
