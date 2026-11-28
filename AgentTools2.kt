package com.focuslock.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

/** Parental control, Shorts/Reels, music, SMS, calendar, weather, lists, ledger, receipts, backup and Telegram. */
object AgentTools2 {
    private val zone: ZoneId get() = ZoneId.systemDefault()
    private fun s(a: JSONObject, k: String): String = AgentTools.s(a, k)
    private fun rs(v: Double): String = AgentTools.rs(v)
    private fun later(f: () -> Unit) {
        Handler(Looper.getMainLooper()).post { f() }
    }

    // ---------------------------------------------------------------- which functions to offer the AI
    fun groupsFor(text: String): Set<String> {
        val t = text.lowercase()
        val g = HashSet<String>()
        if (Regex("block|unblock|limit|screen ?time|shorts|reels|spotlight|extra time|more time|bonus|restrict|bedtime|homework|app time|usage|lock").containsMatchIn(t)) g.add("parental")
        if (Regex("music|play|song|bhajan|spotify|youtube|playlist|pause|stop the|silence").containsMatchIn(t)) g.add("media")
        if (Regex("sms|message|bank|calendar|event|meeting|appointment|agenda|schedule|weather|temperature|rain|hot|cold|umbrella|forecast|list|shopping|grocer|owe|lend|lent|borrow|receipt|backup|restore|battery|find my phone|ring my phone|note|telegram|balance|salary").containsMatchIn(t)) g.add("data")
        return g
    }

