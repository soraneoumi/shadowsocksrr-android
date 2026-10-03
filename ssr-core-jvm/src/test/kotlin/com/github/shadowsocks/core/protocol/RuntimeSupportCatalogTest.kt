package com.github.shadowsocks.core.protocol

import com.github.shadowsocks.core.data.entity.ProfileEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeSupportCatalogTest {
    @Test
    fun `supported options expose rust local runtime`() {
        assertEquals(
            setOf(
                "auth_chain_d",
                "auth_chain_e",
                "auth_chain_f",
                "auth_akarin_rand",
                "auth_akarin_spec_a",
                "auth_akarin_spec_a_v2",
                "auth_akarin_spec_time_v2",
                "kari_klwe_sha256",
            ),
            RuntimeSupportCatalog.supportedProtocols(),
        )
        assertEquals(
            setOf(
                "tls1.2_ticket_auth",
                "tls1.2_ticket_fastauth",
                "tls1.3_ticket_auth",
            ),
            RuntimeSupportCatalog.supportedObfs(),
        )

        listOf("origin", "verify_deflate", "auth_sha1_v4", "auth_chain_a").forEach { protocol ->
            assertFalse(RuntimeSupportCatalog.isProtocolImplemented(protocol))
        }
        listOf("plain", "random_head", "http_simple", "http_post").forEach { obfs ->
            assertFalse(RuntimeSupportCatalog.isObfsImplemented(obfs))
        }
    }

    @Test
    fun `tls13 ticket auth is implemented for rust targeted profiles`() {
        val profile = ProfileEntity(
            host = "127.0.0.1",
            password = "secret",
            protocol = "auth_akarin_spec_a_v2",
            obfs = "tls1.3_ticket_auth",
            method = "none",
        )

        assertTrue(RuntimeSupportCatalog.isObfsImplemented("tls1.3_ticket_auth"))
        assertTrue(RuntimeSupportCatalog.isRustTargeted(profile))
        assertTrue(RuntimeSupportCatalog.runtimeCompatibilityErrors(profile).isEmpty())
    }

    @Test
    fun `kari klwe sha256 is implemented over every supported obfs`() {
        RuntimeSupportCatalog.supportedObfs().forEach { obfs ->
            val profile = ProfileEntity(
                host = "127.0.0.1",
                password = "obfs-key",
                protocol = "kari_klwe_sha256",
                protocolParam = "0123456789abcdef:" + "ab".repeat(32),
                obfs = obfs,
                method = "none",
            )
            assertTrue(RuntimeSupportCatalog.isRustTargeted(profile))
            assertTrue(RuntimeSupportCatalog.runtimeCompatibilityErrors(profile).isEmpty())
        }
    }
}
