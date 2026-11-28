package com.focuslock.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony

/** Turns bank and card SMS into expenses on the phone. OTP messages are never read or kept. */
object SmsBank {
    class Parsed(val amount: Double, val type: String, val merchant: String, val category: String)

    private val otp = Regex("(?i)\\botp\\b|one[- ]time (password|pin)|verification code|\\bcvv\\b|do not share|\\bpin\\b")
    private val amt = Regex("(?i)(?:rs\\.?|inr|₹)\\s*([0-9][0-9,]*(?:\\.[0-9]{1,2})?)")
    private val debit = Regex("(?i)\\b(debited|spent|paid|withdrawn|purchase|purchased|sent|debit)\\b")
    private val credit = Regex("(?i)\\b(credited|received|deposited|refund|refunded)\\b")
    private val skip = Regex("(?i)(statement|payment due|min(?:imum)? due|bill (?:generated|of)|will be debited|requested|e-?mandate|autopay|reminder|offer|loan)")
    private val who = Regex("(?i)\\b(?:at|to|towards|from)\\s+(?:VPA\\s+)?([A-Za-z0-9@&._ -]{2,32}?)(?:\\s+on\\b|\\s+ref\\b|\\s+via\\b|\\s+using\\b|\\.\\s|\\s+Avl|\\s+UPI|\\s*$|,)")

    fun looksLikeBank(body: String): Boolean = amt.containsMatchIn(body) && (debit.containsMatchIn(body) || credit.containsMatchIn(body) || Regex("(?i)a/c|acct|account|card|upi").containsMatchIn(body))

    fun isOtp(body: String): Boolean = otp.containsMatchIn(body)

    fun parse(body: String): Parsed? {
        if (otp.containsMatchIn(body) || skip.containsMatchIn(body)) return null
        val m = amt.find(body) ?: return null
        val amount = m.groupValues[1].replace(",", "").toDoubleOrNull() ?: return null
        if (amount <= 0.0) return null
        val di = debit.find(body)?.range?.first ?: -1
        val ci = credit.find(body)?.range?.first ?: -1
        if (di < 0 && ci < 0) return null
        val type = if (di >= 0 && (ci < 0 || di < ci)) "expense" else "income"
        var merchant = who.find(body)?.groupValues?.get(1)?.trim() ?: ""
        val lm = merchant.lowercase()
        if (lm.startsWith("a/c") || lm.contains("account") || lm.startsWith("your ") || lm.startsWith("xx")) merchant = ""
        val cat = if (type == "income") "Income" else AgentRules.guess(merchant)
        return Parsed(amount, type, merchant, cat)
    }

    private fun seen(c: Context, key: String): Boolean {
        val sp = c.applicationContext.getSharedPreferences("sms", Context.MODE_PRIVATE)
        val set = HashSet(sp.getStringSet("seen", emptySet()) ?: emptySet())
        if (key in set) return true
        set.add(key)
        val trimmed = if (set.size > 200) HashSet(set.toList().takeLast(150)) else set
        sp.edit().putStringSet("seen", trimmed).apply()
        return false
    }

    private fun rs(v: Double) = "₹" + String.format(java.util.Locale.US, "%,.0f", v)

    /** Logs one SMS as an expense if it is a bank alert. Returns the text shown to the user, or null. */
    fun log(c: Context, body: String, ts: Long): String? {
        val p = parse(body) ?: return null
        if (seen(c, ts.toString() + ":" + body.hashCode())) return null
        val note = if (p.merchant.isNotEmpty()) p.merchant + " (SMS)" else "Bank SMS"
        AgentDb.get(c).addExpense(ts, p.amount, p.category, note, p.type)
        return (if (p.type == "income") "💰 " else "💸 ") + rs(p.amount) + " · " + p.category + " · " + note
    }

    fun handleIncoming(c: Context, body: String, ts: Long) {
        val line = log(c, body, ts) ?: return
        Notify.post(c, (ts % 1000000).toLong(), "Added from bank SMS", line + "\nSay \"undo expense\" if this is wrong.", false, false)
        TelegramLink.push(c, line + " (from bank SMS)")
    }

    /** Latest messages that look like bank alerts (never OTPs). Needs READ_SMS. */
    fun recent(c: Context, count: Int, card: Boolean): List<String> {
        val out = ArrayList<String>()
        val cur = c.contentResolver.query(Telephony.Sms.Inbox.CONTENT_URI, arrayOf("address", "date", "body"), null, null, "date DESC") ?: return out
        val fmt = java.text.SimpleDateFormat("d MMM, h:mm a", java.util.Locale.ENGLISH)
        try {
            var scanned = 0
            while (cur.moveToNext() && out.size < count && scanned < 400) {
                scanned++
                val body = cur.getString(2) ?: continue
                if (otp.containsMatchIn(body) || !looksLikeBank(body)) continue
                if (card && !Regex("(?i)credit card|card ending|card xx|card no").containsMatchIn(body)) continue
                out.add((cur.getString(0) ?: "") + " · " + fmt.format(java.util.Date(cur.getLong(1))) + "\n" + body.take(300))
            }
        } finally {
            cur.close()
        }
        return out
    }

    /** Reads the last [days] days of SMS and adds the bank alerts as expenses. Returns how many were added. */
    fun importRecent(c: Context, days: Int): Int {
        var added = 0
        val since = System.currentTimeMillis() - days * 86400000L
        val cur = c.contentResolver.query(Telephony.Sms.Inbox.CONTENT_URI, arrayOf("date", "body"), "date>=?", arrayOf(since.toString()), "date ASC") ?: return 0
        try {
            while (cur.moveToNext()) {
                val body = cur.getString(1) ?: continue
                if (log(c, body, cur.getLong(0)) != null) added++
            }
        } finally {
            cur.close()
        }
        return added
    }
}

class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (AgentPrefs.get(c, "sms_auto", "0") != "1") return
        val msgs = try {
            Telephony.Sms.Intents.getMessagesFromIntent(i)
        } catch (e: Exception) {
            null
        }
        if (msgs == null || msgs.isEmpty()) return
        val body = msgs.joinToString("") { it.messageBody ?: "" }
        try {
            SmsBank.handleIncoming(c.applicationContext, body, System.currentTimeMillis())
        } catch (e: Exception) {
        }
    }
}
