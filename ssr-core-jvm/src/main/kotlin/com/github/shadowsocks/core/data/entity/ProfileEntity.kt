package com.github.shadowsocks.core.data.entity

import com.github.shadowsocks.core.compat.ProfileCompatibilityValidator
import com.github.shadowsocks.core.route.RouteMode
import java.util.Locale

data class ProfileEntity(
    val id: Int = 0,
    val name: String = "Untitled",
    val host: String = "",
    val localPort: Int = 1080,
    val remotePort: Int = 8388,
    val password: String = "",
    val protocol: String = "auth_chain_d",
    val protocolParam: String = "",
    val obfs: String = "tls1.2_ticket_auth",
    val obfsParam: String = "",
    val method: String = "none",
    val route: String = RouteMode.ALL_PROXY.value,
    val proxyApps: Boolean = false,
    val bypass: Boolean = false,
    val udpdns: Boolean = true,
    val udp0Rtt: Boolean = false,
    val urlGroup: String = "",
    val dns: String = "8.8.8.8:53",
    val chinaDns: String = "223.5.5.5:53",
    val ipv6: Boolean = false,
    val individual: String = "",
    val tx: Long = 0,
    val rx: Long = 0,
    val elapsed: Long = 0,
    val date: String? = null,
    val userOrder: Long = 0,
    val auth: Boolean = false,
) {
    fun isRustCompatible(validator: ProfileCompatibilityValidator = ProfileCompatibilityValidator()): Boolean {
        return validator.isRustCompatible(this)
    }

    fun toSsrUri(): String {
        val passwordPart = SsrUrlCodec.encodeUrlSafe(password)
        val obfsParamPart = SsrUrlCodec.encodeQueryValue(obfsParam)
        val protocolParamPart = SsrUrlCodec.encodeQueryValue(protocolParam)
        val remarksPart = SsrUrlCodec.encodeQueryValue(name)
        val groupPart = SsrUrlCodec.encodeQueryValue(urlGroup)
        val encodedHost = if (':' in host && !host.startsWith("[") && !host.endsWith("]")) "[$host]" else host
        val raw = buildString {
            append(encodedHost)
            append(':')
            append(remotePort)
            append(':')
            append(protocol.lowercase(Locale.ENGLISH))
            append(':')
            append(method.lowercase(Locale.ENGLISH))
            append(':')
            append(obfs.lowercase(Locale.ENGLISH))
            append(':')
            append(passwordPart)
            append("/?obfsparam=")
            append(obfsParamPart)
            append("&protoparam=")
            append(protocolParamPart)
            append("&remarks=")
            append(remarksPart)
            append("&group=")
            append(groupPart)
        }
        return "ssr://${SsrUrlCodec.encodeUrlSafe(raw)}"
    }
}
