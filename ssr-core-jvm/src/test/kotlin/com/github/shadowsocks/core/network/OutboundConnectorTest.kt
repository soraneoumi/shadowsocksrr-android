package com.github.shadowsocks.core.network

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.charset.StandardCharsets

class OutboundConnectorTest {
    @Test
    fun `http connect connector sends CONNECT request`() = runBlocking {
        val proxyServer = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val connector = HttpConnectOutboundConnector(
            ProxyEndpoint(
                type = ProxyType.HTTP,
                host = "127.0.0.1",
                port = proxyServer.localPort,
            ),
        )

        val accepted = async(Dispatchers.IO) {
            proxyServer.accept().use { socket ->
                val reader = socket.getInputStream().bufferedReader(StandardCharsets.UTF_8)
                val request = reader.readLine()
                assertEquals("CONNECT example.com:443 HTTP/1.1", request)
                reader.readLine()
                reader.readLine()
                socket.getOutputStream().write("HTTP/1.1 200 Connection established\r\n\r\n".toByteArray(StandardCharsets.UTF_8))
                socket.getOutputStream().flush()
            }
        }

        connector.connect(java.net.InetSocketAddress.createUnresolved("example.com", 443)).use { socket ->
            assertTrue(socket.isConnected)
        }
        accepted.await()
        proxyServer.close()
    }

    @Test
    fun `socks4 connector sends socks4 connect`() = runBlocking {
        val proxyServer = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val connector = Socks4OutboundConnector(
            ProxyEndpoint(
                type = ProxyType.SOCKS4,
                host = "127.0.0.1",
                port = proxyServer.localPort,
            ),
        )

        val target = InetAddress.getByName("1.2.3.4")
        val accepted = async(Dispatchers.IO) {
            proxyServer.accept().use { socket ->
                val request = socket.getInputStream().readNBytes(9)
                assertEquals(0x04, request[0].toInt() and 0xff)
                assertEquals(0x01, request[1].toInt() and 0xff)
                assertEquals(8080, ((request[2].toInt() and 0xff) shl 8) or (request[3].toInt() and 0xff))
                assertTrue(request.copyOfRange(4, 8).contentEquals(target.address))
                socket.getOutputStream().write(byteArrayOf(0x00, 0x5a, 0, 0, 0, 0, 0, 0))
                socket.getOutputStream().flush()
            }
        }

        connector.connect(java.net.InetSocketAddress(target, 8080)).use { socket ->
            assertTrue(socket.isConnected)
        }
        accepted.await()
        proxyServer.close()
    }

    @Test
    fun `socks5 connector negotiates noauth and sends domain target`() = runBlocking {
        val proxyServer = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val connector = Socks5OutboundConnector(
            ProxyEndpoint(
                type = ProxyType.SOCKS5,
                host = "127.0.0.1",
                port = proxyServer.localPort,
            ),
        )

        val accepted = async(Dispatchers.IO) {
            proxyServer.accept().use { socket ->
                val input = socket.getInputStream()
                val output = socket.getOutputStream()
                val greeting = input.readNBytes(3)
                assertEquals(0x05, greeting[0].toInt() and 0xff)
                output.write(byteArrayOf(0x05, 0x00))
                output.flush()

                val head = input.readNBytes(5)
                assertEquals(0x05, head[0].toInt() and 0xff)
                assertEquals(0x01, head[1].toInt() and 0xff)
                assertEquals(0x03, head[3].toInt() and 0xff)
                val hostLength = head[4].toInt() and 0xff
                val host = String(input.readNBytes(hostLength), StandardCharsets.UTF_8)
                val portBytes = input.readNBytes(2)
                val port = ((portBytes[0].toInt() and 0xff) shl 8) or (portBytes[1].toInt() and 0xff)
                assertEquals("example.org", host)
                assertEquals(443, port)

                output.write(byteArrayOf(0x05, 0x00, 0x00, 0x01, 127, 0, 0, 1, 0x1f, (0x90).toByte()))
                output.flush()
            }
        }

        connector.connect(java.net.InetSocketAddress.createUnresolved("example.org", 443)).use { socket ->
            assertTrue(socket.isConnected)
        }
        accepted.await()
        proxyServer.close()
    }
}
