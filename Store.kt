package com.focuslock.app

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import org.json.JSONObject
import java.security.MessageDigest
import java.util.Calendar
import java.util.UUID

class Rule(var blockedUntil: Long = 0L, var limitMin: Int = 0, var usedMs: Long = 0L, var baseMs: Long = -1L)

/** mode 0 = block during window, mode 1 = allow only during window. days: bit0=Mon ... bit6=Sun. */
data class Sched(
    val id: String, var name: String, var days: Int, var start: Int, var end: Int,
    var mode: Int, var on: Boolean, val pkgs: MutableSet<String>
)

/** app: 0 = Spotify, 1 = YouTube Music, 2 = YouTube. text = song name or a link. */
data class MusicJob(
    val id: String, var app: Int, var text: String, var hour: Int, var min: Int,
    var days: Int, var durationMin: Int, var on: Boolean, var lastDay: String
)

object Store {
    private var sp: SharedPreferences? = null
    private val rules = LinkedHashMap<String, Rule>()
    private var day = ""
    private val scheds = ArrayList<Sched>()
    private val music = ArrayList<MusicJob>()
    private var limStart = 240   // limits start 4:00 AM
    private var limEnd = 1380    // limits end 11:00 PM (inclusive)
    private var wdMin = 0
    private var weMin = 0
    private var totalUsed = 0L
    private var bonusMin = 0
    private val exempt = HashSet<String>()
    private var essentials: Set<String> = emptySet()

