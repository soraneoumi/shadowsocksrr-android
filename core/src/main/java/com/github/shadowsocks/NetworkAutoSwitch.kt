package com.github.shadowsocks

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Starts the tunnel when mobile data becomes the network in use. The running
 * tunnel stops itself when Wi-Fi takes over; see [ShadowsocksVpnService].
 *
 * Android has no per-network VPN rules, and a callback registered in code dies
 * with the process. So this hands the system a PendingIntent: the system keeps
 * the request and wakes [NetworkAutoSwitchReceiver] even when the app is not
 * running. The system only reports a network that newly matches the request,
 * never a loss, which is why the stop side lives in the VPN service, whose
 * process is alive whenever there is a tunnel to stop.
 */
object NetworkAutoSwitch {
    /** The trigger needs NET_CAPABILITY_FOREGROUND, which became public in Android 9. */
    @get:ChecksSdkIntAtLeast(api = Build.VERSION_CODES.P)
    val isSupported: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // A toggle and the start-up restore each read or write the setting and
    // then register or remove the trigger. One at a time, so that a quick
    // on-off cannot leave the trigger registered with the setting off.
    private val registrationLock = Mutex()

    /**
     * Saves the setting, then registers or removes the trigger. The save comes
     * first because registering fires the receiver at once when mobile data is
     * already in use, and the receiver reads the saved value.
     */
    @RequiresApi(Build.VERSION_CODES.P)
    fun setEnabled(context: Context, enabled: Boolean) {
        val appContext = context.applicationContext
        scope.launch {
            registrationLock.withLock {
                AppServices.appSettingsStore.setNetworkAutoSwitch(enabled)
                if (enabled) {
                    register(appContext)
                } else {
                    existingTrigger(appContext)?.let { unregister(appContext, it) }
                }
            }
        }
    }

    /**
     * Runs on every process start and puts the trigger back if the system
     * dropped it, as a reboot does. A trigger that is still registered is left
     * alone: registering again fires at once on mobile data and would restart a
     * tunnel that the user stopped.
     *
     * The system keeps a PendingIntent only while something holds it. Here only
     * the connectivity service does, so finding the PendingIntent means that
     * the trigger is still registered.
     */
    fun restore(context: Context) {
        if (!isSupported) return
        val appContext = context.applicationContext
        scope.launch {
            registrationLock.withLock {
                val enabled = AppServices.appSettingsStore.readNetworkAutoSwitch()
                val existing = existingTrigger(appContext)
                when {
                    enabled && existing == null -> register(appContext)
                    !enabled && existing != null -> unregister(appContext, existing)
                }
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private fun register(context: Context) {
        // Immutable: the receiver reads the current network itself, so it does
        // not need the extras that the system would fill in.
        val trigger = PendingIntent.getBroadcast(context, 0, triggerIntent(context), PendingIntent.FLAG_IMMUTABLE)
        context.getSystemService(ConnectivityManager::class.java)
            .registerNetworkCallback(mobileDataRequest(), trigger)
    }

    private fun unregister(context: Context, trigger: PendingIntent) {
        context.getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(trigger)
        // Removes the PendingIntent itself, so that existingTrigger() stops finding it.
        trigger.cancel()
    }

    private fun existingTrigger(context: Context): PendingIntent? {
        return PendingIntent.getBroadcast(
            context,
            0,
            triggerIntent(context),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun triggerIntent(context: Context) = Intent(context, NetworkAutoSwitchReceiver::class.java)

    /**
     * Matches mobile data only while it is a foreground network. On many
     * devices mobile data stays connected behind Wi-Fi as a background network
     * ("mobile data always active"), and becomes foreground when it takes over
     * as the default. Without this capability the request would already match
     * the background network, so it would not fire again when Wi-Fi drops.
     */
    @RequiresApi(Build.VERSION_CODES.P)
    private fun mobileDataRequest(): NetworkRequest {
        return NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_FOREGROUND)
            .build()
    }
}
