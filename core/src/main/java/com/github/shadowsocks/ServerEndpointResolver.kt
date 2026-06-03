package com.github.shadowsocks

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.IDN
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

internal object ServerEndpointResolver {
    fun resolveForRuntime(context: Context, profileHost: String, remotePort: Int, chinaDns: String): String {
        return resolveForRuntime(
            profileHost = profileHost,
            remotePort = remotePort,
            chinaDns = chinaDns,
            allowIpv6 = hasUsableIpv6(context),
        )
    }

    fun resolveForRuntime(profileHost: String, remotePort: Int, chinaDns: String): String {
        return resolveForRuntime(profileHost, remotePort, chinaDns, allowIpv6 = true)
    }

    fun resolveForRuntime(profileHost: String, remotePort: Int, chinaDns: String, allowIpv6: Boolean): String {
        val host = normalizeHost(profileHost)
        literalAddress(host)?.let { address ->
            return formatEndpoint(address.hostAddress.orEmpty(), remotePort)
        }

        val dns = parseChinaDnsEndpoint(chinaDns)
        val resolved = resolveWithChinaDns(host, dns, allowIpv6)
            ?: throw IOException("Failed to resolve server host `$host` using China DNS ${dns.host}:${dns.port}.")
        return formatEndpoint(resolved.hostAddress.orEmpty(), remotePort)
    }

    private fun resolveWithChinaDns(host: String, dns: DnsEndpoint, allowIpv6: Boolean): InetAddress? {
        val dnsAddress = InetSocketAddress(InetAddress.getByName(dns.host), dns.port)
        queryDns(host, dnsAddress, DNS_TYPE_A)
            .firstOrNull { it is Inet4Address }
            ?.let { return it }
        if (!allowIpv6) return null
        return queryDns(host, dnsAddress, DNS_TYPE_AAAA).firstOrNull { it is Inet6Address }
    }

    private fun queryDns(host: String, dnsAddress: InetSocketAddress, type: Int): List<InetAddress> {
        val id = nextQueryId()
        val query = buildDnsQuery(id, host, type)
        DatagramSocket().use { socket ->
            socket.soTimeout = DNS_TIMEOUT_MILLIS
            socket.send(DatagramPacket(query, query.size, dnsAddress))
            val response = ByteArray(DNS_RESPONSE_MAX_SIZE)
            val packet = DatagramPacket(response, response.size)
            socket.receive(packet)
            val data = packet.data.copyOf(packet.length)
            if (data.size < DNS_HEADER_SIZE || readU16(data, 0) != id) return emptyList()
            return DnsPacket.answerAddresses(data).addresses
        }
    }

    private fun buildDnsQuery(id: Int, host: String, type: Int): ByteArray {
        val labels = IDN.toASCII(host.trim().trimEnd('.'), IDN.ALLOW_UNASSIGNED)
            .lowercase(Locale.US)
            .split('.')
            .filter(String::isNotBlank)
        require(labels.isNotEmpty()) { "Server host must not be empty." }
        require(labels.sumOf { it.length + 1 } + 1 <= DNS_NAME_MAX_SIZE) { "Server host is too long." }

        return buildList<Byte> {
            add(((id ushr 8) and 0xff).toByte())
            add((id and 0xff).toByte())
            add(0x01)
            add(0x00)
            add(0x00)
            add(0x01)
            add(0x00)
            add(0x00)
            add(0x00)
            add(0x00)
            add(0x00)
            add(0x00)
            labels.forEach { label ->
                val bytes = label.toByteArray(Charsets.US_ASCII)
                require(bytes.size in 1..DNS_LABEL_MAX_SIZE) { "Invalid server host label `$label`." }
                add(bytes.size.toByte())
                bytes.forEach(::add)
            }
            add(0x00)
            add(((type ushr 8) and 0xff).toByte())
            add((type and 0xff).toByte())
            add(0x00)
            add(0x01)
        }.toByteArray()
    }

    private fun normalizeHost(host: String): String {
        return host.trim()
            .removePrefix("[")
            .removeSuffix("]")
            .trim()
            .trimEnd('.')
    }

    private fun literalAddress(host: String): InetAddress? {
        if (host.matches(IPV4_LITERAL_REGEX)) return InetAddress.getByName(host)
        if (':' in host) return runCatching { InetAddress.getByName(host) as? Inet6Address }.getOrNull()
        return null
    }

    private fun formatEndpoint(host: String, port: Int): String {
        val formattedHost = if (':' in host && !host.startsWith("[")) "[$host]" else host
        return "$formattedHost:$port"
    }

    @SuppressLint("MissingPermission")
    private fun hasUsableIpv6(context: Context): Boolean {
        val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = connectivity.activeNetwork ?: return false
        val linkProperties = connectivity.getLinkProperties(network) ?: return false
        return linkProperties.linkAddresses.any { linkAddress ->
            val address = linkAddress.address
            address is Inet6Address &&
                !address.isAnyLocalAddress &&
                !address.isLoopbackAddress &&
                !address.isLinkLocalAddress
        }
    }

    private fun nextQueryId(): Int = queryId.updateAndGet { (it + 1) and 0xffff }.takeIf { it != 0 } ?: 1

    private fun readU16(packet: ByteArray, offset: Int): Int {
        if (packet.size - offset < 2) return 0
        return ((packet[offset].toInt() and 0xff) shl 8) or (packet[offset + 1].toInt() and 0xff)
    }

    private val queryId = AtomicInteger((System.nanoTime() and 0xffff).toInt())
    private val IPV4_LITERAL_REGEX = Regex("""\d{1,3}(?:\.\d{1,3}){3}""")
    private const val DNS_HEADER_SIZE = 12
    private const val DNS_LABEL_MAX_SIZE = 63
    private const val DNS_NAME_MAX_SIZE = 255
    private const val DNS_RESPONSE_MAX_SIZE = 1232
    private const val DNS_TIMEOUT_MILLIS = 1_500
    private const val DNS_TYPE_A = 1
    private const val DNS_TYPE_AAAA = 28
}
