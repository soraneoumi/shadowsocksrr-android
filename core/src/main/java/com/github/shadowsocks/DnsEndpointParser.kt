package com.github.shadowsocks

internal data class DnsEndpoint(
    val host: String,
    val port: Int,
)

private const val DEFAULT_DNS_PORT = 53

internal fun parsePrimaryDnsEndpoint(dnsList: String): DnsEndpoint {
    return parseFirstDnsEndpoint(dnsList)
}

internal fun parseChinaDnsEndpoint(dnsList: String): DnsEndpoint {
    return parseFirstDnsEndpoint(dnsList)
}

private fun parseFirstDnsEndpoint(dnsList: String): DnsEndpoint {
    val candidate = dnsList
        .split(',')
        .asSequence()
        .map(String::trim)
        .firstOrNull(String::isNotBlank)
        ?: throw IllegalArgumentException("DNS endpoint must not be blank")
    return parseDnsEndpoint(candidate)
}

private fun parseDnsEndpoint(candidate: String): DnsEndpoint {
    val trimmed = candidate.trim()
    require(trimmed.isNotBlank()) { "DNS endpoint must not be blank" }

    if (trimmed.startsWith("[")) {
        val closingIndex = trimmed.indexOf(']')
        if (closingIndex >= 0) {
            val host = trimmed.substring(1, closingIndex)
            require(host.isNotBlank()) { "DNS host must not be blank" }
            val port = trimmed.substring(closingIndex + 1)
                .removePrefix(":")
                .toIntOrNull()
                ?: DEFAULT_DNS_PORT
            return DnsEndpoint(host, port)
        }
        val host = trimmed.removePrefix("[").removeSuffix("]")
        require(host.isNotBlank()) { "DNS host must not be blank" }
        return DnsEndpoint(host, DEFAULT_DNS_PORT)
    }

    return when (trimmed.count { it == ':' }) {
        0 -> DnsEndpoint(trimmed, DEFAULT_DNS_PORT)
        1 -> DnsEndpoint(
            host = trimmed.substringBefore(':').also {
                require(it.isNotBlank()) { "DNS host must not be blank" }
            },
            port = trimmed.substringAfter(':', DEFAULT_DNS_PORT.toString()).toIntOrNull()
                ?: DEFAULT_DNS_PORT,
        )
        else -> DnsEndpoint(trimmed, DEFAULT_DNS_PORT)
    }
}
