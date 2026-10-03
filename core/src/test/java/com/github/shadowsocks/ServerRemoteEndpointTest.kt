package com.github.shadowsocks

import com.github.shadowsocks.core.data.entity.ProfileEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ServerRemoteEndpointTest {
    @Test
    fun keepsDomainHostForRuntimeResolution() {
        val endpoint = ProfileEntity(
            host = "example.com",
            remotePort = 443,
        ).toServerRemoteEndpoint()

        assertEquals("example.com:443", endpoint)
    }

    @Test
    fun keepsIpv4Literal() {
        val endpoint = ProfileEntity(
            host = "203.0.113.8",
            remotePort = 8388,
        ).toServerRemoteEndpoint()

        assertEquals("203.0.113.8:8388", endpoint)
    }

    @Test
    fun wrapsIpv6Literal() {
        val endpoint = ProfileEntity(
            host = "2001:db8::8",
            remotePort = 8388,
        ).toServerRemoteEndpoint()

        assertEquals("[2001:db8::8]:8388", endpoint)
    }

    @Test
    fun keepsWrappedIpv6Literal() {
        val endpoint = ProfileEntity(
            host = "[2001:db8::8]",
            remotePort = 8388,
        ).toServerRemoteEndpoint()

        assertEquals("[2001:db8::8]:8388", endpoint)
    }

    @Test
    fun runtimeTomlCarriesRemoteAndChinaDnsForUdpDnsSplit() {
        val toml = ProfileEntity(
            localPort = 1080,
            host = "example.com",
            remotePort = 443,
            dns = "8.8.8.8:53",
            chinaDns = "223.5.5.5:53",
        ).toSsrrLocalToml(
            serverRemote = "example.com:443",
            controlSocketPath = "/tmp/control.sock",
            protectSocketPath = "/tmp/protect.sock",
            customAclFile = File("/tmp/runtime.acl"),
            vpnMtu = 1500,
            tunFdSocketPath = "/tmp/tun.sock",
        )

        assertTrue(toml.contains("[dns]\n"))
        assertTrue(toml.contains("udp_packet_size = 1500"))
        assertTrue(toml.contains("virtual_dns = \"172.19.0.2:53\""))
        assertTrue(toml.contains("remote = \"8.8.8.8:53\""))
        assertTrue(toml.contains("china = \"223.5.5.5:53\""))
        assertTrue(toml.contains("custom_acl_file = \"/tmp/runtime.acl\""))
    }

    @Test
    fun runtimeTomlOmitsDnsOverridesWhenProfileInheritsCoreDefaults() {
        val toml = ProfileEntity(
            localPort = 1080,
            host = "example.com",
            remotePort = 443,
        ).toSsrrLocalToml(
            serverRemote = "example.com:443",
            controlSocketPath = "/tmp/control.sock",
            protectSocketPath = "/tmp/protect.sock",
            customAclFile = null,
            vpnMtu = 1500,
            tunFdSocketPath = "/tmp/tun.sock",
        )

        val dnsToml = toml.substringAfter("[dns]\n")
        assertTrue(dnsToml.contains("virtual_dns = \"172.19.0.2:53\""))
        assertFalse(dnsToml.lineSequence().any { it.startsWith("remote = ") })
        assertFalse(dnsToml.lineSequence().any { it.startsWith("china = ") })
    }

    @Test
    fun runtimeTomlUsesLargeVpnMtuForMaximumUdpPacketSize() {
        val toml = ProfileEntity(
            localPort = 1080,
            host = "example.com",
            remotePort = 443,
        ).toSsrrLocalToml(
            serverRemote = "example.com:443",
            controlSocketPath = "/tmp/control.sock",
            protectSocketPath = "/tmp/protect.sock",
            customAclFile = null,
            vpnMtu = 9000,
            tunFdSocketPath = "/tmp/tun.sock",
        )

        assertTrue(toml.contains("udp_packet_size = 9000"))
    }

    @Test
    fun runtimeTomlIncludesTunSection() {
        val toml = ProfileEntity(
            localPort = 1080,
            host = "example.com",
            remotePort = 443,
        ).toSsrrLocalToml(
            serverRemote = "example.com:443",
            controlSocketPath = "/tmp/control.sock",
            protectSocketPath = "/tmp/protect.sock",
            customAclFile = null,
            vpnMtu = 9000,
            tunFdSocketPath = "/tmp/tun-1080.sock",
        )

        assertTrue(toml.contains("[tun]\n"))
        assertTrue(toml.contains("fd_path = \"/tmp/tun-1080.sock\""))
        assertTrue(toml.contains("mtu = 9000"))
        assertTrue(toml.contains("shards = 3"))
    }

    @Test
    fun runtimeTomlEnablesTls13UdpResume0Rtt() {
        val toml = ProfileEntity(
            localPort = 1080,
            host = "example.com",
            remotePort = 443,
            obfs = "tls1.3_ticket_auth",
            udp0Rtt = true,
        ).toSsrrLocalToml(
            serverRemote = "example.com:443",
            controlSocketPath = "/tmp/control.sock",
            protectSocketPath = "/tmp/protect.sock",
            customAclFile = null,
            vpnMtu = 1500,
            tunFdSocketPath = "/tmp/tun.sock",
        )

        assertTrue(toml.contains("[obfs.udp]\n"))
        assertTrue(toml.contains("enabled = true"))
        assertTrue(toml.contains("resume_0rtt = true"))
    }

    @Test
    fun runtimeTomlCarriesTheKariCredentialInItsOwnTable() {
        val toml = ProfileEntity(
            localPort = 1080,
            host = "example.com",
            remotePort = 443,
            password = "obfs-key",
            protocol = "kari_klwe_sha256",
            protocolParam = "0123456789ABCDEF:" + "AB".repeat(32),
            obfs = "tls1.3_ticket_auth",
        ).toSsrrLocalToml(
            serverRemote = "example.com:443",
            controlSocketPath = "/tmp/control.sock",
            protectSocketPath = "/tmp/protect.sock",
            customAclFile = null,
            vpnMtu = 1500,
            tunFdSocketPath = "/tmp/tun.sock",
        )

        assertTrue(toml.contains("method = \"kari_klwe_sha256\""))
        assertTrue(toml.contains("password = \"obfs-key\""))
        assertFalse(toml.lineSequence().any { it.startsWith("protocol_param = ") })
        val kariTable = toml.substringAfter("[protocol.kari]\n").substringBefore("\n\n")
        assertEquals(
            "psk_id = \"0123456789abcdef\"\npsk = \"${"ab".repeat(32)}\"",
            kariTable,
        )
        assertTrue(toml.indexOf("[protocol.kari]") > toml.indexOf("udp_packet_size = 1500"))
        assertTrue(toml.indexOf("[dns]") > toml.indexOf("[protocol.kari]"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun runtimeTomlRefusesAKariProfileWithoutACredential() {
        ProfileEntity(
            localPort = 1080,
            host = "example.com",
            remotePort = 443,
            protocol = "kari_klwe_sha256",
            protocolParam = "",
        ).toSsrrLocalToml(
            serverRemote = "example.com:443",
            controlSocketPath = "/tmp/control.sock",
            protectSocketPath = "/tmp/protect.sock",
            customAclFile = null,
            vpnMtu = 1500,
            tunFdSocketPath = "/tmp/tun.sock",
        )
    }
}