    fun declarations(groups: Set<String>): JSONArray {
        val a = JSONArray()
        if ("parental" in groups) {
            a.put(AgentTools.fn("block_app", "Block an app for some time (parent only).",
                JSONObject().put("app", AgentTools.str("App name")).put("minutes", AgentTools.num("Minutes; 1440 for a day")), listOf("app", "minutes")))
            a.put(AgentTools.fn("unblock_app", "Remove a block from an app.", JSONObject().put("app", AgentTools.str("App name")), listOf("app")))
            a.put(AgentTools.fn("set_app_limit", "Set a daily time limit for an app; 0 removes the limit.",
                JSONObject().put("app", AgentTools.str("App name")).put("minutes", AgentTools.num("Minutes per day")), listOf("app", "minutes")))
            a.put(AgentTools.fn("extra_time", "Give extra time today, for one app or for total screen time.",
                JSONObject().put("minutes", AgentTools.num("Extra minutes")).put("app", AgentTools.str("Optional app name; empty for total screen time")), listOf("minutes")))
            a.put(AgentTools.fn("set_screen_limit", "Set the total daily screen time limit.",
                JSONObject().put("weekday_minutes", AgentTools.num("Minutes on weekdays, 0 for none")).put("weekend_minutes", AgentTools.num("Minutes on weekends, 0 for none"))))
            a.put(AgentTools.fn("screen_time", "Show how long the phone or an app was used today.", JSONObject().put("app", AgentTools.str("Optional app name"))))
            a.put(AgentTools.fn("list_restrictions", "List current blocks, limits, schedules, Shorts/Reels settings and music schedules."))
            a.put(AgentTools.fn("add_schedule", "Block apps during a daily time window (or allow them only in that window).",
                JSONObject().put("apps", AgentTools.str("App names, comma separated")).put("start", AgentTools.str("HH:MM 24-hour"))
                    .put("end", AgentTools.str("HH:MM 24-hour")).put("days", AgentTools.str("daily, weekdays, weekends or day names"))
                    .put("mode", AgentTools.str("block or allow_only; block if not said")), listOf("apps", "start", "end")))
            a.put(AgentTools.fn("shorts_control", "Block or limit Shorts/Reels/Spotlight inside YouTube, Instagram, Facebook or Snapchat (parent only).",
                JSONObject().put("app", AgentTools.str("youtube, instagram, facebook, snapchat or all"))
                    .put("action", AgentTools.str("block, allow or limit")).put("minutes", AgentTools.num("Daily minutes when action is limit")), listOf("app", "action")))
            a.put(AgentTools.fn("shorts_status", "Show the Shorts/Reels settings and time used today."))
            a.put(AgentTools.fn("shorts_debug", "Turn on a 2 minute debug log to help tune Shorts/Reels detection."))
        }
        if ("media" in groups) {
            a.put(AgentTools.fn("play_music", "Play a song, playlist or bhajan now.",
                JSONObject().put("query", AgentTools.str("Song, artist, playlist or link")).put("app", AgentTools.str("spotify, youtube music or youtube; optional"))
                    .put("minutes", AgentTools.num("Stop after this many minutes; optional")), listOf("query")))
            a.put(AgentTools.fn("schedule_music", "Play music automatically at a time each day (parent only).",
                JSONObject().put("query", AgentTools.str("Song, artist, playlist or link")).put("time", AgentTools.str("HH:MM 24-hour"))
                    .put("days", AgentTools.str("daily, weekdays, weekends or day names; daily if not said"))
                    .put("app", AgentTools.str("spotify, youtube music or youtube; optional")).put("minutes", AgentTools.num("Stop after this many minutes; optional")),
                listOf("query", "time")))
            a.put(AgentTools.fn("list_music", "Show scheduled music."))
            a.put(AgentTools.fn("delete_music", "Delete a scheduled music item (parent only).",
                JSONObject().put("which", AgentTools.str("Number or a word from it")), listOf("which")))
            a.put(AgentTools.fn("stop_music", "Stop music, or a ringing alarm or find-my-phone sound."))
        }
        if ("data" in groups) {
            a.put(AgentTools.fn("read_sms", "Read the latest bank or card SMS messages (never OTPs).",
                JSONObject().put("count", AgentTools.num("How many, 5 if not said")).put("kind", AgentTools.str("bank or card"))))
            a.put(AgentTools.fn("sms_auto", "Turn automatic logging of bank SMS as expenses on or off.",
                JSONObject().put("on", AgentTools.bool("true to turn on")), listOf("on")))
            a.put(AgentTools.fn("sms_import", "Add expenses from bank SMS of the last few days.",
                JSONObject().put("days", AgentTools.num("How many days back, 30 if not said"))))
            a.put(AgentTools.fn("add_event", "Add an event to the phone's calendar.",
                JSONObject().put("title", AgentTools.str("Event title")).put("start", AgentTools.str("Local time YYYY-MM-DDTHH:MM"))
                    .put("minutes", AgentTools.num("Length in minutes, 60 if not said")).put("location", AgentTools.str("Optional place")), listOf("title", "start")))
            a.put(AgentTools.fn("agenda", "Show calendar events for a day.", JSONObject().put("date", AgentTools.str("YYYY-MM-DD; empty for today"))))
            a.put(AgentTools.fn("weather", "Weather now and next 24 hours.", JSONObject().put("place", AgentTools.str("City or place; empty for the phone's location"))))
            a.put(AgentTools.fn("add_to_list", "Add items to a named list such as Shopping or Notes.",
                JSONObject().put("list", AgentTools.str("List name, Shopping if not said")).put("items", AgentTools.str("Items separated by commas")), listOf("items")))
            a.put(AgentTools.fn("show_list", "Show a list, or all list names if none is given.", JSONObject().put("list", AgentTools.str("List name; optional"))))
            a.put(AgentTools.fn("remove_from_list", "Remove an item from a list.",
                JSONObject().put("list", AgentTools.str("List name")).put("which", AgentTools.str("Number or a word from the item")), listOf("list", "which")))
            a.put(AgentTools.fn("clear_list", "Delete a whole list.", JSONObject().put("list", AgentTools.str("List name")), listOf("list")))
            a.put(AgentTools.fn("share_list", "Share a list as text, for example on WhatsApp.", JSONObject().put("list", AgentTools.str("List name")), listOf("list")))
            a.put(AgentTools.fn("ledger_add", "Note money lent or borrowed.",
                JSONObject().put("person", AgentTools.str("Person")).put("amount", AgentTools.num("Rupees"))
                    .put("direction", AgentTools.str("owes_me if they owe the user, i_owe if the user owes them"))
                    .put("note", AgentTools.str("Optional note")), listOf("person", "amount", "direction")))
            a.put(AgentTools.fn("ledger_show", "Show who owes whom."))
            a.put(AgentTools.fn("ledger_settle", "Mark everything with a person as settled.", JSONObject().put("person", AgentTools.str("Person")), listOf("person")))
            a.put(AgentTools.fn("scan_receipt", "Read a photo of a bill or receipt and add it as an expense."))
            a.put(AgentTools.fn("backup_data", "Save a backup file of reminders, tasks, expenses and lists."))
            a.put(AgentTools.fn("restore_data", "Restore from a backup file."))
            a.put(AgentTools.fn("battery", "Show the battery level."))
            a.put(AgentTools.fn("ring_phone", "Make the phone ring loudly to find it."))
            a.put(AgentTools.fn("telegram_link", "Link the assistant to the user's own Telegram bot (parent only).",
                JSONObject().put("action", AgentTools.str("start, stop or status")), listOf("action")))
        }
        return a
    }

    // ---------------------------------------------------------------- shared helpers
    private fun dur(m: Int): String =
        if (m >= 1440 && m % 1440 == 0) (if (m == 1440) "a day" else "${m / 1440} days") else if (m >= 60 && m % 60 == 0) "${m / 60} h" else "$m min"

    private fun findApps(c: Context, name: String): List<AppItem> {
        val q = name.lowercase().trim()
        val apps = c.loadApps()
        val exact = apps.filter { it.label.lowercase() == q }
        return if (exact.isNotEmpty()) exact else apps.filter { it.label.lowercase().contains(q) }
    }

    private fun withApp(c: Context, ui: UiBridge, name: String, act: (AppItem) -> Reply): Reply {
        if (name.isBlank()) return Reply("Which app?")
        val hits = findApps(c, name)
        if (hits.isEmpty()) return Reply("I couldn't find an app called \"$name\".")
        if (hits.size == 1) return act(hits[0])
        return Reply("Which one?", hits.take(6).map { h -> Btn(h.label) { ui.bot(act(h)) } })
    }

