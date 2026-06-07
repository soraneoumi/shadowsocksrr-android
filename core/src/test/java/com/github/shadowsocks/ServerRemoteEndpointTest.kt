package com.github.shadowsocks

import com.github.shadowsocks.core.data.entity.ProfileEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class ServerRemoteEndpointTest {
    @Test
    fun keepsDomainHostForRuntimeResolution() {
        val endpoint = ProfileEntity(
            host = "ddns.example.com",
            remotePort = 443,
        ).toServerRemoteEndpoint()

        assertEquals("ddns.example.com:443", endpoint)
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
}
