package com.focuslock.app

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Optional link to your own Telegram bot (create it in 1 minute with @BotFather and paste its token in settings).
 * The phone polls Telegram, so you can message the assistant from any device, and reminders are copied to Telegram.
 * Only the chat that sent the pairing code is obeyed; that chat counts as the parent.
 */
object TelegramLink {
    fun token(c: Context): String = AgentPrefs.get(c, "tg_token").trim()
    fun chat(c: Context): String = AgentPrefs.get(c, "tg_chat").trim()
    fun enabled(c: Context): Boolean = token(c).isNotEmpty() && AgentPrefs.get(c, "tg_on", "0") == "1"

    fun api(c: Context, method: String, params: Map<String, String>, readMs: Int = 15000): JSONObject? {
        try {
            val conn = URL("https://api.telegram.org/bot" + token(c) + "/" + method).openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.connectTimeout = 10000
            conn.readTimeout = readMs
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            val body = params.entries.joinToString("&") { URLEncoder.encode(it.key, "UTF-8") + "=" + URLEncoder.encode(it.value, "UTF-8") }
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
            return JSONObject(stream.bufferedReader().use { it.readText() })
        } catch (e: Exception) {
            return null
        }
    }

    /** Sends a message to the linked chat (does nothing if not linked). */
    fun push(c: Context, text: String) {
        if (!enabled(c) || chat(c).isEmpty()) return
        val app = c.applicationContext
        Thread { api(app, "sendMessage", mapOf("chat_id" to chat(app), "text" to text.take(4000))) }.start()
    }

    fun start(c: Context) {
        if (enabled(c)) c.startForegroundService(Intent(c, TelegramService::class.java))
    }

    fun stop(c: Context) {
        c.stopService(Intent(c, TelegramService::class.java))
    }

    fun newCode(c: Context): String {
        val code = (100000..999999).random().toString()
        AgentPrefs.put(c, "tg_code", code)
        return code
    }
}

/** The assistant's "screen" when the conversation happens in Telegram. */
class TelegramUi(private val c: Context) : UiBridge {
    var choices: List<Btn> = emptyList()

    override val interactive: Boolean get() = false
    override val trusted: Boolean get() = true

    override fun user(t: String) {}

    override fun bot(r: Reply) {
        if (r.text.isBlank() && r.btns.isEmpty()) return
        val sb = StringBuilder(r.text)
        if (r.btns.isNotEmpty()) {
            val shown = r.btns.take(9)
            sb.append("\n")
            for ((i, b) in shown.withIndex()) sb.append("\n").append(i + 1).append(") ").append(b.label)
            sb.append("\nReply with a number.")
            choices = shown
        } else {
            choices = emptyList()
        }
        TelegramLink.push(c, sb.toString())
    }

    override fun typing(on: Boolean) {}

    override fun ensurePerm(perm: String, ok: () -> Unit, no: () -> Unit) {
        if (c.checkSelfPermission(perm) == android.content.pm.PackageManager.PERMISSION_GRANTED) ok() else no()
    }

    override fun go(i: Intent) {}

    override fun scanQr(cb: (String?) -> Unit) {
        cb(null)
    }
}

/** Keeps listening to Telegram in the background (shows a small silent notification). */
class TelegramService : Service() {
    @Volatile
    private var running = false
    private var ui: TelegramUi? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Notify.channels(this)
        Store.init(this)
        val n = Notification.Builder(this, Notify.CH_LINK)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("Assistant linked to Telegram")
            .setContentText("Listening for your messages")
            .setOngoing(true)
            .build()
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            startForeground(78, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(78, n)
        }
        if (!running) {
            running = true
            val u = TelegramUi(applicationContext)
            ui = u
            val agent = Agent(applicationContext, u)
            Thread { loop(agent, u) }.start()
        }
        return START_STICKY
    }

    private fun loop(agent: Agent, u: TelegramUi) {
        var offset = 0L
        while (running) {
            val r = TelegramLink.api(this, "getUpdates", mapOf("timeout" to "25", "offset" to offset.toString()), 40000)
            if (r == null || !r.optBoolean("ok")) {
                try {
                    Thread.sleep(5000)
                } catch (e: InterruptedException) {
                }
                continue
            }
            val arr = r.optJSONArray("result") ?: continue
            for (i in 0 until arr.length()) {
                try {
                    val up = arr.getJSONObject(i)
                    offset = up.getLong("update_id") + 1
                    val m = up.optJSONObject("message") ?: continue
                    val chatId = m.getJSONObject("chat").getLong("id").toString()
                    val text = m.optString("text", "").trim()
                    if (text.isNotEmpty()) handle(agent, u, chatId, text)
                } catch (e: Exception) {
                }
            }
        }
    }

    private fun reply(chatId: String, text: String) {
        TelegramLink.api(this, "sendMessage", mapOf("chat_id" to chatId, "text" to text))
    }

    private fun handle(agent: Agent, u: TelegramUi, chatId: String, text: String) {
        val bound = TelegramLink.chat(this)
        if (bound.isEmpty()) {
            val code = AgentPrefs.get(this, "tg_code")
            if (code.isNotEmpty() && text.startsWith("/start") && text.substringAfter("/start").trim() == code) {
                AgentPrefs.put(this, "tg_chat", chatId)
                reply(chatId, "Linked ✅ You can now talk to your assistant here. Try: remind me in 10 minutes to stretch")
            } else {
                reply(chatId, "To link this chat, open the assistant app and send /start followed by the code it shows.")
            }
            return
        }
        if (chatId != bound) return
        val n = text.toIntOrNull()
        if (n != null && n in 1..9 && u.choices.size >= n) {
            val b = u.choices[n - 1]
            u.choices = emptyList()
            Handler(Looper.getMainLooper()).post { b.act() }
            return
        }
        val t = if (text.startsWith("/start") || text == "/help") "help" else text
        Handler(Looper.getMainLooper()).post { agent.handle(t) }
    }

    override fun onDestroy() {
        running = false
        super.onDestroy()
    }
}