    private fun labelOf(c: Context, pkg: String): String = c.loadApps().firstOrNull { it.pkg == pkg }?.label ?: pkg.substringAfterLast('.')

    private fun dayMask(sv: String): Int {
        val t = sv.lowercase().trim()
        if (t.isEmpty() || t == "daily" || t == "everyday" || t == "every day") return 127
        if (t == "weekdays" || t == "weekday") return 31
        if (t == "weekends" || t == "weekend") return 96
        val map = mapOf("mon" to 0, "tue" to 1, "wed" to 2, "thu" to 3, "fri" to 4, "sat" to 5, "sun" to 6)
        var m = 0
        for (w in t.split(Regex("[,\\s]+"))) if (w.length >= 3) map[w.take(3)]?.let { m = m or (1 shl it) }
        return if (m == 0) 127 else m
    }

    private fun hmToMin(sv: String): Int {
        val p = sv.trim().split(":")
        val h = p.getOrNull(0)?.toIntOrNull() ?: return -1
        val m = p.getOrNull(1)?.toIntOrNull() ?: 0
        return if (h in 0..23 && m in 0..59) h * 60 + m else -1
    }

    private fun needPerms(c: Context, ui: UiBridge, perms: List<String>, again: () -> Reply): Reply? {
        for (p in perms) {
            if (c.checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) {
                ui.ensurePerm(p, { ui.bot(again()) }, { ui.bot(Reply("I need that permission to do this. You can allow it in the phone's app settings.")) })
                return Reply("")
            }
        }
        return null
    }

    // ---------------------------------------------------------------- dispatcher
    fun run(c: Context, ui: UiBridge, name: String, a: JSONObject): Reply {
        Store.init(c)
        return when (name) {
            "block_app" -> ParentAuth.gate(c, ui) { blockApp(c, ui, s(a, "app"), a.optInt("minutes", 60)) }
            "unblock_app" -> ParentAuth.gate(c, ui) { unblockApp(c, ui, s(a, "app")) }
            "set_app_limit" -> ParentAuth.gate(c, ui) { setLimit(c, ui, s(a, "app"), a.optInt("minutes", 0)) }
            "extra_time" -> ParentAuth.gate(c, ui) { extraTime(c, ui, s(a, "app"), a.optInt("minutes", 0)) }
            "set_screen_limit" -> ParentAuth.gate(c, ui) { setScreenLimit(c, a) }
            "screen_time" -> screenTime(c, ui, s(a, "app"))
            "list_restrictions" -> restrictions(c)
            "add_schedule" -> ParentAuth.gate(c, ui) { addSchedule(c, a) }
            "shorts_control" -> ParentAuth.gate(c, ui) { shortsControl(c, s(a, "app"), s(a, "action"), a.optInt("minutes", 0)) }
            "shorts_status" -> shortsStatus(c)
            "shorts_debug" -> {
                ShortsGuard.debugUntil = System.currentTimeMillis() + 120000L
                Reply("🔎 Debug mode is on for 2 minutes. Open YouTube Shorts or Instagram Reels now and swipe a little, then open Focus Lock > Settings > Check blocking status. Lines starting with ID or SELECTED show what the app exposes.")
            }
            "play_music" -> playMusic(c, s(a, "query"), s(a, "app"), a.optInt("minutes", 0))
            "schedule_music" -> ParentAuth.gate(c, ui) { scheduleMusic(c, a) }
            "list_music" -> listMusic(c)
            "delete_music" -> ParentAuth.gate(c, ui) { deleteMusic(c, s(a, "which")) }
            "stop_music" -> stopMusic(c)
            "read_sms" -> readSms(c, ui, a.optInt("count", 5), s(a, "kind"))
            "sms_auto" -> smsAuto(c, ui, a.optBoolean("on", true))
            "sms_import" -> smsImport(c, ui, a.optInt("days", 30))
            "add_event" -> addEvent(c, ui, a)
            "agenda" -> agenda(c, ui, s(a, "date"))
            "weather" -> weather(c, ui, s(a, "place"))
            "add_to_list" -> addToList(c, s(a, "list"), s(a, "items"))
            "show_list" -> showList(c, s(a, "list"))
            "remove_from_list" -> removeFromList(c, s(a, "list"), s(a, "which"))
            "clear_list" -> clearList(c, s(a, "list"))
            "share_list" -> shareList(c, ui, s(a, "list"))
            "ledger_add" -> ledgerAdd(c, a)
            "ledger_show" -> ledgerShow(c)
            "ledger_settle" -> ledgerSettle(c, s(a, "person"))
            "scan_receipt" -> receipt(c, ui)
            "backup_data" -> backup(c, ui)
            "restore_data" -> restore(c, ui)
            "battery" -> battery(c)
            "ring_phone" -> ringPhone(c)
            "telegram_link" -> ParentAuth.gate(c, ui) { telegram(c, s(a, "action")) }
            else -> Reply("I can't do \"$name\" yet.")
        }
    }

