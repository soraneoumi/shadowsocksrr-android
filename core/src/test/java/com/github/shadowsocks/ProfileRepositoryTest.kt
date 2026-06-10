package com.github.shadowsocks

import com.github.shadowsocks.core.data.entity.ProfileEntity
import com.github.shadowsocks.core.route.RouteMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileRepositoryTest {
    @Test
    fun mergeImportedProfilesKeepsUserDnsForMatchingExistingProfile() {
        val existing = ProfileEntity(
            id = 7,
            name = "Old name",
            host = "Example.COM",
            remotePort = 443,
            password = "secret",
            method = "NONE",
            protocol = "AUTH_CHAIN_D",
            protocolParam = "proto",
            obfs = "TLS1.2_TICKET_AUTH",
            obfsParam = "obfs",
            urlGroup = "group-a",
            route = RouteMode.BYPASS_CN.value,
            dns = "1.1.1.1:53",
            chinaDns = "119.29.29.29:53",
            ipv6 = true,
        )
        val imported = ProfileEntity(
            name = "New name",
            host = "example.com",
            remotePort = 443,
            password = "secret",
            method = "none",
            protocol = "auth_chain_d",
            protocolParam = "proto",
            obfs = "tls1.2_ticket_auth",
            obfsParam = "obfs",
            urlGroup = "group-a",
            dns = "8.8.8.8:53",
            chinaDns = "223.5.5.5:53",
        )

        val merged = mergeImportedProfiles(
            existingProfiles = listOf(existing),
            decodedProfiles = listOf(imported),
            firstNewId = 8,
        )
        val refreshed = merged.importedProfiles.single()

        assertEquals(7, refreshed.id)
        assertEquals("New name", refreshed.name)
        assertEquals("1.1.1.1:53", refreshed.dns)
        assertEquals("119.29.29.29:53", refreshed.chinaDns)
        assertEquals(RouteMode.BYPASS_CN.value, refreshed.route)
        assertTrue(refreshed.ipv6)
        assertEquals(listOf(refreshed), merged.allProfiles)
        assertEquals(8, merged.nextId)
    }

    @Test
    fun importedProfileDoesNotInheritDnsFromDifferentServer() {
        val existing = ProfileEntity(
            id = 7,
            host = "example.com",
            remotePort = 443,
            password = "secret",
            method = "none",
            protocol = "auth_chain_d",
            obfs = "tls1.2_ticket_auth",
            dns = "1.1.1.1:53",
            chinaDns = "119.29.29.29:53",
        )
        val imported = existing.copy(
            id = 0,
            host = "example.org",
            dns = "8.8.8.8:53",
            chinaDns = "223.5.5.5:53",
        )
        val merged = mergeImportedProfiles(
            existingProfiles = listOf(existing),
            decodedProfiles = listOf(imported),
            firstNewId = 8,
        )
        val created = merged.importedProfiles.single()

        assertEquals(8, created.id)
        assertEquals("8.8.8.8:53", created.dns)
        assertEquals("223.5.5.5:53", created.chinaDns)
        assertEquals(listOf(existing, created), merged.allProfiles)
        assertEquals(9, merged.nextId)
    }
}
