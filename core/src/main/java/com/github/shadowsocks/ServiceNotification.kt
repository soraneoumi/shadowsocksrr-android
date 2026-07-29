package com.github.shadowsocks

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.text.format.Formatter
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.github.shadowsocks.coreapp.R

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
            if (state.status == TunnelStatus.Connected) {
                setStyle(NotificationCompat.DecoratedCustomViewStyle())
                setCustomBigContentView(buildTrafficView(state))
            }
        }
            .setSmallIcon(smallIcon)
            .setContentTitle("shadowsocks R")
            .setContentText(formatCompactText(state))
            .setOngoing(state.status == TunnelStatus.Connecting || state.status == TunnelStatus.Connected)
            .addAction(0, "Stop", stopIntent)
            .build()
    }

    private fun buildTrafficView(state: TunnelState): RemoteViews {
        val t = state.traffic
        return RemoteViews(context.packageName, R.layout.notification_traffic).apply {
            setTextViewText(R.id.notification_tx, formatSize(t.txTotalBytes + t.directTxTotalBytes))
            setTextViewText(R.id.notification_rx, formatSize(t.rxTotalBytes + t.directRxTotalBytes))
            setTextViewText(
                R.id.notification_tx_rate,
                formatSpeed(t.txRateBytesPerSecond + t.directTxRateBytesPerSecond),
            )
            setTextViewText(
                R.id.notification_rx_rate,
                formatSpeed(t.rxRateBytesPerSecond + t.directRxRateBytesPerSecond),
            )
        }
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

    private fun formatCompactText(state: TunnelState): String {
        if (state.status != TunnelStatus.Connected) return state.status.name
        val t = state.traffic
        val txSpeed = formatSpeed(t.txRateBytesPerSecond + t.directTxRateBytesPerSecond)
        val rxSpeed = formatSpeed(t.rxRateBytesPerSecond + t.directRxRateBytesPerSecond)
        return "↑$txSpeed ↓$rxSpeed"
    }

    private fun formatSize(bytes: Long): String {
        return Formatter.formatShortFileSize(context, bytes.coerceAtLeast(0L))
    }

    private fun formatSpeed(bytesPerSecond: Long): String {
        return formatSize(bytesPerSecond) + "/s"
    }
}