    @Synchronized
    fun init(c: Context) {
        if (sp != null) return
        val s = c.applicationContext.getSharedPreferences("focus", Context.MODE_PRIVATE)
        sp = s
        day = s.getString("day", "") ?: ""
        try {
            val o = JSONObject(s.getString("rules", "{}") ?: "{}")
            val it = o.keys()
            while (it.hasNext()) {
                val k = it.next()
                val r = o.getJSONObject(k)
                rules[k] = Rule(r.optLong("b"), r.optInt("l"), r.optLong("u"), r.optLong("bs", -1L))
            }
        } catch (e: Exception) {
        }
        try {
            val a = org.json.JSONArray(s.getString("sched", "[]") ?: "[]")
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                val p = HashSet<String>()
                val pa = o.getJSONArray("p")
                for (j in 0 until pa.length()) p.add(pa.getString(j))
                scheds.add(Sched(o.getString("id"), o.getString("n"), o.getInt("d"), o.getInt("s"), o.getInt("e"), o.getInt("m"), o.getBoolean("on"), p))
            }
        } catch (e: Exception) {
        }
        try {
            val a = org.json.JSONArray(s.getString("music", "[]") ?: "[]")
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                music.add(MusicJob(o.getString("id"), o.getInt("a"), o.getString("t"), o.getInt("h"), o.getInt("m"), o.getInt("d"), o.getInt("u"), o.getBoolean("on"), o.optString("l", "")))
            }
        } catch (e: Exception) {
        }
        limStart = s.getInt("ls", 240)
        limEnd = s.getInt("le", 1380)
        wdMin = s.getInt("wd", 0)
        weMin = s.getInt("we", 0)
        totalUsed = s.getLong("tu", 0L)
        bonusMin = s.getInt("tb", 0)
        exempt.addAll(s.getStringSet("ex", emptySet()) ?: emptySet())
        essentials = computeEssentials(c.applicationContext)
        rollDay()
    }

    private fun today(): String {
        // The "limit day" starts at the limit start time (4:00 AM), not at midnight.
        val c = Calendar.getInstance()
        c.add(Calendar.MINUTE, -limStart)
        return "${c.get(Calendar.YEAR)}-${c.get(Calendar.DAY_OF_YEAR)}"
    }

    @Synchronized
    private fun rollDay() {
        val t = today()
        if (t != day) {
            day = t
            for (r in rules.values) {
                r.usedMs = 0L
                r.baseMs = 0L
            }
            totalUsed = 0L
            bonusMin = 0
            save()
            saveTotals()
        }
    }

    @Synchronized
    private fun save() {
        val o = JSONObject()
        for ((k, r) in rules) {
            o.put(k, JSONObject().put("b", r.blockedUntil).put("l", r.limitMin).put("u", r.usedMs).put("bs", r.baseMs))
        }
        sp?.edit()?.putString("rules", o.toString())?.putString("day", day)?.apply()
    }

    @Synchronized
    fun get(pkg: String): Rule? {
        rollDay()
        return rules[pkg]
    }

    @Synchronized
    fun edit(pkg: String, f: (Rule) -> Unit) {
        val r = rules.getOrPut(pkg) { Rule() }
        f(r)
        if (r.blockedUntil <= System.currentTimeMillis() && r.limitMin == 0 && r.usedMs == 0L) rules.remove(pkg)
        save()
    }

    @Synchronized
    fun addUsage(pkg: String, msIn: Long) {
        if (msIn <= 0L) return
        val ms = minOf(msIn, 30000L)
        val r = rules[pkg] ?: return
        if (r.limitMin <= 0) return
        rollDay()
        r.usedMs += ms
        save()
    }

    fun isBlocked(r: Rule): Boolean = r.blockedUntil > System.currentTimeMillis()
    fun overLimit(r: Rule): Boolean = r.limitMin > 0 && r.usedMs >= r.limitMin * 60000L
    fun isLocked(pkg: String): Boolean {
        if (lockingSchedule(pkg) != null) return true
        if (totalReached() && !isEssential(pkg) && !isExempt(pkg)) return true
        val r = get(pkg) ?: return false
        return isBlocked(r) || (limitsActive() && overLimit(r))
    }

    @Synchronized
    private fun candidatePkgs(): Set<String> {
        val s = HashSet<String>(rules.keys)
        for (sc in scheds) s.addAll(sc.pkgs)
        return s
    }

    fun lockedPackages(): List<String> = candidatePkgs().filter { isLocked(it) }

    /** Align a limited app's counter with Android's usage log (todayMs = its foreground time today). */
    @Synchronized
    fun syncUsage(pkg: String, todayMs: Long) {
        val r = rules[pkg] ?: return
        if (r.limitMin <= 0) return
        rollDay()
        if (r.baseMs < 0L) {
            r.baseMs = maxOf(0L, todayMs - r.usedMs)
            save()
            return
        }
        val u = todayMs - r.baseMs
        if (u > r.usedMs) {
            r.usedMs = u
            save()
        }
    }

    @Synchronized
    fun syncTotal(sum: Long) {
        rollDay()
        if (sum > totalUsed) {
            totalUsed = sum
            saveTotals()
        }
    }

    @Synchronized
    fun limitedRules(): List<Triple<String, Int, Long>> =
        rules.filter { it.value.limitMin > 0 }.map { Triple(it.key, it.value.limitMin, it.value.usedMs) }

    // ---- scheduled music ----
    @Synchronized
    private fun persistMusic() {
        val a = org.json.JSONArray()
        for (j in music) {
            a.put(JSONObject().put("id", j.id).put("a", j.app).put("t", j.text).put("h", j.hour).put("m", j.min).put("d", j.days).put("u", j.durationMin).put("on", j.on).put("l", j.lastDay))
        }
        sp?.edit()?.putString("music", a.toString())?.apply()
    }

    @Synchronized
    fun musicJobs(): List<MusicJob> = ArrayList(music)

    @Synchronized
    fun saveMusic(c: Context, j: MusicJob) {
        init(c)
        val i = music.indexOfFirst { it.id == j.id }
        if (i >= 0) music[i] = j else music.add(j)
        persistMusic()
        MusicPlayer.scheduleNext(c)
    }

    @Synchronized
    fun deleteMusic(c: Context, id: String) {
        init(c)
        music.removeAll { it.id == id }
        persistMusic()
        MusicPlayer.scheduleNext(c)
    }

    @Synchronized
    fun markFired(c: Context, id: String, key: String) {
        init(c)
        music.firstOrNull { it.id == id }?.lastDay = key
        persistMusic()
    }

    // ---- hours when time limits apply (outside them: no limits) ----
    fun limitStartMin(): Int = limStart
    fun limitEndMin(): Int = limEnd

    fun limitsActive(): Boolean {
        if (limStart == limEnd) return true
        val c = Calendar.getInstance()
        val now = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
        return if (limStart < limEnd) (now >= limStart && now <= limEnd) else (now >= limStart || now <= limEnd)
    }

    @Synchronized
    fun setLimitHours(c: Context, start: Int, end: Int) {
        init(c)
        limStart = start
        limEnd = end
        saveTotals()
    }

    // ---- total daily screen time ----
    private fun computeEssentials(c: Context): Set<String> {
        val s = HashSet<String>()
        s.add(c.packageName)
        s.addAll(listOf(
            "com.android.systemui", "android", "com.android.phone", "com.android.server.telecom",
            "com.android.incallui", "com.samsung.android.incallui", "com.google.android.dialer",
            "com.android.dialer", "com.samsung.android.dialer", "com.google.android.contacts",
            "com.android.contacts", "com.samsung.android.app.contacts", "com.google.android.apps.messaging",
            "com.android.mms", "com.samsung.android.messaging", "com.android.messaging",
            "com.android.emergency", "com.google.android.permissioncontroller", "com.android.permissioncontroller",
            "com.google.android.inputmethod.latin", "com.samsung.android.honeyboard"
        ))
        try {
            val d = (c.getSystemService(Context.TELECOM_SERVICE) as android.telecom.TelecomManager).defaultDialerPackage
            if (d != null) s.add(d)
        } catch (e: Exception) {
        }
        try {
            val m = android.provider.Telephony.Sms.getDefaultSmsPackage(c)
            if (m != null) s.add(m)
        } catch (e: Exception) {
        }
        try {
            val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            for (r in c.packageManager.queryIntentActivities(home, 0)) s.add(r.activityInfo.packageName)
        } catch (e: Exception) {
        }
        return s
    }

    @Synchronized
    fun refreshEssentials(c: Context) {
        init(c)
        essentials = computeEssentials(c.applicationContext)
    }

    @Synchronized
    fun isEssential(pkg: String): Boolean = pkg in essentials

    @Synchronized
    fun isExempt(pkg: String): Boolean = pkg in exempt

    @Synchronized
    private fun saveTotals() {
        sp?.edit()?.putInt("ls", limStart)?.putInt("le", limEnd)?.putInt("wd", wdMin)?.putInt("we", weMin)?.putLong("tu", totalUsed)
            ?.putInt("tb", bonusMin)?.putStringSet("ex", HashSet(exempt))?.apply()
    }

    @Synchronized fun weekdayMin(c: Context): Int { init(c); return wdMin }
    @Synchronized fun weekendMin(c: Context): Int { init(c); return weMin }
    @Synchronized fun bonusMin(): Int = bonusMin
    @Synchronized fun totalUsedMs(): Long = totalUsed

    @Synchronized
    fun setWeekday(c: Context, m: Int) { init(c); wdMin = m; saveTotals() }

    @Synchronized
    fun setWeekend(c: Context, m: Int) { init(c); weMin = m; saveTotals() }

    @Synchronized
    fun addBonus(c: Context, m: Int) { init(c); rollDay(); bonusMin += m; saveTotals() }

    @Synchronized
    fun setExempt(c: Context, set: Set<String>) { init(c); exempt.clear(); exempt.addAll(set); saveTotals() }

    fun totalLimitMin(): Int {
        val d = Calendar.getInstance().get(Calendar.DAY_OF_WEEK)
        return if (d == Calendar.SATURDAY || d == Calendar.SUNDAY) weMin else wdMin
    }

    @Synchronized
    fun totalLeftMs(): Long {
        val lim = totalLimitMin()
        return if (lim <= 0) Long.MAX_VALUE else (lim + bonusMin) * 60000L - totalUsed
    }

    fun totalReached(): Boolean {
        rollDay()
        return limitsActive() && totalLimitMin() > 0 && totalLeftMs() <= 0L
    }

    @Synchronized
    fun addTotal(pkg: String, msIn: Long) {
        if (msIn <= 0L || pkg in essentials) return
        val ms = minOf(msIn, 30000L)
        rollDay()
        totalUsed += ms
        saveTotals()
    }

    // ---- schedules ----
    @Synchronized
    private fun persistScheds() {
        val a = org.json.JSONArray()
        for (s in scheds) {
            val pa = org.json.JSONArray()
            for (p in s.pkgs) pa.put(p)
            a.put(JSONObject().put("id", s.id).put("n", s.name).put("d", s.days).put("s", s.start).put("e", s.end).put("m", s.mode).put("on", s.on).put("p", pa))
        }
        sp?.edit()?.putString("sched", a.toString())?.apply()
    }

    @Synchronized
    fun schedules(): List<Sched> = ArrayList(scheds)

    @Synchronized
    fun saveSched(c: Context, s: Sched) {
        init(c)
        val i = scheds.indexOfFirst { it.id == s.id }
        if (i >= 0) scheds[i] = s else scheds.add(s)
        persistScheds()
    }

    @Synchronized
    fun deleteSched(c: Context, id: String) {
        init(c)
        scheds.removeAll { it.id == id }
        persistScheds()
    }

    private fun dayOn(mask: Int, i: Int): Boolean = ((mask shr i) and 1) == 1

    fun inWindow(s: Sched): Boolean {
        val c = Calendar.getInstance()
        val now = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
        val d = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7
        val y = (d + 6) % 7
        if (s.start == s.end) return dayOn(s.days, d)
        return if (s.start < s.end) {
            dayOn(s.days, d) && now >= s.start && now < s.end
        } else {
            (dayOn(s.days, d) && now >= s.start) || (dayOn(s.days, y) && now < s.end)
        }
    }

    /** The schedule that currently locks this app, or null. */
    fun lockingSchedule(pkg: String): Sched? {
        var allowOnly: Sched? = null
        var allowOpen = false
        for (s in schedules()) {
            if (!s.on || pkg !in s.pkgs) continue
            if (s.mode == 0) {
                if (inWindow(s)) return s
            } else {
                allowOnly = s
                if (inWindow(s)) allowOpen = true
            }
        }
        return if (allowOnly != null && !allowOpen) allowOnly else null
    }

    fun hm(min: Int): String {
        val c = Calendar.getInstance()
        c.set(Calendar.HOUR_OF_DAY, min / 60)
        c.set(Calendar.MINUTE, min % 60)
        return java.text.SimpleDateFormat("h:mm a", java.util.Locale.getDefault()).format(c.time)
    }

    fun daysText(m: Int): String {
        if (m == 127) return "Every day"
        if (m == 31) return "Mon–Fri"
        if (m == 96) return "Sat–Sun"
        val n = arrayOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
        return (0..6).filter { dayOn(m, it) }.joinToString(", ") { n[it] }
    }

    // ---- emergency unlock for Strict mode ----
    fun emergencyAt(c: Context): Long {
        init(c)
        return sp!!.getLong("emergency", 0L)
    }

    fun setEmergencyAt(c: Context, v: Long) {
        init(c)
        sp!!.edit().putLong("emergency", v).apply()
    }

    // ---- PIN + settings ----
    private fun sha(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    fun hasPin(c: Context): Boolean {
        init(c)
        return sp!!.getString("pin", null) != null
    }

    fun setPin(c: Context, p: String) {
        init(c)
        val salt = UUID.randomUUID().toString()
        sp!!.edit().putString("salt", salt).putString("pin", sha(salt + p))
            .putInt("plen", p.length).putBoolean("pnum", p.all { it.isDigit() }).apply()
    }

    fun pinLen(c: Context): Int {
        init(c)
        return sp!!.getInt("plen", 0)
    }

    fun pinNumeric(c: Context): Boolean {
        init(c)
        return sp!!.getBoolean("pnum", false)
    }

    fun checkPin(c: Context, p: String): Boolean {
        init(c)
        val s = sp!!
        return sha((s.getString("salt", "") ?: "") + p) == s.getString("pin", "")
    }

    fun strict(c: Context): Boolean {
        init(c)
        return sp!!.getBoolean("strict", false)
    }

    fun setStrict(c: Context, v: Boolean) {
        init(c)
        sp!!.edit().putBoolean("strict", v).apply()
    }
}
