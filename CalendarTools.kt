package com.focuslock.app

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.provider.CalendarContract
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.TimeZone

/** Reads and writes the phone's own calendar (which includes Google Calendar if it is synced on the phone). No sign-in needed. */
object CalendarTools {
    private val hm = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)

    private fun calendarId(c: Context): Long? {
        val cols = arrayOf(
            CalendarContract.Calendars._ID, CalendarContract.Calendars.IS_PRIMARY,
            CalendarContract.Calendars.ACCOUNT_TYPE
        )
        val sel = CalendarContract.Calendars.VISIBLE + "=1 AND " + CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL + ">=" + CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR
        val cur = c.contentResolver.query(CalendarContract.Calendars.CONTENT_URI, cols, sel, null, null) ?: return null
        var best: Long? = null
        var bestScore = -1
        try {
            while (cur.moveToNext()) {
                var score = 0
                if (cur.getInt(1) == 1) score += 2
                if ((cur.getString(2) ?: "") == "com.google") score += 1
                if (score > bestScore) {
                    bestScore = score
                    best = cur.getLong(0)
                }
            }
        } finally {
            cur.close()
        }
        return best
    }

    /** Returns null on success, or a message describing what went wrong. */
    fun add(c: Context, title: String, startMs: Long, endMs: Long, location: String): String? {
        val id = calendarId(c) ?: return "I couldn't find a writable calendar on this phone."
        val v = ContentValues()
        v.put(CalendarContract.Events.CALENDAR_ID, id)
        v.put(CalendarContract.Events.TITLE, title)
        v.put(CalendarContract.Events.DTSTART, startMs)
        v.put(CalendarContract.Events.DTEND, endMs)
        v.put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
        if (location.isNotEmpty()) v.put(CalendarContract.Events.EVENT_LOCATION, location)
        val uri = c.contentResolver.insert(CalendarContract.Events.CONTENT_URI, v) ?: return "The calendar didn't accept the event."
        try {
            val r = ContentValues()
            r.put(CalendarContract.Reminders.EVENT_ID, ContentUris.parseId(uri))
            r.put(CalendarContract.Reminders.MINUTES, 15)
            r.put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
            c.contentResolver.insert(CalendarContract.Reminders.CONTENT_URI, r)
        } catch (e: Exception) {
        }
        return null
    }

    /** Lines like "10:30 AM  Dentist (Clinic)" for the time range. */
    fun agenda(c: Context, fromMs: Long, toMs: Long): List<String> {
        val cols = arrayOf(
            CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.EVENT_LOCATION
        )
        val cur = CalendarContract.Instances.query(c.contentResolver, cols, fromMs, toMs) ?: return emptyList()
        val rows = ArrayList<Triple<Long, String, String>>()
        try {
            while (cur.moveToNext()) {
                val title = cur.getString(0) ?: "(no title)"
                val begin = cur.getLong(1)
                val allDay = cur.getInt(2) == 1
                val loc = cur.getString(3) ?: ""
                val time = if (allDay) "All day" else Instant.ofEpochMilli(begin).atZone(ZoneId.systemDefault()).format(hm)
                rows.add(Triple(if (allDay) 0L else begin, time + "  " + title + (if (loc.isNotEmpty()) " ($loc)" else ""), loc))
            }
        } finally {
            cur.close()
        }
        return rows.sortedBy { it.first }.map { it.second }
    }
}
