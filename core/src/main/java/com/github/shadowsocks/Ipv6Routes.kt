package com.github.shadowsocks

import java.math.BigInteger
import java.net.Inet6Address
import java.net.InetAddress

internal data class Ipv6Cidr(
    private val network: BigInteger,
    val prefixLength: Int,
) {
    val start: BigInteger
        get() = network

    val end: BigInteger
        get() {
            val size = BigInteger.ONE.shiftLeft(128 - prefixLength)
            return start + size - BigInteger.ONE
        }

    fun contains(address: Inet6Address): Boolean = contains(ipv6ToBigInteger(address))

    fun contains(address: BigInteger): Boolean {
        if (prefixLength == 0) return true
        return address.shiftRight(128 - prefixLength) == network.shiftRight(128 - prefixLength)
    }

    fun toCidrString(): String = "${ipv6BigIntegerToString(network)}/$prefixLength"

    companion object {
        fun parse(cidr: String): Ipv6Cidr? {
            val parts = cidr.trim().split('/')
            if (parts.size != 2) return null
            val prefix = parts[1].toIntOrNull()?.coerceIn(0, 128) ?: return null
            val address = runCatching { InetAddress.getByName(parts[0]) as? Inet6Address }.getOrNull()
                ?: return null
            val value = ipv6ToBigInteger(address)
            val network = if (prefix == 0) {
                BigInteger.ZERO
            } else {
                value.shiftRight(128 - prefix).shiftLeft(128 - prefix)
            }
            return Ipv6Cidr(network, prefix)
        }

        fun fromRangeStart(start: BigInteger, prefixLength: Int): Ipv6Cidr {
            return Ipv6Cidr(start, prefixLength.coerceIn(0, 128))
        }
    }
}

internal class Ipv6PrefixTrie(cidrs: Iterable<Ipv6Cidr>) {
    private val root = Node()

    init {
        cidrs.forEach(::insert)
    }

    fun contains(address: Inet6Address): Boolean = contains(ipv6ToBigInteger(address))

    fun contains(address: BigInteger): Boolean {
        var node = root
        if (node.terminal) return true
        for (bitIndex in 127 downTo 0) {
            val bit = if (address.testBit(bitIndex)) 1 else 0
            node = node.children[bit] ?: return false
            if (node.terminal) return true
        }
        return false
    }

    private fun insert(cidr: Ipv6Cidr) {
        var node = root
        if (cidr.prefixLength == 0) {
            node.terminal = true
            node.children[0] = null
            node.children[1] = null
            return
        }
        val start = cidr.start
        for (bitIndex in 127 downTo 128 - cidr.prefixLength) {
            val bit = if (start.testBit(bitIndex)) 1 else 0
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

internal fun subtractIpv6Cidrs(base: Iterable<Ipv6Cidr>, excludes: Iterable<Ipv6Cidr>): List<Ipv6Cidr> {
    val sortedExcludes = excludes.sortedBy(Ipv6Cidr::start)
    return base.flatMap { cidr ->
        subtractRange(cidr.start, cidr.end, sortedExcludes).flatMap { range ->
            rangeToCidrs(range.start, range.end)
        }
    }
}

private fun subtractRange(
    startInclusive: BigInteger,
    endInclusive: BigInteger,
    excludes: List<Ipv6Cidr>,
): List<Ipv6Range> {
    var ranges = listOf(Ipv6Range(startInclusive, endInclusive))
    for (exclude in excludes) {
        if (ranges.isEmpty()) break
        if (exclude.end < ranges.first().start) continue
        if (exclude.start > ranges.last().end) break
        ranges = ranges.flatMap { range ->
            when {
                exclude.end < range.start || exclude.start > range.end -> listOf(range)
                else -> buildList {
                    if (exclude.start > range.start) add(Ipv6Range(range.start, exclude.start - BigInteger.ONE))
                    if (exclude.end < range.end) add(Ipv6Range(exclude.end + BigInteger.ONE, range.end))
                }
            }
        }
    }
    return ranges
}

private fun rangeToCidrs(startInclusive: BigInteger, endInclusive: BigInteger): List<Ipv6Cidr> {
    val cidrs = mutableListOf<Ipv6Cidr>()
    var start = startInclusive
    while (start <= endInclusive) {
        val remaining = endInclusive - start + BigInteger.ONE
        var blockSize = if (start == BigInteger.ZERO) {
            IPV6_SIZE
        } else {
            BigInteger.ONE.shiftLeft(start.lowestSetBit)
        }
        while (blockSize > remaining) blockSize = blockSize.shiftRight(1)
        val prefixLength = 128 - (blockSize.bitLength() - 1)
        cidrs += Ipv6Cidr.fromRangeStart(start, prefixLength)
        start += blockSize
    }
    return cidrs
}

private data class Ipv6Range(
    val start: BigInteger,
    val end: BigInteger,
)

internal val PUBLIC_IPV6_CIDRS = listOf(
    "2000::/3",
).mapNotNull(Ipv6Cidr::parse)

internal val PRIVATE_IPV6_CIDRS = listOf(
    "::/128",
    "::1/128",
    "fc00::/7",
    "fe80::/10",
    "ff00::/8",
).mapNotNull(Ipv6Cidr::parse)

internal fun ipv6ToBigInteger(address: Inet6Address): BigInteger {
    return BigInteger(1, address.address)
}

private fun ipv6BigIntegerToString(address: BigInteger): String {
    val bytes = address.toFixedIpv6Bytes()
    val hextets = IntArray(8) { index ->
        ((bytes[index * 2].toInt() and 0xff) shl 8) or (bytes[index * 2 + 1].toInt() and 0xff)
    }
    var bestStart = -1
    var bestLength = 0
    var index = 0
    while (index < hextets.size) {
        if (hextets[index] != 0) {
            index += 1
            continue
        }
        val start = index
        while (index < hextets.size && hextets[index] == 0) index += 1
        val length = index - start
        if (length > bestLength) {
            bestStart = start
            bestLength = length
        }
    }
    if (bestLength < 2) return hextets.joinToString(":") { it.toString(16) }

    val left = hextets
        .take(bestStart)
        .joinToString(":") { it.toString(16) }
    val right = hextets
        .drop(bestStart + bestLength)
        .joinToString(":") { it.toString(16) }
    return when {
        left.isEmpty() && right.isEmpty() -> "::"
        left.isEmpty() -> "::$right"
        right.isEmpty() -> "$left::"
        else -> "$left::$right"
    }
}

private fun BigInteger.toFixedIpv6Bytes(): ByteArray {
    val source = toByteArray()
    val output = ByteArray(16)
    val copyLength = minOf(source.size, output.size)
    System.arraycopy(source, source.size - copyLength, output, output.size - copyLength, copyLength)
    return output
}

private val IPV6_SIZE = BigInteger.ONE.shiftLeft(128)
