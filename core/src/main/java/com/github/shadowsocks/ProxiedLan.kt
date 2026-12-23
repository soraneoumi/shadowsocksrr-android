package com.github.shadowsocks

/**
 * LAN addresses that go through the proxy although the route mode sends the
 * LAN direct: a service in the server's own network has a private address
 * that means another machine, or nothing, in the network the phone is in.
 */
internal object ProxiedLan {
    private const val OCTET = """(?:25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)"""
    private val ENTRY = Regex("""($OCTET(?:\.$OCTET){3})(?:/(3[0-2]|[12]?\d))?""")
    private val SEPARATOR = Regex("""[,\s]+""")

    /** The private ranges and the shared range 100.64.0.0/10, which VPN networks use. */
    private val LAN_RANGES = listOf(
        "10.0.0.0/8",
        "100.64.0.0/10",
        "172.16.0.0/12",
        "192.168.0.0/16",
    ).mapNotNull(Ipv4Cidr::parse)

    /**
     * Reads addresses and CIDRs separated by commas or white space.
     *
     * @throws IllegalArgumentException if an entry is not an IPv4 address or
     * CIDR inside the LAN ranges.
     */
    fun parse(text: String): List<Ipv4Cidr> {
        return text.split(SEPARATOR)
            .filter(String::isNotEmpty)
            .map(::parseEntry)
            .distinct()
    }

    private fun parseEntry(entry: String): Ipv4Cidr {
        val cidr = ENTRY.matchEntire(entry)?.destructured?.let { (address, prefix) ->
            Ipv4Cidr.parse("$address/${prefix.ifEmpty { "32" }}")
        }
        require(cidr != null && LAN_RANGES.any { it.start <= cidr.start && cidr.end <= it.end }) {
            "\"$entry\" is not a LAN IPv4 address or CIDR."
        }
        return cidr
    }
}
