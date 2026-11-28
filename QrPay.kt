package com.focuslock.app

import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * Scans a UPI QR inside the assistant, shows who you are paying, then hands over to your UPI app
 * at the PIN screen. The UPI PIN is only ever entered in your UPI app, never here.
 */
object QrPay {
    /** A scanned UPI link that is waiting for an amount to be typed. */
    var pending: Uri? = null

    fun start(c: Context, ui: UiBridge): Reply {
        ui.scanQr { raw -> ui.bot(handle(c, ui, raw)) }
        return Reply("📷 Opening the scanner…")
    }

    fun handle(c: Context, ui: UiBridge, raw: String?): Reply {
        if (raw.isNullOrBlank()) return Reply("Nothing was scanned.")
        val u = try {
            Uri.parse(raw.trim())
        } catch (e: Exception) {
            null
        }
        if (u == null || !"upi".equals(u.scheme, true)) {
            return Reply("This QR is not a UPI payment code:\n" + raw.take(300))
        }
        val pa = u.getQueryParameter("pa") ?: ""
        val pn = u.getQueryParameter("pn") ?: ""
        val am = u.getQueryParameter("am") ?: ""
        if (pa.isEmpty()) return Reply("This UPI code has no payee address, so I won't use it.")
        if (am.isEmpty() || (am.toDoubleOrNull() ?: 0.0) <= 0.0) {
            pending = u
            return Reply("Pay " + (if (pn.isNotEmpty()) pn + " " else "") + "($pa)\nHow much? Type the amount, or say cancel.")
        }
        return confirm(c, ui, u)
    }

    /** Called with the user's next message while a QR is waiting for an amount. Null = not for us. */
    fun consumeAmount(c: Context, ui: UiBridge, text: String): Reply? {
        val u = pending ?: return null
        if (text.lowercase().contains("cancel")) {
            pending = null
            return Reply("Cancelled.")
        }
        val n = Regex("(\\d+(?:\\.\\d+)?)").find(text)
        if (n == null) {
            pending = null
            return null
        }
        pending = null
        val b = u.buildUpon().appendQueryParameter("am", n.value).build()
        return confirm(c, ui, b)
    }

    private fun confirm(c: Context, ui: UiBridge, u: Uri): Reply {
        val pa = u.getQueryParameter("pa") ?: ""
        val pn = u.getQueryParameter("pn") ?: "(no name shown)"
        val am = u.getQueryParameter("am") ?: "0"
        val amount = am.toDoubleOrNull() ?: 0.0
        val note = u.getQueryParameter("tn") ?: ""
        var link = u
        if (u.getQueryParameter("cu") == null) link = u.buildUpon().appendQueryParameter("cu", "INR").build()
        val pay = link
        val text = "💳 Pay ₹$am to $pn\nUPI ID: $pa" + (if (note.isNotEmpty()) "\nNote: $note" else "") +
            "\n\nCheck that the name matches who you mean to pay. You will enter your PIN in your UPI app."
        return Reply(text, listOf(
            Btn("Pay ₹$am") {
                val id = AgentDb.get(c).addExpense(System.currentTimeMillis(), amount, "Payments", "UPI to $pn", "expense")
                ui.bot(Reply("Opening your UPI app… I noted ₹$am to $pn.", listOf(Btn("Undo note") { AgentDb.get(c).deleteExpense(id) })))
                ui.go(Intent.createChooser(Intent(Intent.ACTION_VIEW, pay), "Pay with"))
            },
            Btn("Cancel") { ui.bot(Reply("Cancelled.")) }
        ))
    }
}
