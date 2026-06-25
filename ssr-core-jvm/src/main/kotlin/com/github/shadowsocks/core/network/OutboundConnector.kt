package com.github.shadowsocks.core.network

import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.InetAddress
import java.net.Socket
import java.nio.charset.StandardCharsets

interface OutboundConnector {
    fun connect(target: InetSocketAddress): Socket
}

interface SocketProtector {
    fun protect(socket: Socket): Boolean
    fun protect(socket: DatagramSocket): Boolean
}

data class ProxyEndpoint(
    val type: ProxyType,
    val host: String,
    val port: Int,
    val username: String = "",
    val password: String = "",
)

enum class ProxyType {
    HTTP,
    SOCKS4,
    SOCKS5,
}

class HttpConnectOutboundConnector(
    private val proxy: ProxyEndpoint,
    private val socketProtector: SocketProtector? = null,
) : OutboundConnector {
    private val direct = SocketOutboundConnector(socketProtector)

    override fun connect(target: InetSocketAddress): Socket {
        val socket = direct.connect(InetSocketAddress(proxy.host, proxy.port))
        val authHeader = if (proxy.username.isNotBlank() || proxy.password.isNotBlank()) {
            val token = java.util.Base64.getEncoder().encodeToString("${proxy.username}:${proxy.password}".toByteArray(StandardCharsets.UTF_8))
            "Proxy-Authorization: Basic $token\r\n"
        } else {
            ""
        }
        val host = target.hostString
        val request = buildString {
            append("CONNECT $host:${target.port} HTTP/1.1\r\n")
            append("Host: $host:${target.port}\r\n")
            append(authHeader)
            append("Connection: keep-alive\r\n\r\n")
        }
        socket.getOutputStream().write(request.toByteArray(StandardCharsets.UTF_8))
        socket.getOutputStream().flush()
        val statusLine = socket.getInputStream().readHttpStatusLine()
        require(statusLine.contains(" 200 ")) { "HTTP CONNECT failed: $statusLine" }
        socket.getInputStream().consumeHttpHeaders()
        return socket
    }
}

class Socks4OutboundConnector(
    private val proxy: ProxyEndpoint,
    private val socketProtector: SocketProtector? = null,
) : OutboundConnector {
    private val direct = SocketOutboundConnector(socketProtector)

    override fun connect(target: InetSocketAddress): Socket {
        val address = target.address ?: InetAddress.getByName(target.hostString)
        require(address.address.size == 4) { "SOCKS4 requires an IPv4 target address." }
        val socket = direct.connect(InetSocketAddress(proxy.host, proxy.port))
        val request = ByteArray(9).apply {
            this[0] = 0x04
            this[1] = 0x01
            this[2] = ((target.port ushr 8) and 0xff).toByte()
            this[3] = (target.port and 0xff).toByte()
            address.address.copyInto(this, destinationOffset = 4)
            this[8] = 0x00
        }
        socket.getOutputStream().write(request)
        socket.getOutputStream().flush()
        val reply = socket.getInputStream().readExactBytes(8)
        require(reply[1].toInt() == 0x5a) { "SOCKS4 connect failed." }
        return socket
    }
}

class Socks5OutboundConnector(
    private val proxy: ProxyEndpoint,
    private val socketProtector: SocketProtector? = null,
) : OutboundConnector {
    private val direct = SocketOutboundConnector(socketProtector)

    override fun connect(target: InetSocketAddress): Socket {
        val socket = direct.connect(InetSocketAddress(proxy.host, proxy.port))
        val input = socket.getInputStream()
        val output = socket.getOutputStream()

        val methods = mutableListOf<Byte>(0x00)
        val authRequired = proxy.username.isNotBlank() || proxy.password.isNotBlank()
        if (authRequired) methods += 0x02
        output.write(byteArrayOf(0x05, methods.size.toByte()) + methods.toByteArray())
        output.flush()

        val greeting = input.readExactBytes(2)
        require(greeting[0].toInt() == 0x05) { "Invalid SOCKS5 greeting." }
        when (greeting[1].toInt() and 0xff) {
            0x00 -> Unit
            0x02 -> performSocks5PasswordAuth(input, output)
            else -> error("Unsupported SOCKS5 authentication method.")
        }

        val addressBytes = encodeSocksAddress(target)
        output.write(byteArrayOf(0x05, 0x01, 0x00) + addressBytes)
        output.flush()

        val head = input.readExactBytes(4)
        require(head[1].toInt() == 0x00) { "SOCKS5 connect failed." }
        val atyp = head[3].toInt() and 0xff
        val skip = when (atyp) {
            0x01 -> 4 + 2
            0x03 -> (input.readExactBytes(1).first().toInt() and 0xff) + 2
            0x04 -> 16 + 2
            else -> error("Unsupported SOCKS5 address type: $atyp")
        }
        input.readExactBytes(skip)
        return socket
    }

    private fun performSocks5PasswordAuth(input: InputStream, output: OutputStream) {
        val username = proxy.username.toByteArray(StandardCharsets.UTF_8)
        val password = proxy.password.toByteArray(StandardCharsets.UTF_8)
        require(username.size <= 255 && password.size <= 255) { "SOCKS5 credentials are too long." }
        output.write(byteArrayOf(0x01, username.size.toByte()) + username + byteArrayOf(password.size.toByte()) + password)
        output.flush()
        val reply = input.readExactBytes(2)
        require(reply[1].toInt() == 0x00) { "SOCKS5 username/password authentication failed." }
    }
}

private fun encodeSocksAddress(target: InetSocketAddress): ByteArray {
    val address = target.address
    if (address != null) {
        val bytes = address.address
        val atyp = if (bytes.size == 4) 0x01.toByte() else 0x04.toByte()
        return byteArrayOf(atyp) + bytes + byteArrayOf(((target.port ushr 8) and 0xff).toByte(), (target.port and 0xff).toByte())
    }
    val hostBytes = target.hostString.toByteArray(StandardCharsets.UTF_8)
    require(hostBytes.size <= 255) { "SOCKS5 target host is too long." }
    return byteArrayOf(0x03, hostBytes.size.toByte()) + hostBytes + byteArrayOf(((target.port ushr 8) and 0xff).toByte(), (target.port and 0xff).toByte())
}

private fun InputStream.readHttpStatusLine(): String {
    val line = StringBuilder()
    while (true) {
        val next = read()
        require(next >= 0) { "Unexpected EOF while waiting for HTTP CONNECT response." }
        if (next == '\n'.code) break
        if (next != '\r'.code) line.append(next.toChar())
    }
    return line.toString()
}

private fun InputStream.consumeHttpHeaders() {
    val line = StringBuilder()
    while (true) {
        val next = read()
        require(next >= 0) { "Unexpected EOF while reading HTTP CONNECT headers." }
        if (next == '\n'.code) {
            if (line.isEmpty()) return
            line.clear()
            continue
        }
        if (next != '\r'.code) line.append(next.toChar())
    }
}

private fun InputStream.readExactBytes(size: Int): ByteArray {
    require(size >= 0) { "Read size must be non-negative." }
    val bytes = ByteArray(size)
    var offset = 0
    while (offset < size) {
        val read = read(bytes, offset, size - offset)
        require(read >= 0) { "Unexpected EOF while reading proxy response." }
        offset += read
    }
    return bytes
}
