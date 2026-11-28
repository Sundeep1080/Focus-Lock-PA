package com.focuslock.app

import android.app.Activity
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.pm.PackageManager
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

/** Parent panel: PIN protected. Pick apps, then block them or set daily limits. */
class MainActivity : Activity() {
    private val sel = HashSet<String>()
    private var apps: List<AppItem> = emptyList()
    private var fails = 0
    private var coolUntil = 0L
    private var tab = 0
    private var inMain = false

    companion object {
        var lastUnlock = 0L
    }
    private lateinit var list: LinearLayout
    private lateinit var bar: LinearLayout
    private lateinit var selAllBtn: Button
    private val fmt = SimpleDateFormat("h:mm a", Locale.getDefault())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
    }

    // Ask for the PIN, unless the parent left this screen less than 2 minutes ago.
    override fun onStart() {
        super.onStart()
        if (System.currentTimeMillis() - lastUnlock < 120000L) showMain() else showLock()
    }

    override fun onStop() {
        super.onStop()
        if (inMain) lastUnlock = System.currentTimeMillis()
    }

    // ---------------- lock screen ----------------
    private fun hideKeyboard() {
        val v = currentFocus ?: window.decorView
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(v.windowToken, 0)
    }

    private fun unlocked() {
        lastUnlock = System.currentTimeMillis()
        hideKeyboard()
        showMain()
    }

    private fun showLock() {
        inMain = false
        apps = emptyList()
        val creating = !Store.hasPin(this)
        val numeric = creating || Store.pinNumeric(this)
        val plen = if (creating) 0 else Store.pinLen(this)

        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.gravity = Gravity.CENTER
        col.setBackgroundColor(BG)
        col.setPadding(dp(28), dp(28), dp(28), dp(28))

        val icon = label("🔒", 54f)
        icon.gravity = Gravity.CENTER
        col.addView(icon)
        val title = label(if (creating) "Create parent PIN" else "Enter parent PIN", 22f, INK, true)
        title.gravity = Gravity.CENTER
        col.addView(title)
        val sub = label(if (creating) "4 to 8 digits. Don't share it." else "Unlocks automatically", 13f, MUTED)
        sub.gravity = Gravity.CENTER
        col.addView(sub)

        val p1 = pinField(if (creating) "Choose 4–8 digits" else "PIN", numeric)
        val p2 = pinField("Confirm PIN", true)
        if (creating) p1.imeOptions = EditorInfo.IME_ACTION_NEXT
        col.addView(p1, lp(MATCH, WRAP))
        if (creating) col.addView(p2, lp(MATCH, WRAP))

        fun submit() {
            if (creating) {
                val a = p1.text.toString()
                if (a.length < 4 || !a.all { it.isDigit() }) {
                    toast("Use 4 to 8 digits")
                } else if (a != p2.text.toString()) {
                    toast("PINs don't match")
                } else {
                    Store.setPin(this, a)
                    unlocked()
                }
            } else if (System.currentTimeMillis() < coolUntil) {
                p1.setText("")
                toast("Too many tries. Please wait.")
            } else if (Store.checkPin(this, p1.text.toString())) {
                fails = 0
                unlocked()
            } else {
                p1.setText("")
                fails++
                if (fails >= 5) {
                    fails = 0
                    coolUntil = System.currentTimeMillis() + 30000L
                    toast("Too many tries. Wait 30 seconds.")
                } else {
                    toast("Wrong PIN")
                }
            }
        }

        if (creating) {
            p2.setOnEditorActionListener { _, _, _ -> submit(); true }
        } else {
            p1.setOnEditorActionListener { _, _, _ -> submit(); true }
        }
        if (!creating && plen > 0) {
            p1.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    if ((s?.length ?: 0) >= plen) submit()
                }
            })
        }

        val go = button(if (creating) "Save PIN" else "Unlock", true) { submit() }
        val l = lp(MATCH, WRAP)
        l.topMargin = dp(14)
        col.addView(go, l)
        setContentView(col)

        p1.requestFocus()
        p1.postDelayed({
            (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(p1, 0)
        }, 250L)
    }

    // ---------------- main screen ----------------
    private fun a11yOn(): Boolean {
        val s = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        val cn = ComponentName(this, BlockerService::class.java)
        return s.contains(cn.flattenToString()) || s.contains(cn.flattenToShortString())
    }

    private fun showMain() {
        inMain = true
        if (apps.isEmpty()) apps = loadApps()
        Store.refreshEssentials(this)
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setBackgroundColor(BG)

        val head = LinearLayout(this)
        head.gravity = Gravity.CENTER_VERTICAL
        head.setPadding(dp(16), dp(16), dp(12), dp(6))
        head.addView(label("🎯 Focus Lock", 22f, INK, true), lp(0, WRAP, 1f))
        head.addView(button("⚙") { showSettings() })
        col.addView(head, lp(MATCH, WRAP))

        val tabs = LinearLayout(this)
        tabs.setPadding(dp(12), 0, dp(12), dp(4))
        val t1 = lp(0, WRAP, 1f)
        t1.setMargins(dp(4), 0, dp(4), 0)
        val t2 = lp(0, WRAP, 1f)
        t2.setMargins(dp(4), 0, dp(4), 0)
        tabs.addView(button("📱 Apps", tab == 0) { tab = 0; showMain() }, t1)
        tabs.addView(button("🗓 Schedules", tab == 1) { tab = 1; showMain() }, t2)
        col.addView(tabs, lp(MATCH, WRAP))

        if (!a11yOn()) {
            val ban = LinearLayout(this)
            ban.orientation = LinearLayout.VERTICAL
            ban.setPadding(dp(14), dp(10), dp(14), dp(10))
            val g = GradientDrawable()
            g.cornerRadius = dp(12).toFloat()
            g.setColor(Color.parseColor("#FEF3C7"))
            ban.background = g
            ban.addView(label("Blocking is OFF. Open Accessibility settings, find Focus Lock and turn it on.", 14f, AMBER))
            ban.addView(button("Open Accessibility settings", true) {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            })
            val bl = lp(MATCH, WRAP)
            bl.setMargins(dp(12), dp(4), dp(12), dp(6))
            col.addView(ban, bl)
        }

        if (!UsageTracker.hasAccess(this)) {
            banner(col, "Turn on Usage access so time limits are accurate.", "Open Usage access settings") {
                startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            }
        }
        selAllBtn = button("Select all") { toggleAll() }
        val sr = lp(MATCH, WRAP)
        sr.setMargins(dp(12), dp(4), dp(12), dp(4))
        col.addView(selAllBtn, sr)

        list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        list.setPadding(dp(12), dp(4), dp(12), dp(12))
        val sc = ScrollView(this)
        sc.addView(list)
        col.addView(sc, lp(MATCH, 0, 1f))

        bar = LinearLayout(this)
        bar.setBackgroundColor(Color.WHITE)
        bar.setPadding(dp(10), dp(10), dp(10), dp(10))
        bar.visibility = View.GONE
        val bm = lp(0, WRAP, 1f)
        bm.setMargins(dp(4), 0, dp(4), 0)
        bar.addView(button("⛔ Block", true) { act("block") }, bm)
        bar.addView(button("⏱ Limit") { act("limit") }, bm)
        bar.addView(button("Unblock") { act("free") }, bm)
        col.addView(bar, lp(MATCH, WRAP))

        setContentView(col)
        fill()
        hideKeyboard()
    }

    private fun banner(col: LinearLayout, msg: String, btn: String, onClick: () -> Unit) {
        val ban = LinearLayout(this)
        ban.orientation = LinearLayout.VERTICAL
        ban.setPadding(dp(14), dp(10), dp(14), dp(10))
        val g = GradientDrawable()
        g.cornerRadius = dp(12).toFloat()
        g.setColor(Color.parseColor("#FEF3C7"))
        ban.background = g
        ban.addView(label(msg, 14f, AMBER))
        ban.addView(button(btn, true) { onClick() })
        val bl = lp(MATCH, WRAP)
        bl.setMargins(dp(12), dp(4), dp(12), dp(6))
        col.addView(ban, bl)
    }

    private fun status(pkg: String): Pair<String, Int> {
        val r = Store.get(pkg) ?: return Pair("Free", MUTED)
        val now = System.currentTimeMillis()
        if (Store.isBlocked(r)) {
            val t = if (r.blockedUntil > now + 31536000000L) "⛔ Blocked until you unblock"
            else "⛔ Blocked until " + fmt.format(Date(r.blockedUntil))
            return Pair(t, RED)
        }
        if (r.limitMin > 0 && !Store.limitsActive()) return Pair("⏱ Limits paused until " + Store.hm(Store.limitStartMin()), AMBER)
        if (Store.overLimit(r)) return Pair("⏱ Daily limit reached", RED)
        if (r.limitMin > 0) {
            val left = (r.limitMin * 60000L - r.usedMs + 59999L) / 60000L
            return Pair("⏱ $left min left of ${r.limitMin}", AMBER)
        }
        return Pair("Free", MUTED)
    }

    private fun fill() {
        list.removeAllViews()
        if (tab == 1) {
            fillSchedules()
            return
        }
        for (a in apps) {
            val on = a.pkg in sel
            val row = LinearLayout(this)
            row.gravity = Gravity.CENTER_VERTICAL
            row.setPadding(dp(10), dp(8), dp(10), dp(8))
            val g = GradientDrawable()
            g.cornerRadius = dp(14).toFloat()
            g.setColor(Color.WHITE)
            g.setStroke(dp(if (on) 2 else 1), if (on) ACCENT else LINE)
            row.background = g

            val cb = CheckBox(this)
            cb.isChecked = on
            cb.setOnClickListener { toggle(a.pkg) }
            row.addView(cb)

            val iv = ImageView(this)
            iv.setImageDrawable(a.icon)
            val il = lp(dp(40), dp(40))
            il.setMargins(dp(4), 0, dp(12), 0)
            row.addView(iv, il)

            val txt = LinearLayout(this)
            txt.orientation = LinearLayout.VERTICAL
            txt.addView(label(a.label, 16f, INK, true))
            val st = status(a.pkg)
            txt.addView(label(st.first, 12f, st.second))
            row.addView(txt, lp(0, WRAP, 1f))

            row.setOnClickListener { toggle(a.pkg) }
            val rl = lp(MATCH, WRAP)
            rl.bottomMargin = dp(8)
            list.addView(row, rl)
        }
        updateBar()
    }

    private fun updateBar() {
        bar.visibility = if (tab == 0 && sel.isNotEmpty()) View.VISIBLE else View.GONE
        selAllBtn.visibility = if (tab == 0) View.VISIBLE else View.GONE
        selAllBtn.text = if (apps.isNotEmpty() && sel.size == apps.size) "Clear selection" else "Select all (${apps.size})"
    }

    private fun toggle(pkg: String) {
        if (!sel.remove(pkg)) sel.add(pkg)
        fill()
    }

    private fun toggleAll() {
        if (apps.isNotEmpty() && sel.size == apps.size) sel.clear() else for (a in apps) sel.add(a.pkg)
        fill()
    }

    // ---------------- actions ----------------
    private fun choose(title: String, labels: Array<String>, onPick: (Int) -> Unit) {
        AlertDialog.Builder(this).setTitle(title).setItems(labels) { _, i -> onPick(i) }.show()
    }

    private fun askMinutes(title: String, onVal: (Int) -> Unit) {
        val et = EditText(this)
        et.inputType = InputType.TYPE_CLASS_NUMBER
        et.hint = "Minutes"
        AlertDialog.Builder(this).setTitle(title).setView(et)
            .setPositiveButton("OK") { _, _ ->
                val v = et.text.toString().toIntOrNull() ?: 0
                if (v > 0) onVal(v)
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun endOfDay(): Long {
        val c = Calendar.getInstance()
        c.add(Calendar.DAY_OF_YEAR, 1)
        c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }

    private fun applyBlock(until: Long) {
        for (p in sel) Store.edit(p) { it.blockedUntil = until }
        sel.clear()
        fill()
        toast("Blocked")
    }

    private fun applyLimit(min: Int) {
        val access = UsageTracker.hasAccess(this)
        if (access) UsageTracker.update(this)
        for (p in sel) {
            val nowMs = if (access) UsageTracker.todayMs(p, null) else -1L
            Store.edit(p) {
                it.limitMin = if (min < 0) 0 else min
                if (min < 0) it.usedMs = 0L
                if (min > 0) it.baseMs = if (nowMs < 0L) -1L else maxOf(0L, nowMs - it.usedMs)
            }
        }
        sel.clear()
        fill()
        toast(if (min < 0) "Limit removed" else "Limit set: $min min/day")
    }

    private fun act(kind: String) {
        val strict = Store.strict(this)
        val lockedNow = sel.any { Store.isLocked(it) }
        val hasLimit = sel.any { (Store.get(it)?.limitMin ?: 0) > 0 }
        val now = System.currentTimeMillis()
        if (kind == "free") {
            if (strict && lockedNow) {
                toast("Strict mode is on. Wait for the block to end.")
                return
            }
            for (p in sel) Store.edit(p) {
                it.blockedUntil = 0L
                it.usedMs = 0L
            }
            sel.clear()
            fill()
            toast("Unblocked")
        } else if (kind == "block") {
            if (strict && lockedNow) {
                toast("Strict mode is on. Active blocks can't be changed.")
                return
            }
            choose("Block ${sel.size} app(s)", arrayOf("30 minutes", "1 hour", "2 hours", "4 hours", "Rest of today", "Until I unblock", "Custom…")) { i ->
                when (i) {
                    0 -> applyBlock(now + 30 * 60000L)
                    1 -> applyBlock(now + 60 * 60000L)
                    2 -> applyBlock(now + 120 * 60000L)
                    3 -> applyBlock(now + 240 * 60000L)
                    4 -> applyBlock(endOfDay())
                    5 -> applyBlock(Long.MAX_VALUE / 2)
                    6 -> askMinutes("Block for how many minutes?") { m -> applyBlock(System.currentTimeMillis() + m * 60000L) }
                    else -> {}
                }
            }
        } else if (kind == "limit") {
            if (strict && hasLimit) {
                toast("Strict mode is on. Limits can't be changed.")
                return
            }
            choose("Daily limit for ${sel.size} app(s)", arrayOf("15 minutes", "30 minutes", "1 hour", "2 hours", "Custom…", "Remove limit")) { i ->
                when (i) {
                    0 -> applyLimit(15)
                    1 -> applyLimit(30)
                    2 -> applyLimit(60)
                    3 -> applyLimit(120)
                    4 -> askMinutes("Daily limit (minutes)") { m -> applyLimit(m) }
                    5 -> applyLimit(-1)
                    else -> {}
                }
            }
        }
    }

    // ---------------- schedules ----------------
    private class Tpl(val name: String, val days: Int, val start: Int, val end: Int, val mode: Int)

    private val tpls = listOf(
        Tpl("🏫 School hours (Mon–Fri 8–3)", 31, 8 * 60, 15 * 60, 0),
        Tpl("🌙 Bedtime (every night 9:30 PM–7 AM)", 127, 21 * 60 + 30, 7 * 60, 0),
        Tpl("📚 Homework time (Mon–Fri 5–7 PM)", 31, 17 * 60, 19 * 60, 0),
        Tpl("🍽 Dinner time (7:30–8:30 PM)", 127, 19 * 60 + 30, 20 * 60 + 30, 0),
        Tpl("🎮 Allow only Sat–Sun 4–6 PM", 96, 16 * 60, 18 * 60, 1),
        Tpl("✏️ Custom", 127, 9 * 60, 17 * 60, 0)
    )

    private fun fillSchedules() {
        val add = button("+ New schedule", true) { newSchedule() }
        val al = lp(MATCH, WRAP)
        al.bottomMargin = dp(10)
        list.addView(add, al)
        val all = Store.schedules()
        if (all.isEmpty()) list.addView(label("No schedules yet. Tap + New schedule and try School hours or Bedtime.", 14f, MUTED))
        for (s in all) {
            val card = LinearLayout(this)
            card.orientation = LinearLayout.VERTICAL
            card.setPadding(dp(14), dp(12), dp(14), dp(12))
            val g = GradientDrawable()
            g.cornerRadius = dp(14).toFloat()
            g.setColor(Color.WHITE)
            g.setStroke(dp(1), LINE)
            card.background = g
            val inWin = s.on && Store.inWindow(s)
            card.addView(label(s.name + (if (s.on) "" else "  (off)"), 16f, INK, true))
            card.addView(label(Store.daysText(s.days) + " · " + Store.hm(s.start) + " – " + Store.hm(s.end), 13f, MUTED))
            val what = if (s.mode == 0) "Blocks " + s.pkgs.size + " app(s)" else "Allows " + s.pkgs.size + " app(s) only in this time"
            val note = if (!s.on) "" else if (s.mode == 0) (if (inWin) "  ● blocking now" else "") else (if (inWin) "  ● allowed now" else "  ● blocked now")
            card.addView(label(what + note, 12f, AMBER))
            card.setOnClickListener { scheduleMenu(s) }
            val cl = lp(MATCH, WRAP)
            cl.bottomMargin = dp(8)
            list.addView(card, cl)
        }
        updateBar()
    }

    private fun newSchedule() {
        choose("New schedule", tpls.map { it.name }.toTypedArray()) { i -> pickApps(tpls[i]) }
    }

    private fun pickApps(t: Tpl) {
        val labels = apps.map { it.label }.toTypedArray()
        val checked = BooleanArray(apps.size) { apps[it].pkg in sel }
        AlertDialog.Builder(this).setTitle("Choose apps").setMultiChoiceItems(labels, checked) { _, i, c -> checked[i] = c }
            .setPositiveButton("Next") { _, _ ->
                val p = HashSet<String>()
                for (i in apps.indices) if (checked[i]) p.add(apps[i].pkg)
                if (p.isEmpty()) toast("Pick at least one app")
                else confirmSchedule(Sched(UUID.randomUUID().toString(), t.name, t.days, t.start, t.end, t.mode, true, p))
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun confirmSchedule(s: Sched) {
        val msg = (if (s.mode == 0) "Blocks " + s.pkgs.size + " app(s)" else "Allows " + s.pkgs.size + " app(s) only in this time") +
            "\n" + Store.daysText(s.days) + "\n" + Store.hm(s.start) + " – " + Store.hm(s.end)
        AlertDialog.Builder(this).setTitle(s.name).setMessage(msg)
            .setPositiveButton("Save") { _, _ ->
                Store.saveSched(this, s)
                fill()
                toast("Schedule saved")
            }
            .setNeutralButton("Edit time/days") { _, _ -> editTime(s, true) }
            .setNegativeButton("Cancel", null).show()
    }

    private fun editTime(s: Sched, isNew: Boolean) {
        val first = TimePickerDialog(this, { _, h, m ->
            s.start = h * 60 + m
            val second = TimePickerDialog(this, { _, h2, m2 ->
                s.end = h2 * 60 + m2
                editDays(s, isNew)
            }, s.end / 60, s.end % 60, false)
            second.setTitle("Ends at")
            second.show()
        }, s.start / 60, s.start % 60, false)
        first.setTitle("Starts at")
        first.show()
    }

    private fun editDays(s: Sched, isNew: Boolean) {
        val names = arrayOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
        val checked = BooleanArray(7) { ((s.days shr it) and 1) == 1 }
        AlertDialog.Builder(this).setTitle("Days").setMultiChoiceItems(names, checked) { _, i, c -> checked[i] = c }
            .setPositiveButton("OK") { _, _ ->
                var m = 0
                for (i in 0..6) if (checked[i]) m = m or (1 shl i)
                if (m == 0) {
                    toast("Pick at least one day")
                    editDays(s, isNew)
                } else {
                    s.days = m
                    if (isNew) {
                        confirmSchedule(s)
                    } else {
                        Store.saveSched(this, s)
                        fill()
                        toast("Schedule updated")
                    }
                }
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun scheduleMenu(orig: Sched) {
        if (Store.strict(this) && orig.on && Store.inWindow(orig)) {
            toast("Strict mode: an active schedule can't be changed")
            return
        }
        val s = orig.copy()
        choose(s.name, arrayOf(if (s.on) "Turn off" else "Turn on", "Change time & days", "Delete")) { i ->
            when (i) {
                0 -> {
                    s.on = !s.on
                    Store.saveSched(this, s)
                    fill()
                }
                1 -> editTime(s, false)
                2 -> {
                    Store.deleteSched(this, s.id)
                    fill()
                }
                else -> {}
            }
        }
    }

    // ---------------- total screen time ----------------
    private fun totalSummary(): String {
        val wd = Store.weekdayMin(this)
        val we = Store.weekendMin(this)
        if (wd == 0 && we == 0) return "OFF"
        return "Mon–Fri " + (if (wd == 0) "none" else "$wd min") + " · Sat–Sun " + (if (we == 0) "none" else "$we min")
    }

    private fun totalMenu() {
        val used = Store.totalUsedMs() / 60000L
        val lim = Store.totalLimitMin()
        val today = if (lim <= 0) "no limit today" else "used $used of " + (lim + Store.bonusMin()) + " min"
        choose("Screen time: $today", arrayOf("Set Mon–Fri limit", "Set Sat–Sun limit", "Add bonus time today", "Also allow after limit…", "Turn off total limit")) { i ->
            when (i) {
                0 -> askMinutes("Mon–Fri limit (minutes)") { m -> Store.setWeekday(this, m); toast("Mon–Fri limit: $m min") }
                1 -> askMinutes("Sat–Sun limit (minutes)") { m -> Store.setWeekend(this, m); toast("Sat–Sun limit: $m min") }
                2 -> choose("Add bonus time today", arrayOf("15 minutes", "30 minutes", "1 hour")) { j ->
                    val add = intArrayOf(15, 30, 60)[j]
                    Store.addBonus(this, add)
                    toast("Added $add min")
                }
                3 -> pickExempt()
                4 -> {
                    if (Store.strict(this) && (Store.weekdayMin(this) > 0 || Store.weekendMin(this) > 0)) {
                        toast("Strict mode: the total limit can't be turned off")
                    } else {
                        Store.setWeekday(this, 0)
                        Store.setWeekend(this, 0)
                        toast("Total limit OFF")
                    }
                }
                else -> {}
            }
        }
    }

    private fun pickExempt() {
        val labels = apps.map { it.label }.toTypedArray()
        val checked = BooleanArray(apps.size) { Store.isExempt(apps[it].pkg) }
        AlertDialog.Builder(this).setTitle("Also allow after limit").setMultiChoiceItems(labels, checked) { _, i, c -> checked[i] = c }
            .setPositiveButton("Save") { _, _ ->
                val set = HashSet<String>()
                for (i in apps.indices) if (checked[i]) set.add(apps[i].pkg)
                Store.setExempt(this, set)
                var noLimit = 0
                for (p in set) if ((Store.get(p)?.limitMin ?: 0) == 0) noLimit++
                toast(if (noLimit > 0) "Saved. Tip: give these apps their own daily limit (Limit button)." else "Saved")
            }
            .setNegativeButton("Cancel", null).show()
    }

    // ---------------- scheduled music ----------------
    private val musicApps = arrayOf("Spotify", "YouTube Music", "YouTube", "Audio file")

    private fun songName(j: MusicJob): String = if (j.app == 3) j.text.substringAfter("||") else j.text

    private fun musicLabel(j: MusicJob): String =
        (if (j.on) "" else "(off) ") + musicApps[j.app] + " · " + Store.hm(j.hour * 60 + j.min) + " · " + Store.daysText(j.days) + " · " + songName(j).take(24)

    private fun musicMenu() {
        val jobs = Store.musicJobs()
        val labels = ArrayList<String>()
        for (j in jobs) labels.add(musicLabel(j))
        labels.add("+ Add scheduled music")
        labels.add("■ Stop audio-file music now")
        choose("Scheduled music", labels.toTypedArray()) { i ->
            if (i == jobs.size) {
                addMusic()
            } else if (i == jobs.size + 1) {
                MusicPlayer.stopLocal()
                toast("Stopped")
            } else {
                musicJobMenu(jobs[i])
            }
        }
    }

    private fun pickTime(initMin: Int, title: String = "Play at", onDone: (Int, Int) -> Unit) {
        val d = TimePickerDialog(this, { _, h, m -> onDone(h, m) }, initMin / 60, initMin % 60, false)
        d.setTitle(title)
        d.show()
    }

    private fun pickDays(initial: Int, onDone: (Int) -> Unit) {
        val names = arrayOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
        val checked = BooleanArray(7) { ((initial shr it) and 1) == 1 }
        AlertDialog.Builder(this).setTitle("Days").setMultiChoiceItems(names, checked) { _, i, c -> checked[i] = c }
            .setPositiveButton("OK") { _, _ ->
                var m = 0
                for (i in 0..6) if (checked[i]) m = m or (1 shl i)
                if (m == 0) {
                    toast("Pick at least one day")
                    pickDays(initial, onDone)
                } else {
                    onDone(m)
                }
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun addMusic() {
        choose("What should play?", arrayOf("Audio file on this phone (plays even when locked)", "YouTube Music link")) { k ->
            if (k == 0) pickAudioFile() else addLinkMusic()
        }
    }

    private fun pickAudioFile() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
        i.addCategory(Intent.CATEGORY_OPENABLE)
        i.type = "audio/*"
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        startActivityForResult(i, 77)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 77 || resultCode != RESULT_OK || data == null) return
        val uri = data.data ?: return
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: Exception) {
        }
        var name = "Audio file"
        try {
            contentResolver.query(uri, null, null, null, null)?.use { cur ->
                val idx = cur.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cur.moveToFirst()) name = cur.getString(idx)
            }
        } catch (e: Exception) {
        }
        val text = uri.toString() + "||" + name
        pickTime(6 * 60) { h, m ->
            pickDays(127) { days ->
                choose("Stop after", arrayOf("15 minutes", "30 minutes", "1 hour", "Play the whole file")) { k ->
                    val dur = intArrayOf(15, 30, 60, 0)[k]
                    Store.saveMusic(this, MusicJob(UUID.randomUUID().toString(), 3, text, h, m, days, dur, true, ""))
                    toast("Saved")
                }
            }
        }
    }

    private fun addLinkMusic() {
        val app = 1 // YouTube Music
        val et = EditText(this)
        et.hint = "Paste the song link (or type the name)"
        AlertDialog.Builder(this).setTitle("YouTube Music song").setView(et)
            .setPositiveButton("Next") { _, _ ->
                val text = et.text.toString().trim()
                if (text.isEmpty()) {
                    toast("Paste a link or type a song name")
                } else {
                    pickTime(18 * 60) { h, m ->
                        pickDays(127) { days ->
                            choose("Stop after", arrayOf("15 minutes", "30 minutes", "1 hour", "I'll stop it myself")) { k ->
                                val dur = intArrayOf(15, 30, 60, 0)[k]
                                Store.saveMusic(this, MusicJob(UUID.randomUUID().toString(), app, text, h, m, days, dur, true, ""))
                                toast("Saved")
                            }
                        }
                    }
                }
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun musicJobMenu(orig: MusicJob) {
        val j = orig.copy()
        choose(musicApps[j.app] + " · " + songName(j).take(30), arrayOf("Play now (test)", "Change song", "Change time", if (j.on) "Turn off" else "Turn on", "Delete")) { i ->
            when (i) {
                0 -> toast(if (MusicPlayer.fire(this, j)) "Starting…" else "Couldn't start (app blocked or not installed)")
                1 -> {
                    if (j.app == 3) {
                        toast("To use another file, delete this one and add again")
                        return@choose
                    }
                    val et = EditText(this)
                    et.setText(j.text)
                    AlertDialog.Builder(this).setTitle("Change song").setView(et)
                        .setPositiveButton("Save") { _, _ ->
                            val t = et.text.toString().trim()
                            if (t.isNotEmpty()) {
                                j.text = t
                                j.lastDay = ""
                                Store.saveMusic(this, j)
                                toast("Song changed")
                            }
                        }
                        .setNegativeButton("Cancel", null).show()
                }
                2 -> pickTime(j.hour * 60 + j.min) { h, m ->
                    j.hour = h
                    j.min = m
                    j.lastDay = ""
                    Store.saveMusic(this, j)
                    toast("Time changed")
                }
                3 -> {
                    j.on = !j.on
                    Store.saveMusic(this, j)
                }
                4 -> Store.deleteMusic(this, j.id)
                else -> {}
            }
        }
    }

    private fun limitHours() {
        if (Store.strict(this)) {
            toast("Strict mode: limit hours can't be changed")
            return
        }
        pickTime(Store.limitStartMin(), "Limits start at") { h1, m1 ->
            pickTime(Store.limitEndMin(), "Limits end at") { h2, m2 ->
                Store.setLimitHours(this, h1 * 60 + m1, h2 * 60 + m2)
                toast("Limits apply " + Store.hm(h1 * 60 + m1) + " – " + Store.hm(h2 * 60 + m2) + ". No limits outside these hours.")
            }
        }
    }

    private fun blockStatus() {
        val svc = BlockerService.instance
        val sb = StringBuilder()
        sb.append("Blocking service: ").append(if (svc != null) "running" else "NOT running. Turn it on in Accessibility.").append("\n")
        sb.append("Limit hours: ").append(Store.hm(Store.limitStartMin())).append(" – ").append(Store.hm(Store.limitEndMin())).append(if (Store.limitsActive()) " (active now)" else " (paused now)").append("\n")
        sb.append("Usage access: ").append(if (UsageTracker.hasAccess(this)) "ON" else "OFF").append("\n")
        sb.append("Foreground app: ").append(if (svc != null) (svc.foregroundNow() ?: "unknown") else "-").append("\n\n")
        val names = HashMap<String, String>()
        for (a in apps) names[a.pkg] = a.label
        val rs = Store.limitedRules()
        if (rs.isEmpty()) {
            sb.append("No per-app limits set.")
        } else {
            for (r in rs) sb.append(names[r.first] ?: r.first).append(": ").append(r.third / 60000L).append(" of ").append(r.second).append(" min used\n")
        }
        sb.append("\n\nRecent:\n").append(DebugLog.last(14))
        AlertDialog.Builder(this).setTitle("Blocking status").setMessage(sb.toString()).setPositiveButton("OK", null).show()
    }

    // ---------------- settings ----------------
    private fun showSettings() {
        val pm = packageManager
        val home = ComponentName(this, HomeActivity::class.java)
        val homeOn = pm.getComponentEnabledSetting(home) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        val strict = Store.strict(this)
        val dpm = getSystemService(DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val admin = ComponentName(this, AdminReceiver::class.java)
        val adminOn = dpm.isAdminActive(admin)
        val items = arrayOf(
            "Strict mode: " + (if (strict) "ON (tap for emergency unlock)" else "OFF"),
            "Change PIN",
            "Home screen mode: " + (if (homeOn) "ON" else "OFF"),
            "Open Accessibility settings",
            "Uninstall protection: " + (if (adminOn) "ON" else "OFF"),
            "Protect: block Settings & Play Store",
            "Stop music of blocked apps: " + (if (Silencer.listenerOn(this)) "ON" else "OFF (tap to set up)"),
            "Total screen time: " + totalSummary(),
            "Scheduled music: " + Store.musicJobs().size + " set",
            "Check blocking status",
            "Usage access (accurate limits): " + (if (UsageTracker.hasAccess(this)) "ON" else "OFF (tap to turn on)"),
            "Limit hours: " + Store.hm(Store.limitStartMin()) + " – " + Store.hm(Store.limitEndMin()),
            "Shorts & Reels: block or limit",
            "Open the AI assistant"
        )
        choose("Settings", items) { i ->
            when (i) {
                0 -> {
                    if (!strict) {
                        Store.setStrict(this, true)
                        toast("Strict mode ON")
                    } else {
                        val now = System.currentTimeMillis()
                        val at = Store.emergencyAt(this)
                        if (at == 0L || now > at + 3600000L) {
                            Store.setEmergencyAt(this, now + 600000L)
                            toast("Emergency unlock started. Come back in 10 minutes and tap again.")
                        } else if (now < at) {
                            toast("Wait " + ((at - now) / 60000L + 1) + " more minute(s)")
                        } else {
                            Store.setStrict(this, false)
                            Store.setEmergencyAt(this, 0L)
                            toast("Strict mode OFF")
                        }
                    }
                }
                1 -> changePin()
                2 -> {
                    pm.setComponentEnabledSetting(
                        home,
                        if (homeOn) PackageManager.COMPONENT_ENABLED_STATE_DISABLED else PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                        PackageManager.DONT_KILL_APP
                    )
                    if (!homeOn) {
                        toast("Choose Focus Lock as your Home app")
                        startActivity(Intent(Settings.ACTION_HOME_SETTINGS))
                    }
                }
                3 -> startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                4 -> {
                    if (adminOn) {
                        if (Store.strict(this)) {
                            toast("Strict mode is on. Use the emergency unlock first.")
                        } else {
                            dpm.removeActiveAdmin(admin)
                            toast("Uninstall protection OFF")
                        }
                    } else {
                        val ai = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                        ai.putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin)
                        ai.putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, "Stops Focus Lock from being uninstalled without your PIN.")
                        startActivity(ai)
                    }
                }
                5 -> {
                    var n = 0
                    for (a in apps) {
                        if (a.pkg == "com.android.settings" || a.pkg == "com.android.vending" || a.label == "Settings") {
                            Store.edit(a.pkg) { it.blockedUntil = Long.MAX_VALUE / 2 }
                            n++
                        }
                    }
                    fill()
                    toast("Blocked $n protected app(s) until you unblock them")
                }
                6 -> {
                    if (Silencer.listenerOn(this)) {
                        toast("Already ON")
                    } else {
                        toast("Turn on Focus Lock in Notification access")
                        startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    }
                }
                7 -> totalMenu()
                8 -> musicMenu()
                9 -> blockStatus()
                10 -> startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                11 -> limitHours()
                12 -> startActivity(Intent(this, ShortsActivity::class.java))
                13 -> startActivity(Intent(this, AssistantActivity::class.java))
                else -> {}
            }
        }
    }

    private fun changePin() {
        val l = LinearLayout(this)
        l.orientation = LinearLayout.VERTICAL
        l.setPadding(dp(20), dp(8), dp(20), 0)
        val a = pinField("New PIN")
        val b = pinField("Confirm PIN")
        l.addView(a)
        l.addView(b)
        AlertDialog.Builder(this).setTitle("Change PIN").setView(l)
            .setPositiveButton("Save") { _, _ ->
                val x = a.text.toString()
                if (x.length < 4 || !x.all { it.isDigit() }) {
                    toast("Use 4 to 8 digits")
                } else if (x != b.text.toString()) {
                    toast("PINs don't match")
                } else {
                    Store.setPin(this, x)
                    toast("PIN changed")
                }
            }
            .setNegativeButton("Cancel", null).show()
    }
}
