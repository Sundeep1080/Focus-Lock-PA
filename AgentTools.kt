package com.focuslock.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class Contact(val name: String, val number: String)

/** Everything the assistant can do. Each function runs on the phone; the AI only chooses which one. */
object AgentTools {
    private val zone: ZoneId get() = ZoneId.systemDefault()
    private val fmtDT = DateTimeFormatter.ofPattern("EEE d MMM, h:mm a", Locale.ENGLISH)

    // ---------------------------------------------------------------- declarations for the AI
    fun str(d: String) = JSONObject().put("type", "string").put("description", d)
    fun num(d: String) = JSONObject().put("type", "number").put("description", d)
    fun bool(d: String) = JSONObject().put("type", "boolean").put("description", d)

    fun fn(name: String, desc: String, props: JSONObject = JSONObject(), req: List<String> = emptyList()): JSONObject {
        val o = JSONObject().put("name", name).put("description", desc)
        if (props.length() > 0) {
            val params = JSONObject().put("type", "object").put("properties", props)
            if (req.isNotEmpty()) params.put("required", JSONArray(req))
            o.put("parameters", params)
        }
        return o
    }

    private fun core(): JSONArray {
        val a = JSONArray()
        a.put(fn("set_reminder", "Set a reminder that pops up as a notification. Use repeat for repeating ones.",
            JSONObject().put("text", str("What to remind about"))
                .put("datetime", str("When, local time YYYY-MM-DDTHH:MM"))
                .put("repeat", str("Optional. 1d daily, 2d every alternate day, 3d, 1w weekly, 2w, 1M monthly, 1y yearly. The datetime is the first time.")),
            listOf("text", "datetime")))
        a.put(fn("set_alarm", "Set a ringing alarm on the phone. For repeating alarms give days or repeat.",
            JSONObject().put("datetime", str("When, local time YYYY-MM-DDTHH:MM (for weekday alarms only the time matters)"))
                .put("label", str("Short label such as Wake up"))
                .put("days", str("Optional. daily, weekdays, weekends, or day names like mon,wed,fri"))
                .put("repeat", str("Optional gap repeat such as 2d for every alternate day, 1M monthly")),
            listOf("datetime")))
        a.put(fn("set_timer", "Start a countdown timer that rings.",
            JSONObject().put("minutes", num("Length in minutes")).put("label", str("Optional label")),
            listOf("minutes")))
        a.put(fn("add_todo", "Add an item to the to-do list. If it has a due time the user is reminded then.",
            JSONObject().put("text", str("The task"))
                .put("due", str("Optional deadline, local time YYYY-MM-DDTHH:MM"))
                .put("alarm_too", bool("True only if the user asked for an alarm for it")),
            listOf("text")))
        a.put(fn("list_items", "Show the user's reminders, alarms or to-do list.",
            JSONObject().put("kind", str("reminders, alarms or todos")), listOf("kind")))
        a.put(fn("cancel_item", "Delete a reminder or alarm, or finish (tick off) a to-do task.",
            JSONObject().put("kind", str("reminders, alarms or todos"))
                .put("which", str("The number from the list, or a word from its text")),
            listOf("kind", "which")))
        a.put(fn("log_expense", "Record money the user spent (or received).",
            JSONObject().put("amount", num("Amount in rupees"))
                .put("category", str("One of Food, Groceries, Travel, Bills, Shopping, Health, Entertainment, Education, Other"))
                .put("note", str("What it was for"))
                .put("type", str("expense or income, expense if not said")),
            listOf("amount", "category")))
        a.put(fn("expense_summary", "Show how much the user spent.",
            JSONObject().put("period", str("today, yesterday, week, month, last_month or all"))
                .put("category", str("Optional category filter")),
            listOf("period")))
        a.put(fn("undo_expense", "Delete the last recorded expense."))
        a.put(fn("set_budget", "Set the monthly spending budget.",
            JSONObject().put("amount", num("Monthly budget in rupees")), listOf("amount")))
        a.put(fn("call", "Phone a person by name from the phone's contacts, or a number.",
            JSONObject().put("who", str("Name as spoken, or digits of a phone number")), listOf("who")))
        a.put(fn("send_whatsapp", "Open a WhatsApp chat with a person with the message typed in, ready to send.",
            JSONObject().put("who", str("Name as spoken, or digits"))
                .put("message", str("The message text, in the user's own words and language; empty if not given")),
            listOf("who")))
        a.put(fn("directions", "Open Google Maps with directions. Also use for 'I want to go to X' and cab or auto requests.",
            JSONObject().put("destination", str("Place name as spoken"))
                .put("origin", str("Optional start; leave empty for the current location"))
                .put("mode", str("driving, walking, transit or bicycling")),
            listOf("destination")))
        a.put(fn("open_app", "Open an installed app on the phone.",
            JSONObject().put("name", str("App name")), listOf("name")))
        a.put(fn("scan_qr_pay", "Open the QR scanner to pay a shop or person through UPI."))
        return a
    }

