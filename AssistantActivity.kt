package com.focuslock.app

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning

/** The assistant: a chat you can type or speak to, living inside the launcher. */
class AssistantActivity : Activity(), UiBridge {
    private lateinit var agent: Agent
    private lateinit var list: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private var typingView: View? = null
    private val permCbs = HashMap<Int, Pair<() -> Unit, () -> Unit>>()
    private var nextCode = 100

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        Notify.channels(this)
        Timekeeper.ensureDigest(this)
        agent = Agent(this, this)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        build()
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 9)
        }
        try {
            TelegramLink.start(this)
        } catch (e: Exception) {
        }
        greet()
        if (intent.getBooleanExtra("voice", false)) listen()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent != null) {
            setIntent(intent)
            if (intent.getBooleanExtra("voice", false)) listen()
        }
    }

    // ------------------------------------------------------------------ screen
    private fun build() {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(BG)

        val head = LinearLayout(this)
        head.gravity = Gravity.CENTER_VERTICAL
        head.setPadding(dp(16), dp(12), dp(12), dp(8))
        head.addView(label("✨ Assistant", 22f, INK, true), lp(0, WRAP, 1f))
        head.addView(button("⚙") { settings() })
        root.addView(head, lp(MATCH, WRAP))

        scroll = ScrollView(this)
        list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        list.setPadding(dp(8), dp(4), dp(8), dp(8))
        scroll.addView(list)
        root.addView(scroll, lp(MATCH, 0, 1f))

        val row = LinearLayout(this)
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(dp(8), dp(6), dp(8), dp(10))
        input = EditText(this)
        input.hint = "Type or tap the mic…"
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        input.setSingleLine(true)
        input.imeOptions = EditorInfo.IME_ACTION_SEND
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                send()
                true
            } else {
                false
            }
        }
        row.addView(input, lp(0, WRAP, 1f))
        row.addView(button("🎤") { listen() })
        row.addView(button("➤", true) { send() })
        root.addView(row, lp(MATCH, WRAP))
        setContentView(root)
    }

    private fun send() {
        val t = input.text.toString().trim()
        if (t.isEmpty()) return
        input.setText("")
        agent.handle(t)
    }

    private fun toBottom() {
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun addBubble(text: String, mine: Boolean, btns: List<Btn>) {
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        if (text.isNotEmpty()) {
            val tv = label(text, 15f, if (mine) Color.WHITE else INK)
            val g = GradientDrawable()
            g.cornerRadius = dp(16).toFloat()
            g.setColor(if (mine) ACCENT else Color.WHITE)
            g.setStroke(dp(1), if (mine) ACCENT else LINE)
            tv.background = g
            tv.setPadding(dp(12), dp(8), dp(12), dp(8))
            tv.maxWidth = (resources.displayMetrics.widthPixels * 0.8).toInt()
            tv.setTextIsSelectable(true)
            col.addView(tv)
        }
        for (b in btns) {
            val bt = button(b.label) { b.act() }
            val p = lp(WRAP, WRAP)
            p.setMargins(0, dp(4), 0, 0)
            col.addView(bt, p)
        }
        val p = lp(WRAP, WRAP)
        p.setMargins(dp(4), dp(4), dp(4), dp(4))
        p.gravity = if (mine) Gravity.END else Gravity.START
        list.addView(col, p)
        toBottom()
    }

    private fun greet() {
        val btns = ArrayList<Btn>()
        if (Build.VERSION.SDK_INT >= 31) {
            val am = getSystemService(ALARM_SERVICE) as AlarmManager
            if (!am.canScheduleExactAlarms()) {
                btns.add(Btn("Allow exact alarms") {
                    go(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
                })
            }
        }
        if (Build.VERSION.SDK_INT >= 34) {
            val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            if (!nm.canUseFullScreenIntent()) {
                btns.add(Btn("Allow alarm screen") {
                    go(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$packageName")))
                })
            }
        }
        var hello = "Hi! I'm your assistant. Reminders, alarms, to-dos, expenses and bills, lists, calls, WhatsApp, maps, weather, calendar, music, QR payments, bank SMS, and parental controls including Shorts and Reels. Just ask."
        if (AgentPrefs.apiKey(this).isEmpty() && AgentPrefs.proxyUrl(this).isEmpty()) {
            hello += "\n\nTap ⚙ to add your Gemini key so I can understand everything you say. Simple phrases work without it."
        }
        for (q in listOf("Remind me in 10 minutes to stretch", "Spent 100 on tea", "Weather", "My to-do list", "Scan QR")) {
            btns.add(Btn(q) { agent.handle(q) })
        }
        addBubble(hello, false, btns)
    }

    private fun settings() {
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(20), dp(8), dp(20), 0)
        fun field(hint: String, key: String): EditText {
            val e = EditText(this@AssistantActivity)
            e.hint = hint
            e.setText(AgentPrefs.get(this@AssistantActivity, key))
            e.setSingleLine(true)
            col.addView(e)
            return e
        }
        val k = field("Gemini API key", "key")
        val px = field("Proxy address (optional)", "proxy")
        val tk = field("Proxy access token (optional)", "token")
        val md = field("Model (default gemini-3.5-flash-lite)", "model")
        val bg = field("Monthly budget in ₹ (optional)", "budget")
        val hb = field("Show assistant bar on the home screen (1 = yes, 0 = no)", "home_bar")
        val tg = field("Telegram bot token (optional)", "tg_token")
        col.addView(label("What you type or say is sent to Google's Gemini service to understand it. Reminders, alarms, tasks and expenses stay on this phone.", 12f, MUTED))
        AlertDialog.Builder(this)
            .setTitle("Assistant settings")
            .setView(col)
            .setPositiveButton("Save") { _, _ ->
                AgentPrefs.put(this@AssistantActivity, "key", k.text.toString().trim())
                AgentPrefs.put(this@AssistantActivity, "proxy", px.text.toString().trim())
                AgentPrefs.put(this@AssistantActivity, "token", tk.text.toString().trim())
                AgentPrefs.put(this@AssistantActivity, "model", md.text.toString().trim())
                AgentPrefs.put(this@AssistantActivity, "budget", bg.text.toString().trim())
                AgentPrefs.put(this@AssistantActivity, "home_bar", hb.text.toString().trim().ifEmpty { "1" })
                AgentPrefs.put(this@AssistantActivity, "tg_token", tg.text.toString().trim())
                toast("Saved")
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ------------------------------------------------------------------ voice
    private fun listen() {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        i.putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak now")
        try {
            startActivityForResult(i, 11)
        } catch (e: ActivityNotFoundException) {
            toast("Voice input isn't available on this phone.")
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 11 && resultCode == RESULT_OK) {
            val t = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!t.isNullOrBlank()) agent.handle(t)
        } else if (requestCode == 12) {
            val cb = imgCb
            imgCb = null
            cb?.invoke(if (resultCode == RESULT_OK) data?.data else null)
        } else if (requestCode == 13) {
            val txt = pendingSave
            pendingSave = null
            val u = if (resultCode == RESULT_OK) data?.data else null
            if (txt != null && u != null) {
                try {
                    contentResolver.openOutputStream(u)?.use { it.write(txt.toByteArray(Charsets.UTF_8)) }
                    bot(Reply("✅ Backup saved."))
                } catch (e: Exception) {
                    bot(Reply("I couldn't save the file."))
                }
            }
        } else if (requestCode == 14) {
            val cb = fileCb
            fileCb = null
            val u = if (resultCode == RESULT_OK) data?.data else null
            if (u == null) {
                cb?.invoke(null)
            } else {
                val t = try {
                    contentResolver.openInputStream(u)?.bufferedReader()?.use { it.readText() }
                } catch (e: Exception) {
                    null
                }
                cb?.invoke(t)
            }
        }
    }

    // ------------------------------------------------------------------ PIN, pictures and files
    private var imgCb: ((Uri?) -> Unit)? = null
    private var fileCb: ((String?) -> Unit)? = null
    private var pendingSave: String? = null

    override fun askPin(cb: (String?) -> Unit) {
        val e = EditText(this)
        e.hint = "Parent PIN"
        e.inputType = if (Store.pinNumeric(this)) InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        AlertDialog.Builder(this)
            .setTitle("Parent PIN")
            .setView(e)
            .setPositiveButton("OK") { _, _ -> cb(e.text.toString()) }
            .setNegativeButton("Cancel") { _, _ -> cb(null) }
            .show()
    }

    override fun pickImage(cb: (Uri?) -> Unit) {
        imgCb = cb
        val i = Intent(Intent.ACTION_GET_CONTENT)
        i.type = "image/*"
        try {
            startActivityForResult(Intent.createChooser(i, "Pick the receipt photo"), 12)
        } catch (e: ActivityNotFoundException) {
            imgCb = null
            cb(null)
        }
    }

    override fun saveFile(name: String, content: String) {
        pendingSave = content
        val i = Intent(Intent.ACTION_CREATE_DOCUMENT)
        i.addCategory(Intent.CATEGORY_OPENABLE)
        i.type = "application/json"
        i.putExtra(Intent.EXTRA_TITLE, name)
        try {
            startActivityForResult(i, 13)
        } catch (e: ActivityNotFoundException) {
            pendingSave = null
            toast("No file app found.")
        }
    }

    override fun openFile(cb: (String?) -> Unit) {
        fileCb = cb
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
        i.addCategory(Intent.CATEGORY_OPENABLE)
        i.type = "*/*"
        try {
            startActivityForResult(i, 14)
        } catch (e: ActivityNotFoundException) {
            fileCb = null
            cb(null)
        }
    }

    // ------------------------------------------------------------------ UiBridge
    override fun user(t: String) {
        addBubble(t, true, emptyList())
    }

    override fun bot(r: Reply) {
        if (r.text.isBlank() && r.btns.isEmpty()) return
        addBubble(r.text, false, r.btns)
    }

    override fun typing(on: Boolean) {
        if (on && typingView == null) {
            val tv = label("…", 15f, MUTED)
            typingView = tv
            list.addView(tv)
            toBottom()
        } else if (!on) {
            typingView?.let { list.removeView(it) }
            typingView = null
        }
    }

    override fun ensurePerm(perm: String, ok: () -> Unit, no: () -> Unit) {
        if (checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED) {
            ok()
            return
        }
        val code = nextCode++
        permCbs[code] = Pair(ok, no)
        requestPermissions(arrayOf(perm), code)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val cb = permCbs.remove(requestCode) ?: return
        if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) cb.first() else cb.second()
    }

    override fun go(i: Intent) {
        try {
            startActivity(i)
        } catch (e: ActivityNotFoundException) {
            toast("No app found to do that.")
        } catch (e: SecurityException) {
            toast("Permission needed.")
        }
    }

    override fun scanQr(cb: (String?) -> Unit) {
        try {
            val opts = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
            GmsBarcodeScanning.getClient(this, opts).startScan()
                .addOnSuccessListener { b -> cb(b.rawValue) }
                .addOnCanceledListener { cb(null) }
                .addOnFailureListener { cb(null) }
        } catch (e: Exception) {
            cb(null)
        }
    }
}