    // ---------------------------------------------------------------- parental control
    private fun blockApp(c: Context, ui: UiBridge, name: String, minutes: Int): Reply = withApp(c, ui, name) { app ->
        val m = if (minutes <= 0) 60 else minutes
        Store.edit(app.pkg) { r -> r.blockedUntil = System.currentTimeMillis() + m * 60000L }
        Reply("🔒 " + app.label + " is blocked for " + dur(m) + ".", listOf(Btn("Unblock") { Store.edit(app.pkg) { r -> r.blockedUntil = 0L } }))
    }

    private fun unblockApp(c: Context, ui: UiBridge, name: String): Reply = withApp(c, ui, name) { app ->
        Store.edit(app.pkg) { r -> r.blockedUntil = 0L }
        Reply("🔓 " + app.label + " is unblocked.")
    }

    private fun setLimit(c: Context, ui: UiBridge, name: String, minutes: Int): Reply = withApp(c, ui, name) { app ->
        Store.edit(app.pkg) { r -> r.limitMin = if (minutes < 0) 0 else minutes }
        if (minutes <= 0) Reply("Removed the daily limit for " + app.label + ".")
        else Reply("⏱ " + app.label + " is limited to " + dur(minutes) + " a day.")
    }

    private fun extraTime(c: Context, ui: UiBridge, name: String, minutes: Int): Reply {
        if (minutes <= 0) return Reply("How many extra minutes?")
        if (name.isBlank()) {
            Store.addBonus(c, minutes)
            return Reply("⏱ Added " + dur(minutes) + " to today's total screen time.")
        }
        return withApp(c, ui, name) { app ->
            val r = Store.get(app.pkg)
            if (r == null || r.limitMin <= 0) {
                Reply(app.label + " has no daily limit, so there is nothing to extend.")
            } else {
                Store.edit(app.pkg) { x ->
                    val ms = minutes * 60000L
                    x.usedMs = maxOf(0L, x.usedMs - ms)
                    if (x.baseMs >= 0L) x.baseMs += ms
                }
                Reply("⏱ " + app.label + " gets " + dur(minutes) + " more today.")
            }
        }
    }

    private fun setScreenLimit(c: Context, a: JSONObject): Reply {
        if (!a.has("weekday_minutes") && !a.has("weekend_minutes")) return Reply("What limit should I set?")
        if (a.has("weekday_minutes")) Store.setWeekday(c, maxOf(0, a.optInt("weekday_minutes")))
        if (a.has("weekend_minutes")) Store.setWeekend(c, maxOf(0, a.optInt("weekend_minutes")))
        val wd = Store.weekdayMin(c)
        val we = Store.weekendMin(c)
        return Reply("📱 Total daily screen time: weekdays " + (if (wd > 0) dur(wd) else "no limit") + ", weekends " + (if (we > 0) dur(we) else "no limit") + ".")
    }

    private fun screenTime(c: Context, ui: UiBridge, name: String): Reply {
        if (name.isNotBlank()) {
            return withApp(c, ui, name) { app ->
                val r = Store.get(app.pkg)
                var used = (r?.usedMs ?: 0L) / 60000L
                try {
                    if (r == null && UsageTracker.hasAccess(c)) {
                        UsageTracker.update(c)
                        used = UsageTracker.todayMs(app.pkg, null) / 60000L
                    }
                } catch (e: Exception) {
                }
                val lim = r?.limitMin ?: 0
                Reply("📱 " + app.label + " today: " + dur(used.toInt()) + (if (lim > 0) " of " + dur(lim) else ""))
            }
        }
        val sb = StringBuilder("📱 Screen time today: " + dur((Store.totalUsedMs() / 60000L).toInt()))
        val lim = Store.totalLimitMin()
        if (lim > 0) sb.append(" of ").append(dur(lim + Store.bonusMin()))
        for (t in Store.limitedRules()) sb.append("\n• ").append(labelOf(c, t.first)).append(": ").append(dur((t.third / 60000L).toInt())).append(" of ").append(dur(t.second))
        for (t in ShortsGuard.targets) if (ShortsGuard.mode(c, t.pkg) == "limit") sb.append("\n• ").append(ShortsGuard.describe(c, t))
        return Reply(sb.toString())
    }

    private fun restrictions(c: Context): Reply {
        val sb = StringBuilder()
        val locked = Store.lockedPackages()
        if (locked.isNotEmpty()) sb.append("🔒 Locked now: ").append(locked.joinToString(", ") { labelOf(c, it) }).append("\n")
        val lim = Store.limitedRules()
        if (lim.isNotEmpty()) sb.append("⏱ Daily limits: ").append(lim.joinToString(", ") { labelOf(c, it.first) + " " + dur(it.second) }).append("\n")
        val sc = Store.schedules()
        if (sc.isNotEmpty()) {
            sb.append("🗓 Schedules:\n")
            for (x in sc) sb.append("• ").append(x.name).append(" ").append(Store.hm(x.start)).append("–").append(Store.hm(x.end)).append(" ").append(Store.daysText(x.days)).append(if (x.on) "" else " (off)").append("\n")
        }
        val tot = Store.totalLimitMin()
        if (tot > 0) sb.append("📱 Total limit today: ").append(dur(tot)).append("\n")
        for (t in ShortsGuard.targets) sb.append(ShortsGuard.describe(c, t)).append("\n")
        val mj = Store.musicJobs()
        if (mj.isNotEmpty()) sb.append("🎵 Music schedules: ").append(mj.size).append("\n")
        return Reply(sb.toString().trim())
    }

