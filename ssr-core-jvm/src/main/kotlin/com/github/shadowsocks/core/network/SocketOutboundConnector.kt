package com.github.shadowsocks.core.network

import java.net.InetSocketAddress
import java.net.Socket

class SocketOutboundConnector(
    private val socketProtector: SocketProtector? = null,
) : OutboundConnector {
    override fun connect(target: InetSocketAddress): Socket {
        return Socket().apply {
            tcpNoDelay = true
            keepAlive = true
            require(socketProtector?.protect(this) != false) { "Failed to protect direct socket from VPN loop." }
            connect(target, CONNECT_TIMEOUT_MILLIS)
        }
    }
}

private const val CONNECT_TIMEOUT_MILLIS = 10_000