    /** Only the function groups that look relevant to the message are sent to the AI, which keeps each call cheap. */
    fun declarations(user: String = ""): JSONArray {
        val a = core()
        val extra = AgentTools2.declarations(AgentTools2.groupsFor(user))
        for (i in 0 until extra.length()) a.put(extra.get(i))
        return a
    }

    // ---------------------------------------------------------------- helpers
    fun s(a: JSONObject, k: String): String {
        val v = a.optString(k, "").trim()
        return if (v == "null") "" else v
    }

    fun fmt(ms: Long): String = Instant.ofEpochMilli(ms).atZone(zone).format(fmtDT)

    fun parseTime(sv: String?): Long? {
        if (sv.isNullOrBlank()) return null
        val t = sv.trim()
        return try {
            val ldt = if (t.length == 10) LocalDate.parse(t).atTime(9, 0) else LocalDateTime.parse(t.replace(' ', 'T').take(16))
            ldt.atZone(zone).toInstant().toEpochMilli()
        } catch (e: Exception) {
            null
        }
    }

    private fun repLabel(r: String): String {
        val m = Regex("^(\\d+)([dwMy])$").find(r) ?: return ""
        val n = m.groupValues[1].toInt()
        if (n == 1) return when (m.groupValues[2]) { "d" -> "daily"; "w" -> "weekly"; "M" -> "monthly"; else -> "yearly" }
        val u = when (m.groupValues[2]) { "d" -> "days"; "w" -> "weeks"; "M" -> "months"; else -> "years" }
        return "every $n $u"
    }

    fun parseDays(sv: String): String {
        val t = sv.lowercase().trim()
        if (t.isEmpty()) return ""
        if (t == "daily" || t == "everyday" || t == "every day") return "1,2,3,4,5,6,7"
        if (t == "weekdays" || t == "weekday") return "2,3,4,5,6"
        if (t == "weekends" || t == "weekend") return "1,7"
        val map = mapOf("sun" to 1, "mon" to 2, "tue" to 3, "wed" to 4, "thu" to 5, "fri" to 6, "sat" to 7)
        val out = t.split(Regex("[,\\s]+")).mapNotNull { if (it.length >= 3) map[it.take(3)] else null }.toSortedSet()
        return out.joinToString(",")
    }

