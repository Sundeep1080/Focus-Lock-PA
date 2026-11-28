package com.focuslock.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Fired by AlarmManager at the exact scheduled time, even when the phone is asleep. */
class MusicAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val ctx: Context = BlockerService.instance ?: context.applicationContext
        MusicPlayer.check(ctx)
        MusicPlayer.scheduleNext(context)
    }
}
