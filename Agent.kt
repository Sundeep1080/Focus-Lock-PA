package com.focuslock.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import org.json.JSONObject

class Btn(val label: String, val act: () -> Unit)
class Reply(val text: String, val btns: List<Btn> = emptyList())

/** What the assistant needs from the screen it lives in. */
interface UiBridge {
    fun user(t: String)
    fun bot(r: Reply)
    fun typing(on: Boolean)
    fun ensurePerm(perm: String, ok: () -> Unit, no: () -> Unit)
    fun go(i: Intent)
    fun scanQr(cb: (String?) -> Unit)

    /** False when the assistant is answering through Telegram (no screen to open apps on). */
    val interactive: Boolean get() = true

    /** True when the person is already known to be the parent (the linked Telegram chat). */
    val trusted: Boolean get() = false

    fun askPin(cb: (String?) -> Unit) { cb(null) }
    fun pickImage(cb: (Uri?) -> Unit) { cb(null) }
    fun saveFile(name: String, content: String) {}
    fun openFile(cb: (String?) -> Unit) { cb(null) }
}

/** Understands a message (rules first, AI second), runs the matching functions and shows the result. */
class Agent(private val ctx: Context, private val ui: UiBridge) {
    private val hist = ArrayList<Pair<String, String>>()
    private val main = Handler(Looper.getMainLooper())

    fun handle(text: String) {
        val t = text.trim()
        if (t.isEmpty()) return
        ui.user(t)

        val qr = QrPay.consumeAmount(ctx, ui, t)
        if (qr != null) {
            ui.bot(qr)
            return
        }
        QrPay.pending = null

        val rule = AgentRules.match(t)
        if (rule != null) {
            runCalls(t, listOf(rule), "")
            return
        }
        ui.typing(true)
        Thread {
            val r = AgentLlm.ask(ctx, hist, t)
            main.post {
                ui.typing(false)
                finish(t, r)
            }
        }.start()
    }

    private fun finish(user: String, r: AgentLlm.Result) {
        if (r.error != null) {
            ui.bot(Reply(explain(r.error)))
            return
        }
        if (r.calls.isEmpty()) {
            val tx = if (r.text.isBlank()) "Sorry, I didn't get that. Could you say it another way?" else r.text
            remember(user, tx)
            ui.bot(Reply(tx))
            return
        }
        runCalls(user, r.calls, r.text)
    }

    private fun runCalls(user: String, calls: List<Pair<String, JSONObject>>, lead: String) {
        val sb = StringBuilder()
        val btns = ArrayList<Btn>()
        if (lead.isNotBlank()) sb.append(lead.trim())
        for (c in calls) {
            val rep = try {
                AgentTools.run(ctx, ui, c.first, c.second)
            } catch (e: Exception) {
                Reply("I couldn't do that: " + (e.message ?: c.first))
            }
            if (rep.text.isNotBlank()) {
                if (sb.isNotEmpty()) sb.append("\n\n")
                sb.append(rep.text)
            }
            btns.addAll(rep.btns)
        }
        val tx = sb.toString().trim()
        if (tx.isNotEmpty()) remember(user, tx)
        if (tx.isNotEmpty() || btns.isNotEmpty()) ui.bot(Reply(tx, btns))
    }

    private fun remember(user: String, reply: String) {
        hist.add(Pair("user", user))
        hist.add(Pair("model", reply))
        while (hist.size > 12) {
            hist.removeAt(0)
            hist.removeAt(0)
        }
    }

    private fun explain(err: String): String {
        if (err == "no_key") {
            return "I can do simple things offline, like \"call Mayur\", \"spent 100 on tea\" or \"remind me in 10 minutes to stretch\". " +
                "For everything else I need an AI key: tap ⚙ at the top and paste your Gemini key."
        }
        if (err.startsWith("network")) return "I couldn't reach the AI service. Check your internet and try again. Simple commands still work offline."
        return "The AI service said: $err"
    }
}
