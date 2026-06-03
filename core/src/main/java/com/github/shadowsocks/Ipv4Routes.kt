package com.github.shadowsocks

import java.net.Inet4Address
import java.net.InetAddress

internal data class Ipv4Cidr(
    private val network: Int,
    val prefixLength: Int,
) {
    val start: Long
        get() = ipv4IntToLong(network)

    val end: Long
        get() {
            val size = if (prefixLength == 0) IPV4_SIZE else 1L shl (32 - prefixLength)
            return start + size - 1
        }

    fun contains(address: Inet4Address): Boolean = contains(ipv4ToInt(address))

    fun contains(address: Int): Boolean {
        val mask = if (prefixLength == 0) 0 else -0x1 shl (32 - prefixLength)
        return (address and mask) == (network and mask)
    }

    fun toCidrString(): String = "${ipv4IntToString(network)}/$prefixLength"

    companion object {
        fun parse(cidr: String): Ipv4Cidr? {
            val parts = cidr.trim().split('/')
            if (parts.size != 2) return null
            val prefix = parts[1].toIntOrNull()?.coerceIn(0, 32) ?: return null
            val address = runCatching { InetAddress.getByName(parts[0]) as? Inet4Address }.getOrNull()
                ?: return null
            val mask = if (prefix == 0) 0 else -0x1 shl (32 - prefix)
            return Ipv4Cidr(ipv4ToInt(address) and mask, prefix)
        }

        fun fromRangeStart(start: Long, prefixLength: Int): Ipv4Cidr {
            return Ipv4Cidr(start.toInt(), prefixLength.coerceIn(0, 32))
        }
    }
}

internal class Ipv4PrefixTrie(cidrs: Iterable<Ipv4Cidr>) {
    private val root = Node()

    init {
        cidrs.forEach(::insert)
    }

    fun contains(address: Inet4Address): Boolean = contains(ipv4ToInt(address))

    fun contains(address: Int): Boolean {
        var node = root
        if (node.terminal) return true
        for (bitIndex in 31 downTo 0) {
            val bit = (address ushr bitIndex) and 1
            node = node.children[bit] ?: return false
            if (node.terminal) return true
        }
        return false
    }

    private fun insert(cidr: Ipv4Cidr) {
        var node = root
        if (cidr.prefixLength == 0) {
            node.terminal = true
            node.children[0] = null
            node.children[1] = null
            return
        }
        val start = cidr.start.toInt()
        for (bitIndex in 31 downTo 32 - cidr.prefixLength) {
            val bit = (start ushr bitIndex) and 1
            val next = node.children[bit] ?: Node().also { node.children[bit] = it }
            node = next
        }
        node.terminal = true
        node.children[0] = null
        node.children[1] = null
    }

    private class Node {
        var terminal: Boolean = false
        val children = arrayOfNulls<Node>(2)
    }
}

internal fun subtractIpv4Cidrs(base: Iterable<Ipv4Cidr>, excludes: Iterable<Ipv4Cidr>): List<Ipv4Cidr> {
    val sortedExcludes = excludes.sortedBy(Ipv4Cidr::start)
    return base.flatMap { cidr ->
        subtractRange(cidr.start, cidr.end, sortedExcludes).flatMap { range ->
            rangeToCidrs(range.start, range.end)
        }
    }
}

private fun subtractRange(
    startInclusive: Long,
    endInclusive: Long,
    excludes: List<Ipv4Cidr>,
): List<Ipv4Range> {
    var ranges = listOf(Ipv4Range(startInclusive, endInclusive))
    for (exclude in excludes) {
        if (ranges.isEmpty()) break
        if (exclude.end < ranges.first().start) continue
        if (exclude.start > ranges.last().end) break
        ranges = ranges.flatMap { range ->
            when {
                exclude.end < range.start || exclude.start > range.end -> listOf(range)
                else -> buildList {
                    if (exclude.start > range.start) add(Ipv4Range(range.start, exclude.start - 1))
                    if (exclude.end < range.end) add(Ipv4Range(exclude.end + 1, range.end))
                }
            }
        }
    }
    return ranges
}

private fun rangeToCidrs(startInclusive: Long, endInclusive: Long): List<Ipv4Cidr> {
    val cidrs = mutableListOf<Ipv4Cidr>()
    var start = startInclusive
    while (start <= endInclusive) {
        val remaining = endInclusive - start + 1
        var blockSize = if (start == 0L) IPV4_SIZE else java.lang.Long.lowestOneBit(start)
        while (blockSize > remaining) blockSize = blockSize ushr 1
        val prefixLength = 32 - log2(blockSize)
        cidrs += Ipv4Cidr.fromRangeStart(start, prefixLength)
        start += blockSize
    }
    return cidrs
}

private data class Ipv4Range(
    val start: Long,
    val end: Long,
)

internal val NON_PUBLIC_IPV4_CIDRS = listOf(
    "0.0.0.0/8",
    "10.0.0.0/8",
    "100.64.0.0/10",
    "127.0.0.0/8",
    "169.254.0.0/16",
    "172.16.0.0/12",
    "192.0.0.0/24",
    "192.0.2.0/24",
    "192.88.99.0/24",
    "192.168.0.0/16",
    "198.18.0.0/15",
    "198.51.100.0/24",
    "203.0.113.0/24",
    "224.0.0.0/4",
    "240.0.0.0/4",
).mapNotNull(Ipv4Cidr::parse)

internal val PUBLIC_IPV4_CIDRS = subtractIpv4Cidrs(
    base = listOf("0.0.0.0/0").mapNotNull(Ipv4Cidr::parse),
    excludes = NON_PUBLIC_IPV4_CIDRS,
)

internal fun ipv4ToInt(address: Inet4Address): Int {
    val bytes = address.address
    return ((bytes[0].toInt() and 0xff) shl 24) or
        ((bytes[1].toInt() and 0xff) shl 16) or
        ((bytes[2].toInt() and 0xff) shl 8) or
        (bytes[3].toInt() and 0xff)
}

private fun ipv4IntToLong(address: Int): Long = address.toLong() and 0xffff_ffffL

private fun ipv4IntToString(address: Int): String {
    return listOf(
        (address ushr 24) and 0xff,
        (address ushr 16) and 0xff,
        (address ushr 8) and 0xff,
        address and 0xff,
    ).joinToString(".")
}

private fun log2(value: Long): Int {
    return Long.SIZE_BITS - 1 - java.lang.Long.numberOfLeadingZeros(value)
}

private const val IPV4_SIZE = 1L shl 32
