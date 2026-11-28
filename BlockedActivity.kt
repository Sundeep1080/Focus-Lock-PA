package com.focuslock.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class BlockedActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        val pkg = intent.getStringExtra("pkg") ?: ""
        val name = try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
        } catch (e: Exception) {
            "This app"
        }
        val r = Store.get(pkg)
        val now = System.currentTimeMillis()
        val why: String
        val sc = Store.lockingSchedule(pkg)
        if (sc != null) {
            why = if (sc.mode == 0) "Blocked by schedule \"" + sc.name + "\" until " + Store.hm(sc.end)
            else "Only allowed during \"" + sc.name + "\" (" + Store.hm(sc.start) + " – " + Store.hm(sc.end) + ")"
        } else if (r != null && Store.isBlocked(r)) {
            why = if (r.blockedUntil > now + 31536000000L) "Blocked by a parent."
            else "Blocked until " + SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(r.blockedUntil))
        } else if (r != null && Store.overLimit(r)) {
            why = "Daily time limit reached. Back tomorrow."
        } else {
            why = "Screen time is over for today. Phone, Contacts and Messages still work."
        }

        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.gravity = Gravity.CENTER
        col.setBackgroundColor(BG)
        col.setPadding(dp(28), dp(28), dp(28), dp(28))
        val big = label("🔒", 60f)
        big.gravity = Gravity.CENTER
        col.addView(big)
        val t = label("$name is locked", 22f, INK, true)
        t.gravity = Gravity.CENTER
        col.addView(t)
        val s = label(why, 15f, MUTED)
        s.gravity = Gravity.CENTER
        col.addView(s)
        val b = button("OK", true) { goHome() }
        val l = lp(MATCH, WRAP)
        l.topMargin = dp(24)
        col.addView(b, l)
        setContentView(col)
    }

    override fun onBackPressed() {
        goHome()
    }

    private fun goHome() {
        val i = Intent(Intent.ACTION_MAIN)
        i.addCategory(Intent.CATEGORY_HOME)
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(i)
        finish()
    }
}
