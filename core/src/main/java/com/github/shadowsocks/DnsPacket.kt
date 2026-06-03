package com.github.shadowsocks

import java.net.InetAddress

internal data class DnsQuestion(
    val name: String,
    val type: Int,
)

internal data class DnsAnswerAddresses(
    val addresses: List<InetAddress>,
    val ttlSeconds: Long,
)

internal object DnsPacket {
    fun question(packet: ByteArray): DnsQuestion? {
        if (packet.size < DNS_HEADER_SIZE) return null
        val questionCount = readU16(packet, 4)
        if (questionCount <= 0) return null
        val name = readName(packet, DNS_HEADER_SIZE) ?: return null
        var cursor = name.nextOffset
        if (packet.size - cursor < 4) return null
        val type = readU16(packet, cursor)
        return DnsQuestion(name.name, type)
    }

    fun answerAddresses(packet: ByteArray): DnsAnswerAddresses {
        if (packet.size < DNS_HEADER_SIZE) return DnsAnswerAddresses(emptyList(), DEFAULT_TTL_SECONDS)
        val questionCount = readU16(packet, 4)
        val answerCount = readU16(packet, 6)
        var cursor = DNS_HEADER_SIZE
        repeat(questionCount) {
            val name = readName(packet, cursor) ?: return DnsAnswerAddresses(emptyList(), DEFAULT_TTL_SECONDS)
            cursor = name.nextOffset + 4
            if (cursor > packet.size) return DnsAnswerAddresses(emptyList(), DEFAULT_TTL_SECONDS)
        }

        val addresses = mutableListOf<InetAddress>()
        var minTtl = Long.MAX_VALUE
        repeat(answerCount) {
            val name = readName(packet, cursor) ?: return DnsAnswerAddresses(addresses, minTtl.normalizedTtl())
            cursor = name.nextOffset
            if (packet.size - cursor < 10) return DnsAnswerAddresses(addresses, minTtl.normalizedTtl())
            val type = readU16(packet, cursor)
            val klass = readU16(packet, cursor + 2)
            val ttl = readU32(packet, cursor + 4)
            val dataLength = readU16(packet, cursor + 8)
            cursor += 10
            if (packet.size - cursor < dataLength) return DnsAnswerAddresses(addresses, minTtl.normalizedTtl())

            if (klass == DNS_CLASS_IN) {
                when {
                    type == DNS_TYPE_A && dataLength == 4 -> {
                        addresses += InetAddress.getByAddress(packet.copyOfRange(cursor, cursor + 4))
                        minTtl = minOf(minTtl, ttl)
                    }
                    type == DNS_TYPE_AAAA && dataLength == 16 -> {
                        addresses += InetAddress.getByAddress(packet.copyOfRange(cursor, cursor + 16))
                        minTtl = minOf(minTtl, ttl)
                    }
                }
            }
            cursor += dataLength
        }
        return DnsAnswerAddresses(addresses, minTtl.normalizedTtl())
    }

    private fun readName(packet: ByteArray, startOffset: Int): NameRead? {
        if (startOffset !in packet.indices) return null
        val labels = mutableListOf<String>()
        var cursor = startOffset
        var nextOffset = -1
        var jumps = 0

        while (true) {
            if (cursor !in packet.indices) return null
            val length = packet[cursor].toInt() and 0xff
            when {
                length == 0 -> {
                    if (nextOffset < 0) nextOffset = cursor + 1
                    return NameRead(labels.joinToString("."), nextOffset)
                }
                length and 0xc0 == 0xc0 -> {
                    if (packet.size - cursor < 2) return null
                    val pointer = ((length and 0x3f) shl 8) or (packet[cursor + 1].toInt() and 0xff)
                    if (pointer !in packet.indices || ++jumps > MAX_NAME_POINTER_JUMPS) return null
                    if (nextOffset < 0) nextOffset = cursor + 2
                    cursor = pointer
                }
                length and 0xc0 != 0 -> return null
                else -> {
                    cursor += 1
                    if (packet.size - cursor < length) return null
                    labels += packet.copyOfRange(cursor, cursor + length).toString(Charsets.UTF_8)
                    cursor += length
                }
            }
        }
    }

    private fun readU16(packet: ByteArray, offset: Int): Int {
        if (packet.size - offset < 2) return 0
        return ((packet[offset].toInt() and 0xff) shl 8) or (packet[offset + 1].toInt() and 0xff)
    }

    private fun readU32(packet: ByteArray, offset: Int): Long {
        if (packet.size - offset < 4) return 0
        return ((packet[offset].toLong() and 0xffL) shl 24) or
            ((packet[offset + 1].toLong() and 0xffL) shl 16) or
            ((packet[offset + 2].toLong() and 0xffL) shl 8) or
            (packet[offset + 3].toLong() and 0xffL)
    }

    private fun Long.normalizedTtl(): Long {
        return takeUnless { it == Long.MAX_VALUE || it <= 0 } ?: DEFAULT_TTL_SECONDS
    }

    private data class NameRead(
        val name: String,
        val nextOffset: Int,
    )

    private const val DNS_HEADER_SIZE = 12
    private const val DNS_CLASS_IN = 1
    private const val DNS_TYPE_A = 1
    private const val DNS_TYPE_AAAA = 28
    private const val DEFAULT_TTL_SECONDS = 60L
    private const val MAX_NAME_POINTER_JUMPS = 16
}
