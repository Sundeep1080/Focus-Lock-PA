package com.focuslock.app

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Kid-facing home screen. Only active when the parent turns on Home screen mode. */
class HomeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
    }

    override fun onResume() {
        super.onResume()
        build()
    }

    override fun onBackPressed() {
        // Stay on the home screen.
    }

    private fun build() {
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(8), dp(40), dp(8), dp(16))

        val top = LinearLayout(this)
        top.gravity = Gravity.CENTER_VERTICAL
        val reached = Store.totalReached()
        val note = TextView(this)
        note.textSize = 14f
        note.setTextColor(Color.WHITE)
        note.setShadowLayer(3f, 0f, 1f, Color.BLACK)
        note.text = if (Store.totalLimitMin() <= 0) "" else if (reached) "⏱ Screen time is over for today" else "⏱ " + (Store.totalLeftMs() / 60000L + 1) + " min left today"
        top.addView(note, lp(0, WRAP, 1f))
        top.addView(button("⚙ Parent") { startActivity(Intent(this, MainActivity::class.java)) })
        col.addView(top, lp(MATCH, WRAP))

        val grid = GridLayout(this)
        grid.columnCount = 4
        val w = resources.displayMetrics.widthPixels / 4 - dp(4)
        for (a in loadApps().filter { !reached || !Store.isLocked(it.pkg) }) {
            val locked = Store.isLocked(a.pkg)
            val cell = LinearLayout(this)
            cell.orientation = LinearLayout.VERTICAL
            cell.gravity = Gravity.CENTER_HORIZONTAL
            cell.setPadding(dp(2), dp(10), dp(2), dp(10))
            cell.alpha = if (locked) 0.35f else 1f

            val icon = ImageView(this)
            icon.setImageDrawable(a.icon)
            cell.addView(icon, LinearLayout.LayoutParams(dp(52), dp(52)))

            val tv = TextView(this)
            tv.text = a.label
            tv.textSize = 12f
            tv.setTextColor(Color.WHITE)
            tv.setShadowLayer(3f, 0f, 1f, Color.BLACK)
            tv.gravity = Gravity.CENTER
            tv.maxLines = 1
            tv.ellipsize = TextUtils.TruncateAt.END
            cell.addView(tv, lp(MATCH, WRAP))

            cell.setOnClickListener {
                if (Store.isLocked(a.pkg)) {
                    val i = Intent(this, BlockedActivity::class.java)
                    i.putExtra("pkg", a.pkg)
                    startActivity(i)
                } else {
                    val li = packageManager.getLaunchIntentForPackage(a.pkg)
                    if (li != null) startActivity(li)
                }
            }
            val glp = GridLayout.LayoutParams()
            glp.width = w
            grid.addView(cell, glp)
        }
        col.addView(grid)

        val sc = ScrollView(this)
        sc.addView(col)
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.addView(sc, lp(MATCH, 0, 1f))
        if (AgentPrefs.get(this, "home_bar", "1") == "1") root.addView(assistantBar(), lp(MATCH, WRAP))
        setContentView(root)
    }

    /** Ask-me-anything bar at the bottom of the home screen: tap to type, or the mic to speak. */
    private fun assistantBar(): LinearLayout {
        val bar = LinearLayout(this)
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setPadding(dp(14), dp(10), dp(8), dp(10))
        val bg = android.graphics.drawable.GradientDrawable()
        bg.setColor(Color.parseColor("#B3000000"))
        bg.cornerRadius = dp(28).toFloat()
        bar.background = bg
        val hint = TextView(this)
        hint.text = "✨ Ask me anything…"
        hint.textSize = 16f
        hint.setTextColor(Color.WHITE)
        hint.setOnClickListener { startActivity(Intent(this, AssistantActivity::class.java)) }
        bar.addView(hint, lp(0, WRAP, 1f))
        bar.addView(button("🎤") {
            startActivity(Intent(this, AssistantActivity::class.java).putExtra("voice", true))
        })
        val outer = LinearLayout(this)
        outer.setPadding(dp(12), dp(4), dp(12), dp(14))
        outer.addView(bar, lp(MATCH, WRAP))
        return outer
    }
}
