package com.github.shadowsocks

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

class ServiceNotification(
    private val context: Context,
) {
    companion object {
        const val CHANNEL_ID = "ssr-vpn"
        const val NOTIFICATION_ID = 7
    }

    fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "SSR Runtime",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Foreground service for the embedded SSR runtime"
        }
        NotificationManagerCompat.from(context).createNotificationChannel(channel)
    }

    fun build(state: TunnelState): Notification {
        val smallIcon = context.resources.getIdentifier("ic_stat_shadowsocks", "drawable", context.packageName)
            .takeIf { it != 0 }
            ?: android.R.drawable.stat_sys_warning
        val openAppIntent = activityIntent("com.github.shadowsocks.Shadowsocks")
            ?.let { intent ->
                PendingIntent.getActivity(
                    context,
                    0,
                    intent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
            }
        val stopIntent = PendingIntent.getService(
            context,
            1,
            ShadowsocksVpnService.intent(context, ShadowsocksVpnService.ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val quickSwitchIntent = activityIntent("com.github.shadowsocks.ShadowsocksQuickSwitchActivity")
            ?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            ?.let { intent ->
                PendingIntent.getActivity(
                    context,
                    2,
                    intent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
            }
        return NotificationCompat.Builder(context, CHANNEL_ID).apply {
            openAppIntent?.let { setContentIntent(it) }
            quickSwitchIntent?.let { addAction(0, "Switch", it) }
        }
            .setSmallIcon(smallIcon)
            .setContentTitle("shadowsocks R")
            .setContentText(formatNotificationText(state))
            .setOngoing(state.status == TunnelStatus.Connecting || state.status == TunnelStatus.Connected)
            .addAction(0, "Stop", stopIntent)
            .build()
    }

    private fun activityIntent(className: String): Intent? {
        return runCatching {
            Intent(context, Class.forName(className))
        }.getOrNull() ?: if (className == "com.github.shadowsocks.Shadowsocks") {
            context.packageManager.getLaunchIntentForPackage(context.packageName)
        } else {
            null
        }
    }

    private fun formatNotificationText(state: TunnelState): String {
        if (state.status != TunnelStatus.Connected) return state.message ?: state.status.name
        val tx = state.traffic.txRateBytesPerSecond
        val rx = state.traffic.rxRateBytesPerSecond
        if (tx == 0L && rx == 0L) return state.message ?: state.status.name
        val txText = formatSpeed(tx)
        val rxText = formatSpeed(rx)
        return "↑$txText ↓$rxText"
    }

    private fun formatSpeed(bytesPerSecond: Long): String {
        return android.text.format.Formatter.formatShortFileSize(context, bytesPerSecond.coerceAtLeast(0L)) + "/s"
    }
}