    private fun addSchedule(c: Context, a: JSONObject): Reply {
        val st = hmToMin(s(a, "start"))
        val en = hmToMin(s(a, "end"))
        if (st < 0 || en < 0) return Reply("I couldn't read the times. Say them like 22:00 and 06:00.")
        val pkgs = LinkedHashSet<String>()
        val labels = ArrayList<String>()
        for (n in s(a, "apps").split(",")) {
            val h = findApps(c, n).firstOrNull() ?: continue
            pkgs.add(h.pkg)
            labels.add(h.label)
        }
        if (pkgs.isEmpty()) return Reply("I couldn't find those apps.")
        val mode = if (s(a, "mode").lowercase().contains("allow")) 1 else 0
        val days = dayMask(s(a, "days"))
        Store.saveSched(c, Sched(UUID.randomUUID().toString(), labels.joinToString(", "), days, st, en, mode, true, pkgs))
        return Reply("🗓 " + labels.joinToString(", ") + (if (mode == 1) " allowed only " else " blocked ") + Store.hm(st) + "–" + Store.hm(en) + ", " + Store.daysText(days) + ".")
    }

    private fun shortsTargets(q: String): List<ShortsGuard.Target> {
        val t = q.lowercase().trim()
        if (t.isEmpty() || t == "all" || t == "everything") return ShortsGuard.targets
        return ShortsGuard.targets.filter { it.name.lowercase().contains(t) || it.pkg.contains(t) }
    }

    private fun shortsControl(c: Context, app: String, action: String, minutes: Int): Reply {
        val ts = shortsTargets(app)
        if (ts.isEmpty()) return Reply("I know Shorts on YouTube, Reels on Instagram and Facebook, and Spotlight on Snapchat.")
        val act = action.lowercase().trim()
        val mode = when {
            act.startsWith("block") -> "block"
            act.startsWith("limit") -> "limit"
            else -> "allow"
        }
        if (mode == "limit" && minutes <= 0) return Reply("How many minutes a day should they be allowed?")
        val sb = StringBuilder()
        for (t in ts) {
            ShortsGuard.set(c, t.pkg, mode, if (mode == "limit") minutes else 0)
            sb.append(ShortsGuard.describe(c, t)).append("\n")
        }
        if (BlockerService.instance == null) sb.append("\n⚠️ Turn on the Focus Lock accessibility service, or this won't work.")
        return Reply("🎬 " + sb.toString().trim())
    }

    private fun shortsStatus(c: Context): Reply =
        Reply("🎬 " + ShortsGuard.targets.joinToString("\n") { ShortsGuard.describe(c, it) })

    // ---------------------------------------------------------------- music
    private fun musicApp(c: Context, sv: String): Int {
        val t = sv.lowercase()
        if (t.contains("spotify")) return 0
        if (t.contains("youtube") && t.contains("music") || t.contains("ytm")) return 1
        if (t.contains("youtube")) return 2
        val pm = c.packageManager
        return if (pm.getLaunchIntentForPackage(MusicPlayer.pkgOf(0)) != null) 0 else 1
    }

    private fun appName(app: Int): String = when (app) { 0 -> "Spotify"; 1 -> "YouTube Music"; else -> "YouTube" }

    private fun playMusic(c: Context, query: String, app: String, minutes: Int): Reply {
        if (query.isBlank()) return Reply("What should I play?")
        val ap = musicApp(c, app)
        val j = MusicJob("now", ap, query, 0, 0, 127, maxOf(0, minutes), true, "")
        return if (MusicPlayer.fire(c, j)) Reply("🎵 Playing \"$query\" in " + appName(ap) + "…")
        else Reply("I couldn't start it. " + appName(ap) + " may not be installed, or it is locked right now.")
    }

    private fun scheduleMusic(c: Context, a: JSONObject): Reply {
        val q = s(a, "query")
        val tm = hmToMin(s(a, "time"))
        if (q.isEmpty() || tm < 0) return Reply("What should I play, and at what time?")
        val ap = musicApp(c, s(a, "app"))
        val mask = dayMask(s(a, "days"))
        Store.saveMusic(c, MusicJob(UUID.randomUUID().toString(), ap, q, tm / 60, tm % 60, mask, maxOf(0, a.optInt("minutes", 0)), true, ""))
        return Reply("🎵 \"$q\" will play in " + appName(ap) + " at " + Store.hm(tm) + ", " + Store.daysText(mask) + ".")
    }

