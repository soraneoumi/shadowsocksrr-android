package com.github.shadowsocks.core.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KariCredentialTest {
    private val pskId = "0123456789abcdef"
    private val psk = "ab".repeat(32)

    @Test
    fun `parses psk id and psk and lowercases hex`() {
        val parsed = KariCredential.parse(" ${pskId.uppercase()}:${psk.uppercase()} ")

        assertEquals(KariCredential(pskId, psk), parsed)
    }

    @Test
    fun `rejects anything that is not sixteen hex a colon and sixty four hex`() {
        listOf(
            "",
            pskId,
            psk,
            "$pskId$psk",
            "$pskId:${psk.dropLast(1)}",
            "${pskId.dropLast(1)}:$psk",
            "$pskId:${psk}0",
            "${pskId}g:${psk.drop(1)}",
            "$pskId:$psk:",
        ).forEach { param ->
            assertNull(param, KariCredential.parse(param))
        }
    }

    @Test
    fun `recognises the protocol name case insensitively`() {
        assertTrue(KariCredential.isKari("kari_klwe_sha256"))
        assertTrue(KariCredential.isKari(" KARI_KLWE_SHA256 "))
        assertFalse(KariCredential.isKari("auth_akarin_spec_a_v2"))
    }
}
