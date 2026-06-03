package com.github.shadowsocks

internal data class DnsEndpoint(
    val host: String,
    val port: Int,
)

private const val DEFAULT_PRIMARY_DNS_HOST = "8.8.8.8"
private const val DEFAULT_CHINA_DNS_HOST = "223.5.5.5"
private const val DEFAULT_DNS_PORT = 53

internal fun parsePrimaryDnsEndpoint(dnsList: String): DnsEndpoint {
    return parseFirstDnsEndpoint(dnsList, DEFAULT_PRIMARY_DNS_HOST, DEFAULT_DNS_PORT)
}

internal fun parseChinaDnsEndpoint(dnsList: String): DnsEndpoint {
    return parseFirstDnsEndpoint(dnsList, DEFAULT_CHINA_DNS_HOST, DEFAULT_DNS_PORT)
}

private fun parseFirstDnsEndpoint(
    dnsList: String,
    defaultHost: String,
    defaultPort: Int,
): DnsEndpoint {
    val candidate = dnsList
        .split(',')
        .asSequence()
        .map(String::trim)
        .firstOrNull(String::isNotBlank)
        .orEmpty()
    return parseDnsEndpoint(candidate, defaultHost, defaultPort)
}

private fun parseDnsEndpoint(candidate: String, defaultHost: String, defaultPort: Int): DnsEndpoint {
    val trimmed = candidate.trim()
    if (trimmed.isBlank()) return DnsEndpoint(defaultHost, defaultPort)

    if (trimmed.startsWith("[")) {
        val closingIndex = trimmed.indexOf(']')
        if (closingIndex >= 0) {
            val host = trimmed.substring(1, closingIndex).ifBlank { defaultHost }
            val port = trimmed.substring(closingIndex + 1)
                .removePrefix(":")
                .toIntOrNull()
                ?: defaultPort
            return DnsEndpoint(host, port)
        }
        return DnsEndpoint(trimmed.removePrefix("[").removeSuffix("]").ifBlank { defaultHost }, defaultPort)
    }

    return when (trimmed.count { it == ':' }) {
        0 -> DnsEndpoint(trimmed, defaultPort)
        1 -> DnsEndpoint(
            host = trimmed.substringBefore(':').ifBlank { defaultHost },
            port = trimmed.substringAfter(':', defaultPort.toString()).toIntOrNull() ?: defaultPort,
        )
        else -> DnsEndpoint(trimmed, defaultPort)
    }
}