    private fun listMusic(c: Context): Reply {
        val l = Store.musicJobs()
        if (l.isEmpty()) return Reply("No music is scheduled.")
        return Reply("🎵 Scheduled music:\n" + l.mapIndexed { i, j -> "${i + 1}. " + Store.hm(j.hour * 60 + j.min) + " · " + appName(j.app) + " · " + j.text.take(40) + " · " + Store.daysText(j.days) }.joinToString("\n"))
    }

    private fun deleteMusic(c: Context, which: String): Reply {
        val l = Store.musicJobs()
        val hit: MusicJob? = if (which.isNotEmpty() && which.all { it.isDigit() }) l.getOrNull(which.toInt() - 1)
        else l.firstOrNull { it.text.lowercase().contains(which.lowercase()) }
        if (hit == null) return Reply("I couldn't find that music schedule.")
        Store.deleteMusic(c, hit.id)
        return Reply("Removed: " + hit.text.take(40))
    }

    private fun stopMusic(c: Context): Reply {
        MusicPlayer.stopLocal()
        try {
            Silencer.pauseAny(c)
        } catch (e: Exception) {
        }
        AlarmService.stop(c)
        return Reply("⏹ Stopped.")
    }

    // ---------------------------------------------------------------- SMS
    private fun readSms(c: Context, ui: UiBridge, count: Int, kind: String): Reply {
        needPerms(c, ui, listOf(Manifest.permission.READ_SMS)) { readSms(c, ui, count, kind) }?.let { return it }
        val n = if (count <= 0) 5 else minOf(count, 10)
        val l = SmsBank.recent(c, n, kind.lowercase().startsWith("card"))
        if (l.isEmpty()) return Reply("I couldn't find any bank messages.")
        return Reply("💬 Last " + l.size + (if (kind.lowercase().startsWith("card")) " card" else " bank") + " SMS:\n\n" + l.mapIndexed { i, t -> "${i + 1}. $t" }.joinToString("\n\n"))
    }

    private fun smsAuto(c: Context, ui: UiBridge, on: Boolean): Reply {
        if (!on) {
            AgentPrefs.put(c, "sms_auto", "0")
            return Reply("Automatic bank SMS logging is off.")
        }
        needPerms(c, ui, listOf(Manifest.permission.RECEIVE_SMS)) { smsAuto(c, ui, true) }?.let { return it }
        AgentPrefs.put(c, "sms_auto", "1")
        return Reply("✅ New bank and card SMS will be added as expenses automatically. OTP messages are ignored. Say \"import last 30 days of bank SMS\" to add older ones.")
    }

    private fun smsImport(c: Context, ui: UiBridge, days: Int): Reply {
        needPerms(c, ui, listOf(Manifest.permission.READ_SMS)) { smsImport(c, ui, days) }?.let { return it }
        val d = if (days <= 0) 30 else minOf(days, 365)
        Thread {
            val n = try {
                SmsBank.importRecent(c, d)
            } catch (e: Exception) {
                -1
            }
            later { ui.bot(Reply(if (n < 0) "I couldn't read the messages." else "💸 Added $n expenses from the last $d days of bank SMS.")) }
        }.start()
        return Reply("Reading your bank SMS…")
    }

