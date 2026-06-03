package com.github.shadowsocks.core.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
            ),
            RuntimeSupportCatalog.supportedProtocols(),
        )
        assertEquals(
            setOf(
                "tls1.2_ticket_auth",
                "tls1.2_ticket_fastauth",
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
}
