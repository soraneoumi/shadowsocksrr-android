package com.github.shadowsocks

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class ServerEndpointResolverTest {
    @Test
    fun keepsIpv4LiteralWithoutDnsLookup() {
        val endpoint = ServerEndpointResolver.resolveForRuntime(
            profileHost = "203.0.113.8",
            remotePort = 443,
            chinaDns = "invalid-dns-host:53",
        )

        assertEquals("203.0.113.8:443", endpoint)
    }

    @Test
    fun keepsIpv6LiteralWithoutDnsLookup() {
        val endpoint = ServerEndpointResolver.resolveForRuntime(
            profileHost = "[2001:db8::8]",
            remotePort = 443,
            chinaDns = "invalid-dns-host:53",
        )

        assertEquals("[2001:db8:0:0:0:0:0:8]:443", endpoint)
    }

    @Test
    fun resolvesDomainWithChinaDnsBeforePassingToRuntime() {
        val dns = FakeDnsServer("ddns.example.com", byteArrayOf(198.toByte(), 51, 100, 9)).start()

        val endpoint = try {
            ServerEndpointResolver.resolveForRuntime(
                profileHost = "ddns.example.com",
                remotePort = 443,
                chinaDns = "127.0.0.1:${dns.port}",
                allowIpv6 = false,
            )
        } finally {
            dns.close()
        }

        assertEquals("198.51.100.9:443", endpoint)
        val question = dns.questions.poll(1, TimeUnit.SECONDS)
        assertNotNull(question)
        assertEquals(DnsQuestion("ddns.example.com", 1), question)
    }

    @Test
    fun doesNotUseIpv6DnsAnswerWhenIpv6IsUnavailable() {
        val dns = FakeDnsServer(
            expectedName = "ipv6-only.example.com",
            ipv4Address = null,
            ipv6Address = byteArrayOf(
                0x20, 0x01, 0x0d, 0xb8.toByte(), 0, 0, 0, 0,
                0, 0, 0, 0, 0, 0, 0, 9,
            ),
            maxQueries = 2,
        ).start()

        try {
            runCatching {
                ServerEndpointResolver.resolveForRuntime(
                    profileHost = "ipv6-only.example.com",
                    remotePort = 443,
                    chinaDns = "127.0.0.1:${dns.port}",
                    allowIpv6 = false,
                )
            }
            assertEquals(listOf(DnsQuestion("ipv6-only.example.com", 1)), dns.drainQuestions())
        } finally {
            dns.close()
        }
    }

    private class FakeDnsServer(
        private val expectedName: String,
        private val ipv4Address: ByteArray?,
        private val ipv6Address: ByteArray? = null,
        private val maxQueries: Int = 1,
    ) : AutoCloseable {
        private lateinit var socket: DatagramSocket
        val questions = LinkedBlockingQueue<DnsQuestion>()
        val port: Int get() = socket.localPort

        fun start(): FakeDnsServer {
            socket = DatagramSocket(0, InetAddress.getByName("127.0.0.1"))
            thread(start = true, isDaemon = true, name = "fake-china-dns") {
                val buffer = ByteArray(512)
                repeat(maxQueries) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    socket.receive(packet)
                    val query = packet.data.copyOf(packet.length)
                    val question = DnsPacket.question(query)
                    question?.let(questions::offer)
                    val response = when (question?.type) {
                        1 -> buildDnsResponse(query, expectedName, 1, ipv4Address)
                        28 -> buildDnsResponse(query, expectedName, 28, ipv6Address)
                        else -> buildDnsResponse(query, expectedName, 1, null)
                    }
                    socket.send(DatagramPacket(response, response.size, packet.address, packet.port))
                }
            }
            return this
        }

        fun drainQuestions(): List<DnsQuestion> {
            Thread.sleep(250)
            return buildList {
                while (true) {
                    add(questions.poll() ?: break)
                }
            }
        }

        override fun close() {
            socket.close()
        }
    }
}

private fun buildDnsResponse(query: ByteArray, expectedName: String, type: Int, address: ByteArray?): ByteArray {
    val questionEnd = query.size
    val hasAddress = address != null
    return buildList<Byte> {
        add(query[0])
        add(query[1])
        add(0x81.toByte())
        add(0x80.toByte())
        add(0x00)
        add(0x01)
        add(0x00)
        add(if (hasAddress) 0x01 else 0x00)
        add(0x00)
        add(0x00)
        add(0x00)
        add(0x00)
        addAll(query.copyOfRange(12, questionEnd).asList())
        if (address != null) {
            add(0xc0.toByte())
            add(0x0c)
            add(((type ushr 8) and 0xff).toByte())
            add((type and 0xff).toByte())
            add(0x00)
            add(0x01)
            add(0x00)
            add(0x00)
            add(0x00)
            add(0x3c)
            add(((address.size ushr 8) and 0xff).toByte())
            add((address.size and 0xff).toByte())
            address.forEach(::add)
        }
    }.toByteArray().also {
        check(DnsPacket.question(query)?.name == expectedName)
    }
}
