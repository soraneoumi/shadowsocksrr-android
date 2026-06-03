package com.github.shadowsocks

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

class ShadowsocksTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        AppServices.initialize(application as android.app.Application)
        updateTile()
    }

    override fun onClick() {
        super.onClick()
        AppServices.initialize(application as android.app.Application)
        toggleTunnel()
        updateTile()
    }

    private fun updateTile() {
        AppServices.tunnelController.reconcileWithService()
        val state = AppServices.tunnelController.state.value.status
        qsTile?.apply {
            this.state = if (state == TunnelStatus.Connected || state == TunnelStatus.Connecting) {
                Tile.STATE_ACTIVE
            } else {
                Tile.STATE_INACTIVE
            }
            label = "shadowsocks R"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                subtitle = state.name.lowercase()
            }
            updateTile()
        }
    }

    private fun toggleTunnel() {
        AppServices.tunnelController.reconcileWithService()
        when (AppServices.tunnelController.state.value.status) {
            TunnelStatus.Connected,
            TunnelStatus.Connecting,
            TunnelStatus.Stopping,
            -> AppServices.tunnelController.stop(this)
            else -> {
                if (VpnService.prepare(this) != null) {
                    openActivity(ShadowsocksRunnerActivity.intent(this))
                } else {
                    AppServices.tunnelController.startPreparedTunnel(this)
                }
            }
        }
    }

    private fun openActivity(activityIntent: Intent) {
        val intent = activityIntent.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(
                PendingIntent.getActivity(
                    this,
                    0,
                    intent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
        } else {
            startActivityAndCollapseLegacy(intent)
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    private fun startActivityAndCollapseLegacy(intent: Intent) {
        startActivityAndCollapse(intent)
    }
}
