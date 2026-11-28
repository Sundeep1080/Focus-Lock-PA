package com.focuslock.app

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView

/** Parent screen: block or limit Shorts / Reels / Spotlight per app. Opened from Focus Lock settings (already behind the PIN). */
class ShortsActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        render()
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun render() {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(BG)
        root.setPadding(dp(16), dp(16), dp(16), dp(24))
        root.addView(label("🎬 Shorts & Reels", 22f, INK, true))
        root.addView(label("Block or limit the short-video feeds while the rest of each app keeps working. Needs the Focus Lock accessibility service to be on.", 13f, MUTED))

        for (t in ShortsGuard.targets) {
            val mode = ShortsGuard.mode(this, t.pkg)
            val card = LinearLayout(this)
            card.orientation = LinearLayout.VERTICAL
            card.setPadding(dp(14), dp(12), dp(14), dp(12))
            val g = GradientDrawable()
            g.setColor(Color.WHITE)
            g.cornerRadius = dp(14).toFloat()
            g.setStroke(dp(1), LINE)
            card.background = g
            card.addView(label(t.name, 16f, INK, true))
            card.addView(label(ShortsGuard.describe(this, t), 13f, MUTED))
            val row = LinearLayout(this)
            row.addView(button("Allow", mode == "allow") {
                ShortsGuard.set(this, t.pkg, "allow", 0)
                render()
            })
            row.addView(button("Block", mode == "block") {
                ShortsGuard.set(this, t.pkg, "block", 0)
                render()
            })
            row.addView(button("Limit", mode == "limit") { askLimit(t) })
            card.addView(row)
            val p = lp(MATCH, WRAP)
            p.setMargins(0, dp(12), 0, 0)
            root.addView(card, p)
        }

        val d = lp(MATCH, WRAP)
        d.setMargins(0, dp(20), 0, 0)
        root.addView(button("🔎 Debug mode (2 minutes)") {
            ShortsGuard.debugUntil = System.currentTimeMillis() + 120000L
            toast("Open Shorts or Reels now. Then check Settings > Check blocking status.")
        }, d)
        root.addView(label("Debug mode writes the names the apps use for their screens into the status log, so detection can be tuned if an app changes.", 12f, MUTED))
        root.addView(button("Close") { finish() }, d)

        val sv = ScrollView(this)
        sv.addView(root)
        setContentView(sv)
    }

    private fun askLimit(t: ShortsGuard.Target) {
        val e = EditText(this)
        e.inputType = InputType.TYPE_CLASS_NUMBER
        e.hint = "Minutes per day"
        val cur = ShortsGuard.limitMin(this, t.pkg)
        e.setText(if (cur > 0) cur.toString() else "30")
        AlertDialog.Builder(this)
            .setTitle(t.name + " daily limit")
            .setView(e)
            .setPositiveButton("Set") { _, _ ->
                val m = e.text.toString().toIntOrNull() ?: 0
                if (m > 0) ShortsGuard.set(this, t.pkg, "limit", m) else toast("Enter minutes")
                render()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
