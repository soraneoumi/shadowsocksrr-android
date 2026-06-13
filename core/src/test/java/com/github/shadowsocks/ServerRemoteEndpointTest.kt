package com.github.shadowsocks

import com.github.shadowsocks.core.data.entity.ProfileEntity
import org.junit.Assert.assertEquals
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
        )

        assertTrue(toml.contains("[dns]\n"))
        assertTrue(toml.contains("virtual_dns = \"172.19.0.2:53\""))
        assertTrue(toml.contains("remote = \"8.8.8.8:53\""))
        assertTrue(toml.contains("china = \"223.5.5.5:53\""))
        assertTrue(toml.contains("custom_acl_file = \"/tmp/runtime.acl\""))
    }
}
