package com.github.shadowsocks.nativebridge

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Tun2SocksRunnerTest {
    @Test
    fun hevConfigUsesSocksEndpointAndTunnelAddresses() {
        val config = buildHevSocks5TunnelConfig(
            Tun2SocksConfig(
                socksServerAddress = "127.0.0.1:1080",
                mtu = 1500,
                enableUdpRelay = true,
                inet6Address = "fdfe:dcba:9876::1/126",
            ),
        )

        assertContains(config, "tunnel:")
        assertContains(config, "  mtu: 1500")
        assertContains(config, "  ipv4: 172.19.0.1")
        assertContains(config, "  ipv6: 'fdfe:dcba:9876::1'")
        assertContains(config, "socks5:")
        assertContains(config, "  address: '127.0.0.1'")
        assertContains(config, "  port: 1080")
        assertContains(config, "  udp: 'udp'")
        assertContains(config, "  task-stack-size: 2162688")
        assertContains(config, "  tcp-buffer-size: 2097152")
        assertContains(config, "  log-level: error")
        assertFalse("DNS must stay on the SOCKS5 UDP path, not hev mapdns:\n$config", config.contains("mapdns:"))
    }

    @Test
    fun hevConfigQuotesSocksHost() {
        val config = buildHevSocks5TunnelConfig(
            Tun2SocksConfig(
                socksServerAddress = "localhost:1080",
            ),
        )

        assertContains(config, "  address: 'localhost'")
    }

    @Test(expected = IllegalArgumentException::class)
    fun hevConfigRejectsDisabledUdpRelay() {
        buildHevSocks5TunnelConfig(
            Tun2SocksConfig(
                socksServerAddress = "127.0.0.1:1080",
                enableUdpRelay = false,
            ),
        )
    }

    private fun assertContains(actual: String, expected: String) {
        assertTrue("Missing '$expected' in:\n$actual", actual.contains(expected))
    }
}
