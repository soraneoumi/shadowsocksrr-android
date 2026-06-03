package com.github.shadowsocks

import org.junit.Assert.assertEquals
import org.junit.Test

class DnsEndpointParserTest {
    @Test
    fun parsesBracketedIpv6AddressWithPort() {
        val endpoint = parsePrimaryDnsEndpoint("[2001:4860:4860::8888]:53")

        assertEquals("2001:4860:4860::8888", endpoint.host)
        assertEquals(53, endpoint.port)
    }

    @Test
    fun preservesUnbracketedIpv6AddressAsHostWithDefaultPort() {
        val endpoint = parsePrimaryDnsEndpoint("2001:4860:4860::8888")

        assertEquals("2001:4860:4860::8888", endpoint.host)
        assertEquals(53, endpoint.port)
    }

    @Test
    fun fallsBackToDefaultDnsWhenListIsBlank() {
        val endpoint = parsePrimaryDnsEndpoint(" , ")

        assertEquals("8.8.8.8", endpoint.host)
        assertEquals(53, endpoint.port)
    }

    @Test
    fun fallsBackToChinaDnsDefaultWhenChinaDnsListIsBlank() {
        val endpoint = parseChinaDnsEndpoint(" , ")

        assertEquals("223.5.5.5", endpoint.host)
        assertEquals(53, endpoint.port)
    }
}