    fun dayDesc(d: String): String {
        if (d == "1,2,3,4,5,6,7") return "every day"
        if (d == "2,3,4,5,6") return "every weekday"
        if (d == "1,7") return "every weekend"
        val names = arrayOf("", "Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
        return "every " + d.split(",").mapNotNull { it.toIntOrNull() }.joinToString(", ") { names[it] }
    }

    fun rs(v: Double): String = "₹" + String.format(Locale.US, "%,.0f", v)

    // ---------------------------------------------------------------- dispatcher
    fun run(c: Context, ui: UiBridge, name: String, a: JSONObject): Reply {
        return when (name) {
            "set_reminder" -> setReminder(c, a)
            "set_alarm" -> setAlarm(c, a)
            "set_timer" -> setTimer(c, a)
            "add_todo" -> addTodo(c, a)
            "list_items" -> listItems(c, s(a, "kind"))
            "cancel_item" -> cancelItem(c, s(a, "kind"), s(a, "which"))
            "log_expense" -> logExpense(c, a)
            "expense_summary" -> expenseSummary(c, s(a, "period").ifEmpty { "month" }, s(a, "category"))
            "undo_expense" -> undoExpense(c)
            "set_budget" -> setBudget(c, a.optDouble("amount", 0.0))
            "call" -> call(c, ui, s(a, "who"))
            "send_whatsapp" -> whatsapp(c, ui, s(a, "who"), s(a, "message"))
            "directions" -> directions(c, ui, s(a, "destination"), s(a, "origin"), s(a, "mode"))
            "open_app" -> openApp(c, ui, s(a, "name"))
            "scan_qr_pay" -> if (ui.interactive) QrPay.start(c, ui) else Reply("Scan QR codes from the phone app.")
            else -> AgentTools2.run(c, ui, name, a)
        }
    }

    // ---------------------------------------------------------------- reminders, alarms, timers, tasks
    private fun setReminder(c: Context, a: JSONObject): Reply {
        val text = s(a, "text")
        val at = parseTime(s(a, "datetime"))
        if (text.isEmpty() || at == null) return Reply("I need what to remind you about and when. Try: remind me to call Rahul tomorrow at 5 PM.")
        if (at <= System.currentTimeMillis()) return Reply("That time has already passed.")
        val rep = s(a, "repeat")
        if (rep.isNotEmpty() && !Regex("^\\d+[dwMy]$").matches(rep)) return Reply("I didn't understand how often that repeats.")
        val db = AgentDb.get(c)
        val id = db.addItem("reminder", text, at, rep)
        db.item(id)?.let { Timekeeper.schedule(c, it) }
        val extra = if (rep.isNotEmpty()) "\nRepeats " + repLabel(rep) else ""
        return Reply("⏰ Reminder set\n$text\n" + fmt(at) + extra, listOf(Btn("Undo") { Timekeeper.remove(c, id) }))
    }

    private fun setAlarm(c: Context, a: JSONObject): Reply {
        val at = parseTime(s(a, "datetime")) ?: return Reply("What time should I set the alarm for?")
        val label = s(a, "label").ifEmpty { "Alarm" }
        val days = parseDays(s(a, "days"))
        val rep = s(a, "repeat")
        if (rep.isNotEmpty() && !Regex("^\\d+[dwMy]$").matches(rep)) return Reply("I didn't understand how often that repeats.")
        val db = AgentDb.get(c)
        val id: Long
        var first = at
        if (days.isNotEmpty()) {
            id = db.addItem("alarm", label, at, "", days)
            val x = db.item(id)!!
            first = Timekeeper.next(x, System.currentTimeMillis())
            if (first <= 0L) {
                db.delete(id)
                return Reply("I couldn't work out the next time for that alarm.")
            }
            x.fireAt = first
            db.update(x)
            Timekeeper.schedule(c, x)
        } else {
            if (at <= System.currentTimeMillis()) return Reply("That time has already passed.")
            id = db.addItem("alarm", label, at, rep)
            db.item(id)?.let { Timekeeper.schedule(c, it) }
        }
        val extra = if (days.isNotEmpty()) "\nRepeats " + dayDesc(days) else if (rep.isNotEmpty()) "\nRepeats " + repLabel(rep) else ""
        return Reply("⏰ Alarm set\n$label\n" + fmt(first) + extra, listOf(Btn("Undo") { Timekeeper.remove(c, id) }))
    }

    private fun setTimer(c: Context, a: JSONObject): Reply {
        val mins = a.optDouble("minutes", 0.0)
        if (mins <= 0.0) return Reply("How many minutes?")
        val at = System.currentTimeMillis() + (mins * 60000).toLong()
        val label = s(a, "label")
        val db = AgentDb.get(c)
        val id = db.addItem("alarm", if (label.isEmpty()) "Timer" else "Timer: $label", at)
        db.item(id)?.let { Timekeeper.schedule(c, it) }
        return Reply("⏲ Timer set for " + (if (mins % 1.0 == 0.0) mins.toInt().toString() else mins.toString()) + " min (rings at " + Timekeeper.hm(at) + ")",
            listOf(Btn("Cancel") { Timekeeper.remove(c, id) }))
    }

    private fun addTodo(c: Context, a: JSONObject): Reply {
        val text = s(a, "text")
        if (text.isEmpty()) return Reply("What should I add?")
        val due = parseTime(s(a, "due")) ?: 0L
        if (due != 0L && due <= System.currentTimeMillis()) return Reply("That due time has already passed.")
        val db = AgentDb.get(c)
        val id = db.addItem("todo", text, due)
        if (due > 0L) db.item(id)?.let { Timekeeper.schedule(c, it) }
        var note = if (due > 0L) "\n🔔 I'll remind you at " + fmt(due) else "\nNo deadline, so it will show in your morning summary."
        if (a.optBoolean("alarm_too", false) && due > 0L) {
            val aid = db.addItem("alarm", text, due, "", "", "todo:$id")
            db.item(aid)?.let { Timekeeper.schedule(c, it) }
            note += "\n⏰ An alarm will ring then."
        }
        return Reply("📋 Added to your to-do list\n$text$note", listOf(Btn("Undo") { Timekeeper.completeTodo(c, id) }))
    }

    private fun dbKind(k: String): String {
        val t = k.lowercase()
        return if (t.startsWith("alarm")) "alarm" else if (t.startsWith("todo") || t.startsWith("task") || t.startsWith("to-do")) "todo" else "reminder"
    }

    private fun line(x: Item): String {
        return when (x.kind) {
            "todo" -> x.text + (if (x.anchor > 0L) " (due " + fmt(x.anchor) + (if (x.anchor < System.currentTimeMillis()) ", overdue" else "") + ")" else "")
            else -> fmt(x.fireAt) + " – " + x.text + (if (x.rep.isNotEmpty()) " (" + repLabel(x.rep) + ")" else if (x.days.isNotEmpty()) " (" + dayDesc(x.days) + ")" else "")
        }
    }

    private fun listItems(c: Context, kind: String): Reply {
        val k = dbKind(kind)
        val list = AgentDb.get(c).items(k)
        val title = when (k) { "alarm" -> "⏰ Your alarms"; "todo" -> "📋 Your to-do list"; else -> "⏰ Your reminders" }
        if (list.isEmpty()) return Reply(if (k == "todo") "Your to-do list is empty 🎉" else "You have no " + (if (k == "alarm") "alarms" else "reminders") + " set.")
        val sb = StringBuilder(title).append(":\n")
        val btns = ArrayList<Btn>()
        for ((i, x) in list.withIndex()) {
            sb.append(i + 1).append(". ").append(line(x)).append("\n")
            if (i < 6) btns.add(Btn((if (k == "todo") "✓ " else "✖ ") + (i + 1)) { removeItem(c, x) })
        }
        return Reply(sb.toString().trim(), btns)
    }

    private fun removeItem(c: Context, x: Item) {
        if (x.kind == "todo") Timekeeper.completeTodo(c, x.id) else Timekeeper.remove(c, x.id)
    }

    private fun cancelItem(c: Context, kind: String, which: String): Reply {
        val k = dbKind(kind)
        val list = AgentDb.get(c).items(k)
        if (list.isEmpty()) return Reply("There is nothing in that list.")
        val hits: List<Item> = if (which.all { it.isDigit() } && which.isNotEmpty()) {
            val n = which.toInt()
            if (n in 1..list.size) listOf(list[n - 1]) else emptyList()
        } else {
            list.filter { it.text.lowercase().contains(which.lowercase()) }
        }
        if (hits.isEmpty()) return Reply("I couldn't find \"$which\" in that list.")
        if (hits.size == 1) {
            removeItem(c, hits[0])
            return Reply((if (k == "todo") "✅ Done: " else "Removed: ") + hits[0].text)
        }
        return Reply("Which one?", hits.take(6).map { x -> Btn(x.text.take(24)) { removeItem(c, x) } })
    }

    // ---------------------------------------------------------------- expenses
    private fun monthStart(): Long = LocalDate.now(zone).withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli()

    private fun logExpense(c: Context, a: JSONObject): Reply {
        val amt = a.optDouble("amount", 0.0)
        if (amt <= 0.0) return Reply("How much was it?")
        val cat = s(a, "category").ifEmpty { "Other" }.replaceFirstChar { it.uppercase() }
        val note = s(a, "note")
        val type = if (s(a, "type").lowercase() == "income") "income" else "expense"
        val db = AgentDb.get(c)
        val id = db.addExpense(System.currentTimeMillis(), amt, cat, note, type)
        var text = (if (type == "income") "💰 " else "💸 ") + rs(amt) + " · " + cat + (if (note.isNotEmpty()) " · $note" else "")
        val spent = db.expensesBetween(monthStart(), Long.MAX_VALUE).filter { it.type == "expense" }.sumOf { it.amount }
        text += "\nThis month: " + rs(spent) + " spent"
        val b = AgentPrefs.budget(c)
        if (type == "expense" && b > 0.0) {
            if (spent >= b) text += "\n⚠️ You are over your " + rs(b) + " budget."
            else if (spent >= 0.8 * b) text += "\n⚠️ " + (spent / b * 100).toInt() + "% of your " + rs(b) + " budget used."
        }
        return Reply(text, listOf(Btn("Undo") { db.deleteExpense(id) }))
    }

    private fun expenseSummary(c: Context, period: String, category: String): Reply {
        val today = LocalDate.now(zone)
        fun ms(d: LocalDate): Long = d.atStartOfDay(zone).toInstant().toEpochMilli()
        val from: Long
        var to = Long.MAX_VALUE
        val title: String
        when (period.lowercase()) {
            "today" -> { from = ms(today); title = "today" }
            "yesterday" -> { from = ms(today.minusDays(1)); to = ms(today); title = "yesterday" }
            "week" -> { from = ms(today.minusDays((today.dayOfWeek.value - 1).toLong())); title = "this week" }
            "last_month" -> { from = ms(today.withDayOfMonth(1).minusMonths(1)); to = ms(today.withDayOfMonth(1)); title = "last month" }
            "all" -> { from = 0L; title = "in total" }
            else -> { from = ms(today.withDayOfMonth(1)); title = "this month" }
        }
        var list = AgentDb.get(c).expensesBetween(from, to)
        if (category.isNotEmpty()) list = list.filter { it.category.equals(category, true) }
        val spent = list.filter { it.type == "expense" }
        val income = list.filter { it.type == "income" }.sumOf { it.amount }
        if (spent.isEmpty() && income == 0.0) return Reply("No expenses recorded $title.")
        val total = spent.sumOf { it.amount }
        val sb = StringBuilder("💸 Spent " + rs(total) + " " + title)
        if (income > 0.0) sb.append("\nReceived ").append(rs(income))
        val byCat = spent.groupBy { it.category }.map { Pair(it.key, it.value.sumOf { e -> e.amount }) }.sortedByDescending { it.second }
        if (byCat.size > 1 || category.isEmpty()) {
            for (p in byCat.take(6)) sb.append("\n• ").append(p.first).append(" ").append(rs(p.second))
        }
        val b = AgentPrefs.budget(c)
        if (b > 0.0 && title == "this month") sb.append("\nBudget: ").append(rs(b)).append(" (").append((total / b * 100).toInt()).append("% used)")
        return Reply(sb.toString())
    }

    private fun undoExpense(c: Context): Reply {
        val db = AgentDb.get(c)
        val e = db.lastExpense() ?: return Reply("There is no expense to undo.")
        db.deleteExpense(e.id)
        return Reply("Removed " + rs(e.amount) + " · " + e.category + (if (e.note.isNotEmpty()) " · " + e.note else ""))
    }

    private fun setBudget(c: Context, amount: Double): Reply {
        if (amount <= 0.0) return Reply("What monthly budget should I set?")
        AgentPrefs.put(c, "budget", amount.toString())
        return Reply("Monthly budget set to " + rs(amount) + ". I'll warn you at 80%.")
    }

    // ---------------------------------------------------------------- contacts, calls, WhatsApp
    private fun fold(w: String): String =
        w.lowercase().filter { it.isLetter() }.replace(Regex("[aeiouy]+"), "a").replace(Regex("(.)\\1+"), "$1")

    fun findContacts(c: Context, q: String): List<Contact> {
        val out = ArrayList<Contact>()
        val qw = q.split(Regex("\\s+")).map { fold(it) }.filter { it.isNotEmpty() }
        if (qw.isEmpty()) return out
        val cur = c.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER),
            null, null, null
        ) ?: return out
        try {
            while (cur.moveToNext()) {
                val name = cur.getString(0) ?: continue
                val num = cur.getString(1) ?: continue
                val nw = name.split(Regex("\\s+")).map { fold(it) }
                if (qw.all { w -> nw.any { it == w || it.startsWith(w) } }) out.add(Contact(name, num))
            }
        } finally {
            cur.close()
        }
        val seen = HashSet<String>()
        return out.filter { seen.add(it.number.filter { ch -> ch.isDigit() }.takeLast(10)) }
    }

    private fun looksLikeNumber(w: String): Boolean = w.none { it.isLetter() } && w.count { it.isDigit() } >= 7

    private fun dial(c: Context, ui: UiBridge, number: String) {
        val n = number.filter { it.isDigit() || it == '+' }
        if (!ui.interactive) {
            ui.bot(Reply("📞 Tap to call: $n"))
            return
        }
        val call = Intent(Intent.ACTION_CALL, Uri.fromParts("tel", n, null))
        val dialer = Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", n, null))
        if (c.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) {
            ui.go(call)
        } else {
            ui.ensurePerm(Manifest.permission.CALL_PHONE, { ui.go(call) }, { ui.go(dialer) })
        }
    }

    private fun call(c: Context, ui: UiBridge, who: String): Reply {
        if (who.isEmpty()) return Reply("Who should I call?")
        if (looksLikeNumber(who)) {
            if (!ui.interactive) return Reply("📞 Tap to call: " + who.filter { it.isDigit() || it == '+' })
            dial(c, ui, who)
            return Reply("📞 Calling $who…")
        }
        if (c.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            ui.ensurePerm(Manifest.permission.READ_CONTACTS,
                { ui.bot(call(c, ui, who)) },
                { ui.bot(Reply("I need contact access to find $who. You can also say the number.")) })
            return Reply("")
        }
        val m = findContacts(c, who)
        if (m.isEmpty()) return Reply("I couldn't find \"$who\" in your contacts. Say the number and I'll call it.")
        if (m.size == 1) {
            if (!ui.interactive) return Reply("📞 " + m[0].name + ": " + m[0].number.filter { it.isDigit() || it == '+' } + " (tap to call)")
            dial(c, ui, m[0].number)
            return Reply("📞 Calling " + m[0].name + " (" + m[0].number + ")…")
        }
        return Reply("Which " + who + " do you mean?", m.take(8).map { k ->
            Btn(k.name + " · " + k.number.takeLast(4)) {
                ui.bot(Reply("📞 Calling " + k.name + "…"))
                dial(c, ui, k.number)
            }
        })
    }

    private fun waNumber(n: String): String {
        val d = n.filter { it.isDigit() }
        return if (n.trim().startsWith("+")) d else if (d.length == 10) "91$d" else if (d.length == 11 && d.startsWith("0")) "91" + d.drop(1) else d
    }

    private fun openWhatsApp(c: Context, ui: UiBridge, number: String, message: String) {
        val url = "https://wa.me/" + waNumber(number) + (if (message.isNotEmpty()) "?text=" + Uri.encode(message) else "")
        if (!ui.interactive) {
            ui.bot(Reply("💬 Tap to open WhatsApp:\n$url"))
            return
        }
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        for (p in listOf("com.whatsapp", "com.whatsapp.w4b")) {
            if (c.packageManager.getLaunchIntentForPackage(p) != null) {
                i.setPackage(p)
                break
            }
        }
        ui.go(i)
    }

    private fun whatsapp(c: Context, ui: UiBridge, who: String, message: String): Reply {
        if (who.isEmpty()) return Reply("Who should I message?")
        val tail = if (message.isEmpty()) "" else "\n\"$message\"\nPress send in WhatsApp."
        if (looksLikeNumber(who)) {
            openWhatsApp(c, ui, who, message)
            return if (ui.interactive) Reply("💬 Opening WhatsApp for $who…$tail") else Reply("")
        }
        if (c.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            ui.ensurePerm(Manifest.permission.READ_CONTACTS,
                { ui.bot(whatsapp(c, ui, who, message)) },
                { ui.bot(Reply("I need contact access to find $who. You can also say the number.")) })
            return Reply("")
        }
        val m = findContacts(c, who)
        if (m.isEmpty()) return Reply("I couldn't find \"$who\" in your contacts. Say the number and I'll open WhatsApp for it.")
        if (m.size == 1) {
            openWhatsApp(c, ui, m[0].number, message)
            return if (ui.interactive) Reply("💬 Opening WhatsApp for " + m[0].name + "…$tail") else Reply("")
        }
        return Reply("Which " + who + " do you mean?", m.take(8).map { k ->
            Btn(k.name + " · " + k.number.takeLast(4)) {
                ui.bot(Reply("💬 Opening WhatsApp for " + k.name + "…$tail"))
                openWhatsApp(c, ui, k.number, message)
            }
        })
    }

    // ---------------------------------------------------------------- maps and apps
    private fun directions(c: Context, ui: UiBridge, dest: String, origin: String, mode: String): Reply {
        if (dest.isEmpty()) return Reply("Where do you want to go?")
        val m = when (mode.lowercase()) {
            "walking", "walk" -> "walking"
            "transit", "bus", "metro", "train" -> "transit"
            "bicycling", "cycling", "bike" -> "bicycling"
            else -> "driving"
        }
        var url = "https://www.google.com/maps/dir/?api=1&destination=" + Uri.encode(dest) + "&travelmode=" + m
        if (origin.isNotEmpty() && origin.lowercase() !in listOf("me", "my location", "current location", "here", "my place")) {
            url += "&origin=" + Uri.encode(origin)
        }
        if (!ui.interactive) return Reply("🗺 Directions to $dest:\n$url")
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        if (c.packageManager.getLaunchIntentForPackage("com.google.android.apps.maps") != null) i.setPackage("com.google.android.apps.maps")
        ui.go(i)
        return Reply("🗺 Opening directions to $dest…")
    }

    private fun openApp(c: Context, ui: UiBridge, name: String): Reply {
        if (name.isEmpty()) return Reply("Which app?")
        if (!ui.interactive) return Reply("I can't open apps from Telegram. Do that on the phone.")
        val q = name.lowercase().trim()
        val apps = c.loadApps()
        var hits = apps.filter { it.label.lowercase() == q }
        if (hits.isEmpty()) hits = apps.filter { it.label.lowercase().contains(q) }
        if (hits.isEmpty()) return Reply("I couldn't find an app called \"$name\".")
        if (hits.size > 1) return Reply("Which one?", hits.take(8).map { h -> Btn(h.label) { launch(c, ui, h) } })
        return launch(c, ui, hits[0])
    }

    private fun launch(c: Context, ui: UiBridge, app: AppItem): Reply {
        if (Store.isLocked(app.pkg)) return Reply("🔒 " + app.label + " is locked right now.")
        val i = c.packageManager.getLaunchIntentForPackage(app.pkg) ?: return Reply("I couldn't open " + app.label + ".")
        ui.go(i)
        return Reply("Opening " + app.label + "…")
    }
}
