package com.github.shadowsocks

import com.github.shadowsocks.core.runtime.TrafficSnapshot

enum class TunnelStatus {
    Idle,
    Connecting,
    Connected,
    Stopping,
    Error,
}

data class TunnelState(
    val status: TunnelStatus = TunnelStatus.Idle,
    val message: String? = null,
    val localPort: Int? = null,
    val traffic: TrafficSnapshot = TrafficSnapshot(),
)
