package com.github.shadowsocks

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        AppServices.initialize(context.applicationContext as android.app.Application)
        if (!AppServices.appSettingsStore.readAutoConnectBlocking()) return
        AppServices.tunnelController.startPreparedTunnel(context)
    }
}
