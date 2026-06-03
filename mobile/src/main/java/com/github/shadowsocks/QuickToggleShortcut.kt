package com.github.shadowsocks

import android.app.Activity
import android.os.Bundle

class QuickToggleShortcut : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppServices.initialize(application as android.app.Application)
        AppServices.tunnelController.reconcileWithService()
        when (AppServices.tunnelController.state.value.status) {
            TunnelStatus.Connected,
            TunnelStatus.Connecting,
            TunnelStatus.Stopping,
            -> AppServices.tunnelController.stop(this)
            else -> {
                if (android.net.VpnService.prepare(this) != null) {
                    startActivity(ShadowsocksRunnerActivity.intent(this))
                } else {
                    AppServices.tunnelController.startPreparedTunnel(this)
                }
            }
        }
        finish()
    }
}
