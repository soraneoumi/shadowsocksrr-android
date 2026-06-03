package com.github.shadowsocks

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class TaskerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // Phase one keeps the Tasker integration point but does not allow
        // headless tunnel start/stop from a broadcast.
    }
}