    // ---------------------------------------------------------------- calendar
    private fun addEvent(c: Context, ui: UiBridge, a: JSONObject): Reply {
        needPerms(c, ui, listOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)) { addEvent(c, ui, a) }?.let { return it }
        val title = s(a, "title")
        val st = AgentTools.parseTime(s(a, "start"))
        if (title.isEmpty() || st == null) return Reply("I need a title and a start time for the event.")
        val len = if (a.optInt("minutes", 60) <= 0) 60 else a.optInt("minutes", 60)
        val err = CalendarTools.add(c, title, st, st + len * 60000L, s(a, "location"))
        return if (err != null) Reply(err) else Reply("📅 Added to your calendar\n$title\n" + AgentTools.fmt(st))
    }

    private fun agenda(c: Context, ui: UiBridge, date: String): Reply {
        needPerms(c, ui, listOf(Manifest.permission.READ_CALENDAR)) { agenda(c, ui, date) }?.let { return it }
        val d = try {
            if (date.isBlank()) LocalDate.now(zone) else LocalDate.parse(date.take(10))
        } catch (e: Exception) {
            LocalDate.now(zone)
        }
        val from = d.atStartOfDay(zone).toInstant().toEpochMilli()
        val to = d.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val lines = CalendarTools.agenda(c, from, to)
        val title = d.format(DateTimeFormatter.ofPattern("EEEE d MMM", Locale.ENGLISH))
        return if (lines.isEmpty()) Reply("📅 Nothing on your calendar for $title.") else Reply("📅 $title\n" + lines.joinToString("\n"))
    }

    // ---------------------------------------------------------------- weather
    private fun weather(c: Context, ui: UiBridge, place: String): Reply {
        if (place.isEmpty()) {
            needPerms(c, ui, listOf(Manifest.permission.ACCESS_COARSE_LOCATION)) { weather(c, ui, place) }?.let { return it }
        }
        Thread {
            val r = Weather.report(c, place)
            later { ui.bot(Reply(r ?: "I couldn't get the weather. Try a city name, for example: weather in Pune.")) }
        }.start()
        return Reply("🌤 Checking the weather…")
    }

    // ---------------------------------------------------------------- lists
    private fun listName(sv: String): String = if (sv.isBlank()) "Shopping" else sv.trim().replaceFirstChar { it.uppercase() }

    private fun addToList(c: Context, list: String, items: String): Reply {
        val name = listName(list)
        val parts = items.split(Regex("[,;\n]")).map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) return Reply("What should I add?")
        val db = AgentDb.get(c)
        for (p in parts) db.addListItem(name, p)
        return Reply("🛒 Added " + parts.size + " to " + name + ": " + parts.joinToString(", "))
    }

    private fun showList(c: Context, list: String): Reply {
        val db = AgentDb.get(c)
        if (list.isBlank()) {
            val n = db.listNames()
            return if (n.isEmpty()) Reply("You have no lists yet. Say: add milk and eggs to my shopping list.") else Reply("📝 Your lists: " + n.joinToString(", "))
        }
        val e = db.listEntries(listName(list))
        if (e.isEmpty()) return Reply(listName(list) + " is empty.")
        val btns = e.take(6).mapIndexed { i, p -> Btn("✓ " + (i + 1) + " " + p.second.take(14)) { db.removeListEntry(p.first) } }
        return Reply("📝 " + listName(list) + ":\n" + e.mapIndexed { i, p -> "${i + 1}. ${p.second}" }.joinToString("\n"), btns)
    }

    private fun removeFromList(c: Context, list: String, which: String): Reply {
        val db = AgentDb.get(c)
        val e = db.listEntries(listName(list))
        val hit = if (which.isNotEmpty() && which.all { it.isDigit() }) e.getOrNull(which.toInt() - 1) else e.firstOrNull { it.second.lowercase().contains(which.lowercase()) }
        if (hit == null) return Reply("I couldn't find that on " + listName(list) + ".")
        db.removeListEntry(hit.first)
        return Reply("✓ Removed " + hit.second)
    }

    private fun clearList(c: Context, list: String): Reply {
        AgentDb.get(c).clearList(listName(list))
        return Reply("🗑 " + listName(list) + " is cleared.")
    }

    private fun shareList(c: Context, ui: UiBridge, list: String): Reply {
        val e = AgentDb.get(c).listEntries(listName(list))
        if (e.isEmpty()) return Reply(listName(list) + " is empty.")
        val text = listName(list) + ":\n" + e.joinToString("\n") { "• " + it.second }
        if (!ui.interactive) return Reply(text)
        val i = Intent(Intent.ACTION_SEND)
        i.type = "text/plain"
        i.putExtra(Intent.EXTRA_TEXT, text)
        ui.go(Intent.createChooser(i, "Share " + listName(list)))
        return Reply("📤 Choose where to share " + listName(list) + ".")
    }

    // ---------------------------------------------------------------- ledger
    private fun ledgerAdd(c: Context, a: JSONObject): Reply {
        val person = s(a, "person").replaceFirstChar { it.uppercase() }
        val amt = a.optDouble("amount", 0.0)
        if (person.isEmpty() || amt <= 0.0) return Reply("Who, and how much?")
        val owesMe = !s(a, "direction").lowercase().contains("i_owe") && !s(a, "direction").lowercase().contains("i owe")
        AgentDb.get(c).addLedger(System.currentTimeMillis(), person, if (owesMe) amt else -amt, s(a, "note"))
        return Reply("📒 " + (if (owesMe) "$person owes you " else "You owe $person ") + rs(amt) + ".\n" + ledgerText(c))
    }

    private fun ledgerText(c: Context): String {
        val t = AgentDb.get(c).ledgerTotals()
        if (t.isEmpty()) return "Nobody owes anything. All settled."
        return t.joinToString("\n") { if (it.second > 0) it.first + " owes you " + rs(it.second) else "You owe " + it.first + " " + rs(-it.second) }
    }

    private fun ledgerShow(c: Context): Reply = Reply("📒 " + ledgerText(c))

    private fun ledgerSettle(c: Context, person: String): Reply {
        val n = AgentDb.get(c).settleLedger(person)
        return if (n == 0) Reply("I have nothing noted for $person.") else Reply("✅ Settled with $person.")
    }

    // ---------------------------------------------------------------- receipts
    private fun receipt(c: Context, ui: UiBridge): Reply {
        if (!ui.interactive) return Reply("Please send receipts from the phone app.")
        ui.pickImage { uri ->
            if (uri == null) {
                ui.bot(Reply("No picture chosen."))
            } else {
                ui.bot(Reply("🧾 Reading the receipt…"))
                Thread {
                    val r = readReceipt(c, ui, uri)
                    later { ui.bot(r) }
                }.start()
            }
        }
        return Reply("📷 Pick a photo of the receipt or bill.")
    }

    private fun readReceipt(c: Context, ui: UiBridge, uri: Uri): Reply {
        try {
            val o = BitmapFactory.Options()
            o.inJustDecodeBounds = true
            c.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
            var sample = 1
            while (maxOf(o.outWidth, o.outHeight) / sample > 1600) sample *= 2
            val o2 = BitmapFactory.Options()
            o2.inSampleSize = sample
            val bmp = c.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o2) } ?: return Reply("I couldn't open that picture.")
            val bos = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, 80, bos)
            val b64 = Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP)
            val prompt = "This is a receipt or bill from India. Reply with JSON only: {\"merchant\": string, \"total\": number (the final amount paid in rupees), " +
                "\"date\": \"YYYY-MM-DD\" or \"\", \"category\": one of Food, Groceries, Travel, Bills, Shopping, Health, Entertainment, Education, Other}. " +
                "If it is not a receipt reply {\"total\": 0}."
            val res = AgentLlm.vision(c, prompt, b64)
            if (res.second != null) return Reply("I couldn't read it: " + res.second)
            val j = JSONObject((res.first ?: "{}").replace("```json", "").replace("```", "").trim())
            val total = j.optDouble("total", 0.0)
            if (total <= 0.0) return Reply("I couldn't find a total on that picture. Try a clearer photo.")
            val merchant = j.optString("merchant", "").trim()
            val cat = j.optString("category", "Other").ifEmpty { "Other" }
            val ts = try {
                LocalDate.parse(j.optString("date", "").take(10)).atStartOfDay(zone).plusHours(12).toInstant().toEpochMilli()
            } catch (e: Exception) {
                System.currentTimeMillis()
            }
            return Reply("🧾 " + (if (merchant.isNotEmpty()) merchant else "Receipt") + "\n" + rs(total) + " · " + cat, listOf(
                Btn("Add " + rs(total)) {
                    AgentDb.get(c).addExpense(ts, total, cat, merchant, "expense")
                    ui.bot(Reply("✅ Added " + rs(total) + " · " + cat))
                },
                Btn("Cancel") { }
            ))
        } catch (e: Exception) {
            return Reply("I couldn't read that receipt.")
        }
    }

    // ---------------------------------------------------------------- backup
    private fun backup(c: Context, ui: UiBridge): Reply {
        if (!ui.interactive) return Reply("Please make backups from the phone app.")
        val name = "assistant-backup-" + LocalDate.now(zone) + ".json"
        ui.saveFile(name, AgentDb.get(c).dump().toString())
        return Reply("💾 Choose where to save your backup (Google Drive, Files…).")
    }

    private fun restore(c: Context, ui: UiBridge): Reply {
        if (!ui.interactive) return Reply("Please restore from the phone app.")
        return Reply("Restoring replaces your current reminders, tasks, expenses and lists with the backup. Continue?", listOf(
            Btn("Yes, restore") {
                ui.openFile { text ->
                    if (text == null) {
                        ui.bot(Reply("No file chosen."))
                    } else {
                        try {
                            AgentDb.get(c).restore(JSONObject(text))
                            Timekeeper.rescheduleAll(c)
                            ui.bot(Reply("✅ Restored."))
                        } catch (e: Exception) {
                            ui.bot(Reply("That doesn't look like one of my backup files."))
                        }
                    }
                }
            },
            Btn("Cancel") { }
        ))
    }

    // ---------------------------------------------------------------- phone
    private fun battery(c: Context): Reply {
        val i = c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val st = i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        if (level < 0) return Reply("I couldn't read the battery.")
        val charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
        return Reply("🔋 Battery " + (level * 100 / scale) + "%" + (if (charging) " (charging)" else ""))
    }

    private fun ringPhone(c: Context): Reply {
        try {
            val am = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
        } catch (e: Exception) {
        }
        AlarmService.start(c, 0L, "Find my phone")
        return Reply("🔔 Ringing your phone. Say \"stop\" or tap the notification to stop it.")
    }

    // ---------------------------------------------------------------- Telegram link
    private fun telegram(c: Context, action: String): Reply {
        val act = action.lowercase()
        if (act.startsWith("stop")) {
            AgentPrefs.put(c, "tg_on", "0")
            TelegramLink.stop(c)
            return Reply("Telegram link is off.")
        }
        if (act.startsWith("status")) {
            return Reply("Telegram: " + (if (TelegramLink.enabled(c)) (if (TelegramLink.chat(c).isEmpty()) "waiting for the pairing code" else "linked") else "off"))
        }
        if (TelegramLink.token(c).isEmpty()) {
            return Reply("First create your own bot: open @BotFather in Telegram, send /newbot, and paste the token in this app's ⚙ settings. Then ask me again.")
        }
        val code = TelegramLink.newCode(c)
        AgentPrefs.put(c, "tg_chat", "")
        AgentPrefs.put(c, "tg_on", "1")
        TelegramLink.start(c)
        return Reply("📨 Open your bot in Telegram and send:\n/start $code")
    }
}
