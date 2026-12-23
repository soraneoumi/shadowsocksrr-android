package com.github.shadowsocks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ProxiedLanTest {
    private fun cidrs(text: String) = ProxiedLan.parse(text).map(Ipv4Cidr::toCidrString)

    @Test
    fun readsAddressesAndCidrs() {
        assertEquals(listOf("192.168.1.201/32"), cidrs("192.168.1.201"))
        assertEquals(
            listOf("192.168.1.201/32", "10.0.0.0/24", "172.16.0.0/12", "100.64.0.1/32"),
            cidrs(" 192.168.1.201, 10.0.0.0/24\n172.16.0.0/12 100.64.0.1,"),
        )
        assertEquals(emptyList<String>(), cidrs("  "))
    }

    @Test
    fun clearsHostBitsAndDropsRepeatedEntries() {
        assertEquals(listOf("192.168.1.0/24"), cidrs("192.168.1.201/24,192.168.1.0/24"))
    }

    @Test
    fun refusesWhatIsNotALanAddress() {
        listOf(
            "8.8.8.8",
            "127.0.0.1",
            "0.0.0.0/0",
            "192.0.0.0/8",
            "192.168.1.256",
            "192.168.01.1",
            "192.168.1",
            "192.168.1.1/33",
            "192.168.1.1/",
            "fd00::1",
            "nas.lan",
            "192.168.1.1;192.168.1.2",
            "192.168.1.1,nas.lan",
        ).forEach { text ->
            assertThrows(text, IllegalArgumentException::class.java) { ProxiedLan.parse(text) }
        }
    }
}
