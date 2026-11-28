package com.focuslock.app

import org.json.JSONObject
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Common phrases handled on the phone without calling the AI: instant, free and works offline.
 * Anything not matched here goes to the AI.
 */
object AgentRules {
    private val iso = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")
    private val I = RegexOption.IGNORE_CASE

    private val cats = listOf(
        "Groceries" to listOf("grocery", "groceries", "kirana", "vegetables", "veggies", "fruits", "milk", "rice", "dal", "atta", "oil", "eggs"),
        "Food" to listOf("lunch", "dinner", "breakfast", "tea", "chai", "coffee", "snack", "snacks", "food", "biryani", "pizza", "burger", "swiggy", "zomato", "restaurant", "meal", "juice", "dosa", "idli", "ice", "cream"),
        "Travel" to listOf("auto", "cab", "uber", "ola", "rapido", "bus", "metro", "petrol", "diesel", "fuel", "taxi", "train", "flight", "ticket", "toll", "parking"),
        "Bills" to listOf("electricity", "bill", "recharge", "rent", "wifi", "internet", "gas", "water", "dth", "emi", "insurance", "loan"),
        "Shopping" to listOf("clothes", "shirt", "shoes", "amazon", "flipkart", "myntra", "dress", "bag", "gift"),
        "Health" to listOf("medicine", "medicines", "doctor", "hospital", "pharmacy", "tablets", "clinic", "test"),
        "Entertainment" to listOf("movie", "netflix", "game", "show", "concert", "music"),
        "Education" to listOf("fees", "school", "college", "books", "tuition", "course", "class")
    )

    fun guess(note: String): String {
        val words = note.lowercase().split(Regex("[^a-z]+")).filter { it.isNotEmpty() }
        for (p in cats) {
            if (words.any { it in p.second }) return p.first
        }
        return "Other"
    }

    private fun remind(n: String, unit: String, what: String): Pair<String, JSONObject> {
        val mins = n.toLong() * (if (unit.lowercase().startsWith("h")) 60L else 1L)
        val at = LocalDateTime.now().plusMinutes(mins).format(iso)
        return Pair("set_reminder", JSONObject().put("text", what.trim()).put("datetime", at))
    }

    fun match(text: String): Pair<String, JSONObject>? {
        val t = text.trim().trimEnd('.', '!', '?').trim()
        if (t.isEmpty()) return null

        var m = Regex("^(?:please\\s+)?call\\s+(.+)$", I).find(t)
        if (m != null) {
            val who = m.groupValues[1].trim()
            if (!who.lowercase().startsWith("me ") && !who.lowercase().startsWith("it ")) return Pair("call", JSONObject().put("who", who))
        }
        m = Regex("^(?:please\\s+)?(?:open|show|start|launch)\\s+(?:the\\s+)?(?:google\\s+)?maps?\\s+(?:to|for|towards)\\s+(.+)$", I).find(t)
        if (m != null) return Pair("directions", JSONObject().put("destination", m.groupValues[1].trim()))
        m = Regex("^(?:please\\s+)?(?:open|show)\\s+(.+?)\\s+(?:on|in)\\s+(?:the\\s+)?(?:google\\s+)?maps?$", I).find(t)
        if (m != null) return Pair("directions", JSONObject().put("destination", m.groupValues[1].trim()))
        m = Regex("^(?:how (?:do i|can i|to) (?:get|go|reach) (?:to )?|how to reach |way to |route to )(.+)$", I).find(t)
        if (m != null) return Pair("directions", JSONObject().put("destination", m.groupValues[1].trim()))
        m = Regex("^(?:please\\s+)?(?:open|launch)\\s+(.+)$", I).find(t)
        if (m != null) return Pair("open_app", JSONObject().put("name", m.groupValues[1].trim()))

        m = Regex("^(?:i want to go to|take me to|navigate to|directions? to|map to|route to)\\s+(.+)$", I).find(t)
        if (m != null) return Pair("directions", JSONObject().put("destination", m.groupValues[1].trim()))

        m = Regex("^(?:spent|paid|expense|gave)\\s*(?:rs\\.?|inr|₹)?\\s*(\\d+(?:\\.\\d+)?)\\s*(?:rs\\.?|rupees|₹)?\\s*(?:on|for|to|at)?\\s*(.*)$", I).find(t)
        if (m != null) {
            val note = m.groupValues[2].trim()
            val first = note.lowercase().split(" ").firstOrNull() ?: ""
            if (first !in listOf("hour", "hours", "min", "mins", "minutes", "day", "days", "hr", "hrs", "times", "time")) {
                return Pair("log_expense", JSONObject().put("amount", m.groupValues[1].toDouble()).put("category", guess(note)).put("note", note))
            }
        }

        m = Regex("^remind me in (\\d+)\\s*(min|mins|minute|minutes|hour|hours|hr|hrs)\\s*(?:to\\s+)?(.+)$", I).find(t)
        if (m != null) return remind(m.groupValues[1], m.groupValues[2], m.groupValues[3])
        m = Regex("^remind me to (.+?) in (\\d+)\\s*(min|mins|minute|minutes|hour|hours|hr|hrs)$", I).find(t)
        if (m != null) return remind(m.groupValues[2], m.groupValues[3], m.groupValues[1])

        val low = t.lowercase()
        if (Regex("^(?:my |show |list |show my )?reminders$").matches(low)) return Pair("list_items", JSONObject().put("kind", "reminders"))
        if (Regex("^(?:my |show |list |show my )?alarms$").matches(low)) return Pair("list_items", JSONObject().put("kind", "alarms"))
        if (Regex("^(?:my |show |list |show my )?(?:to-?dos?|to-?do list|tasks|todo list)$").matches(low)) return Pair("list_items", JSONObject().put("kind", "todos"))

        m = Regex("^(?:how much (?:did i|have i) spen[dt]|my expenses|expenses|spending|spent)\\s+(today|yesterday|this week|this month|last month)$", I).find(t)
        if (m != null) {
            val p = when (m.groupValues[1].lowercase()) { "this week" -> "week"; "this month" -> "month"; "last month" -> "last_month"; else -> m.groupValues[1].lowercase() }
            return Pair("expense_summary", JSONObject().put("period", p))
        }
        m = Regex("^(?:what'?s |how'?s |show |tell me )?(?:the )?weather(?: in| at| for)?\\s*(.*)$", I).find(t)
        if (m != null) return Pair("weather", JSONObject().put("place", m.groupValues[1].trim()))
        m = Regex("^play\\s+(.+)$", I).find(t)
        if (m != null) return Pair("play_music", JSONObject().put("query", m.groupValues[1].trim()))
        if (low == "stop music" || low == "stop the music" || low == "pause music" || low == "stop") return Pair("stop_music", JSONObject())
        if (low == "battery" || low == "battery level" || low == "how much battery") return Pair("battery", JSONObject())
        if (low == "find my phone" || low == "ring my phone" || low == "where is my phone") return Pair("ring_phone", JSONObject())
        if (low == "undo expense" || low == "undo last expense") return Pair("undo_expense", JSONObject())
        if (low == "scan" || low == "scan qr" || low == "scan qr code" || low == "scan and pay" || low == "pay") return Pair("scan_qr_pay", JSONObject())
        return null
    }
}
