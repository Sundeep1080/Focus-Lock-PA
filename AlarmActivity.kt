package com.focuslock.app

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.LinearLayout

/** The screen that appears when an alarm rings, even over the lock screen. */
class AlarmActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val text = intent.getStringExtra("text") ?: "Alarm"

        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.gravity = Gravity.CENTER
        col.setBackgroundColor(INK)
        col.setPadding(dp(24), dp(24), dp(24), dp(24))
        col.addView(label("⏰", 64f, android.graphics.Color.WHITE))
        col.addView(label(text, 28f, android.graphics.Color.WHITE, true))
        val sp = lp(MATCH, WRAP)
        sp.setMargins(0, dp(40), 0, dp(10))
        col.addView(button("Stop", true) {
            AlarmService.stop(this)
            finish()
        }, sp)
        val sn = lp(MATCH, WRAP)
        sn.setMargins(0, dp(10), 0, 0)
        col.addView(button("Snooze 10 min") {
            AlarmService.stop(this)
            Timekeeper.snooze(this, text, 10, "alarm")
            finish()
        }, sn)
        setContentView(col)
    }

    override fun onBackPressed() {
        // Use Stop or Snooze.
    }
}
