package com.github.shadowsocks

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

/**
 * Woken through the trigger of [NetworkAutoSwitch] when mobile data becomes a
 * foreground network. That also happens when another app asks for mobile data
 * while Wi-Fi stays the default, so this checks which network is in use now.
 *
 * Android 12 and later bar starting a foreground service from the background.
 * AOSP exempts apps that hold VPN consent, which this start depends on, but the
 * documented exemption list does not include that case. Excluding the app from
 * battery optimization is a documented exemption. If the start is refused, the
 * tunnel controller records the failure as its error state.
 */
class NetworkAutoSwitchReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        AppServices.initialize(context.applicationContext as Application)
        if (!AppServices.appSettingsStore.readNetworkAutoSwitchBlocking()) return
        if (!isMobileDataInUse(context)) return
        AppServices.tunnelController.startPreparedTunnel(context)
    }

    private fun isMobileDataInUse(context: Context): Boolean {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val network = connectivity.activeNetwork ?: return false
        val capabilities = connectivity.getNetworkCapabilities(network) ?: return false
        // When a VPN, ours or another app's, already carries the traffic, it
        // is the active network here, and the switch leaves it alone.
        return capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
            !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
    }
}
