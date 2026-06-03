package com.github.shadowsocks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.Inet6Address
import java.net.InetAddress

class Ipv6RoutesTest {
    @Test
    fun prefixTrieMatchesContainingCidr() {
        val trie = Ipv6PrefixTrie(listOfNotNull(Ipv6Cidr.parse("240e::/20")))

        assertTrue(trie.contains(InetAddress.getByName("240e:abc::1") as Inet6Address))
        assertFalse(trie.contains(InetAddress.getByName("2606:4700::1111") as Inet6Address))
    }

    @Test
    fun subtractIpv6CidrsBuildsMinimalComplement() {
        val routes = subtractIpv6Cidrs(
            base = listOfNotNull(Ipv6Cidr.parse("2000::/3")),
            excludes = listOfNotNull(Ipv6Cidr.parse("2000::/4")),
        ).map(Ipv6Cidr::toCidrString)

        assertEquals(listOf("3000::/4"), routes)
    }

    @Test
    fun subtractIpv6CidrsSplitsAroundMiddleExclusion() {
        val routes = subtractIpv6Cidrs(
            base = listOfNotNull(Ipv6Cidr.parse("2001:db8::/126")),
            excludes = listOfNotNull(Ipv6Cidr.parse("2001:db8::1/128")),
        ).map(Ipv6Cidr::toCidrString)

        assertEquals(listOf("2001:db8::/128", "2001:db8::2/127"), routes)
    }
}
