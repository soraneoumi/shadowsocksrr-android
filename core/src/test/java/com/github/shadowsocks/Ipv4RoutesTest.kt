package com.github.shadowsocks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class Ipv4RoutesTest {
    @Test
    fun prefixTrieMatchesContainingCidr() {
        val trie = Ipv4PrefixTrie(listOfNotNull(Ipv4Cidr.parse("1.2.0.0/16")))

        assertTrue(trie.contains(InetAddress.getByName("1.2.3.4") as java.net.Inet4Address))
        assertFalse(trie.contains(InetAddress.getByName("1.3.3.4") as java.net.Inet4Address))
    }

    @Test
    fun subtractIpv4CidrsBuildsMinimalComplement() {
        val routes = subtractIpv4Cidrs(
            base = listOfNotNull(Ipv4Cidr.parse("1.0.0.0/8")),
            excludes = listOfNotNull(Ipv4Cidr.parse("1.0.0.0/9")),
        ).map(Ipv4Cidr::toCidrString)

        assertEquals(listOf("1.128.0.0/9"), routes)
    }

    @Test
    fun subtractIpv4CidrsSplitsAroundMiddleExclusion() {
        val routes = subtractIpv4Cidrs(
            base = listOfNotNull(Ipv4Cidr.parse("10.0.0.0/30")),
            excludes = listOfNotNull(Ipv4Cidr.parse("10.0.0.1/32")),
        ).map(Ipv4Cidr::toCidrString)

        assertEquals(listOf("10.0.0.0/32", "10.0.0.2/31"), routes)
    }

    @Test
    fun publicIpv4RoutesCoverPublicAddressesOnly() {
        val trie = Ipv4PrefixTrie(PUBLIC_IPV4_CIDRS)

        assertTrue(trie.contains(InetAddress.getByName("8.8.8.8") as java.net.Inet4Address))
        assertFalse(trie.contains(InetAddress.getByName("10.0.0.1") as java.net.Inet4Address))
        assertFalse(trie.contains(InetAddress.getByName("172.16.0.1") as java.net.Inet4Address))
        assertFalse(trie.contains(InetAddress.getByName("192.168.0.1") as java.net.Inet4Address))
        assertFalse(trie.contains(InetAddress.getByName("100.64.0.1") as java.net.Inet4Address))
        assertFalse(trie.contains(InetAddress.getByName("198.51.100.1") as java.net.Inet4Address))
    }
}
