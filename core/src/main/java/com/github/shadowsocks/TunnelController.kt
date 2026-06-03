package com.github.shadowsocks

import android.app.Activity
import android.content.Context
import android.net.VpnService
import android.os.SystemClock
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class TunnelController(
    private val profileRepository: ProfileRepository,
) {
    private val stateFlow = MutableStateFlow(TunnelState())
    val state: StateFlow<TunnelState> = stateFlow.asStateFlow()
    private var lastStartRequestAt = 0L

    fun currentProfile() = profileRepository.currentProfile.value

    fun startFromUi(activity: Activity) {
        reconcileWithService()
        if (!canStart()) return
        if (VpnService.prepare(activity) != null) {
            activity.startActivity(ShadowsocksRunnerActivity.intent(activity))
            return
        }
        startPreparedTunnel(activity)
    }

    fun startPreparedTunnel(context: Context) {
        reconcileWithService()
        if (!canStart()) return
        if (VpnService.prepare(context) != null) {
            updateState(TunnelState(status = TunnelStatus.Error, message = "VPN permission is required."))
            return
        }
        lastStartRequestAt = SystemClock.elapsedRealtime()
        updateState(
            TunnelState(
                status = TunnelStatus.Connecting,
                message = "Starting embedded SSR runtime",
                localPort = currentProfile().localPort,
            ),
        )
        runCatching {
            ContextCompat.startForegroundService(context, ShadowsocksVpnService.intent(context, ShadowsocksVpnService.ACTION_START))
        }.onFailure { error ->
            updateState(
                TunnelState(
                    status = TunnelStatus.Error,
                    message = error.message ?: "Failed to start VPN service.",
                    localPort = currentProfile().localPort,
                ),
            )
        }
    }

    fun stop(context: Context) {
        reconcileWithService()
        if (stateFlow.value.status == TunnelStatus.Idle) return
        updateState(TunnelState(status = TunnelStatus.Stopping, message = "Stopping embedded SSR runtime"))
        val stopIntent = ShadowsocksVpnService.intent(context, ShadowsocksVpnService.ACTION_STOP)
        val stopDelivered = runCatching { context.startService(stopIntent) }.isSuccess
        if (!stopDelivered && !ShadowsocksVpnService.hasActiveRuntime()) {
            updateState(TunnelState())
        }
    }

    fun updateState(newState: TunnelState) {
        stateFlow.value = newState
    }

    fun reconcileWithService() {
        val current = stateFlow.value
        val serviceState = ShadowsocksVpnService.currentPublishedState()
        when (serviceState.status) {
            TunnelStatus.Connecting,
            TunnelStatus.Connected,
            TunnelStatus.Stopping,
            -> {
                if (current != serviceState) updateState(serviceState)
                return
            }
            TunnelStatus.Error -> {
                if (current.status != TunnelStatus.Error) updateState(serviceState)
                return
            }
            TunnelStatus.Idle -> Unit
        }

        val status = current.status
        if (status == TunnelStatus.Idle || status == TunnelStatus.Error) return
        if (status == TunnelStatus.Connecting && isFreshStartRequest()) return
        updateState(TunnelState())
    }

    private fun canStart(): Boolean {
        return when (stateFlow.value.status) {
            TunnelStatus.Connecting,
            TunnelStatus.Connected,
            TunnelStatus.Stopping,
            -> false
            else -> true
        }
    }

    private fun isFreshStartRequest(): Boolean {
        return SystemClock.elapsedRealtime() - lastStartRequestAt < START_REQUEST_GRACE_MILLIS
    }

    private companion object {
        const val START_REQUEST_GRACE_MILLIS = 10_000L
    }
}
