package com.github.shadowsocks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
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
    fun rejectsBlankOverrideInsteadOfInventingAnAndroidDefault() {
        assertThrows(IllegalArgumentException::class.java) {
            parsePrimaryDnsEndpoint(" , ")
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseChinaDnsEndpoint(" , ")
        }
    }
}
