package com.focuslock.app

import android.content.Context

/** Parent-only actions need the Focus Lock PIN (asked in a private box, valid for 5 minutes). Telegram chats you linked count as the parent. */
object ParentAuth {
    private var until = 0L
    private var fails = 0
    private var lockedUntil = 0L

    fun gate(c: Context, ui: UiBridge, run: () -> Reply): Reply {
        if (!Store.hasPin(c)) {
            return Reply("Set a parent PIN first (open Focus Lock > Parent panel) so only you can change these settings.")
        }
        val now = System.currentTimeMillis()
        if (ui.trusted || now < until) return run()
        if (now < lockedUntil) return Reply("Too many wrong PINs. Please try again in a few minutes.")
        ui.askPin { pin ->
            if (pin == null) {
                ui.bot(Reply("Cancelled."))
            } else if (Store.checkPin(c, pin)) {
                fails = 0
                until = System.currentTimeMillis() + 5 * 60000L
                ui.bot(run())
            } else {
                fails++
                if (fails >= 5) {
                    lockedUntil = System.currentTimeMillis() + 5 * 60000L
                    fails = 0
                }
                ui.bot(Reply("Wrong PIN."))
            }
        }
        return Reply("")
    }
}
