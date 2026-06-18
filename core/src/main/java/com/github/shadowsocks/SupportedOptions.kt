package com.github.shadowsocks

import com.github.shadowsocks.core.route.RouteMode
import com.github.shadowsocks.core.protocol.RuntimeSupportCatalog

object SupportedOptions {
    val methods = listOf("none")
    val protocols = RuntimeSupportCatalog.supportedProtocols().toList()
    val obfs = listOf(
        "tls1.2_ticket_auth",
        "tls1.2_ticket_fastauth",
        "tls1.3_ticket_auth",
    )
    val routes = listOf(
        RouteMode.ALL_PROXY.value,
        RouteMode.BYPASS_PRIVATE.value,
        RouteMode.BYPASS_CN.value,
        RouteMode.PROXY_GFW.value,
        RouteMode.CUSTOM.value,
    )
}
