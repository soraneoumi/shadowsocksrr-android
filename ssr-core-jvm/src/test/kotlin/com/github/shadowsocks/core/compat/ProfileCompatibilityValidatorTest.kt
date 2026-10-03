package com.github.shadowsocks.core.compat

import com.github.shadowsocks.core.data.entity.ProfileEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileCompatibilityValidatorTest {
    private val validator = ProfileCompatibilityValidator()

    @Test
    fun `validation errors reject removed protocols and obfs`() {
        val errors = validator.validationErrors(
            ProfileEntity(
                host = "127.0.0.1",
                password = "secret",
                protocol = "origin",
                obfs = "plain",
                method = "none",
            ),
        )

        assertEquals(
            listOf(
                "Protocol origin is not supported in this build.",
                "Obfs plain is not supported in this build.",
            ),
            errors,
        )
    }

    @Test
    fun `basic validation errors reject local ports that leave no dns relay room`() {
        val errors = validator.basicValidationErrors(
            ProfileEntity(
                host = "127.0.0.1",
                password = "secret",
                localPort = ProfileCompatibilityValidator.MAX_LOCAL_PORT + 1,
            ),
        )

        assertEquals(
            listOf("Local port must be within 1025..${ProfileCompatibilityValidator.MAX_LOCAL_PORT}."),
            errors,
        )
    }

    @Test
    fun `validation errors accept phase one supported profiles`() {
        val errors = validator.validationErrors(
            ProfileEntity(
                host = "127.0.0.1",
                password = "secret",
                protocol = "auth_chain_d",
                obfs = "tls1.2_ticket_auth",
                method = "none",
            ),
        )

        assertTrue(errors.isEmpty())
    }

    @Test
    fun `validation errors accept tls13 ticket auth with akarin v2`() {
        val errors = validator.validationErrors(
            ProfileEntity(
                host = "127.0.0.1",
                password = "secret",
                protocol = "auth_akarin_spec_a_v2",
                obfs = "tls1.3_ticket_auth",
                method = "none",
            ),
        )

        assertTrue(errors.isEmpty())
    }

    @Test
    fun `validation errors accept kari klwe sha256 with a psk credential`() {
        val errors = validator.validationErrors(
            ProfileEntity(
                host = "127.0.0.1",
                password = "obfs-key",
                protocol = "kari_klwe_sha256",
                protocolParam = "0123456789abcdef:" + "ab".repeat(32),
                obfs = "tls1.3_ticket_auth",
                method = "none",
            ),
        )

        assertTrue(errors.isEmpty())
    }

    @Test
    fun `validation errors reject kari klwe sha256 without a well formed credential`() {
        val errors = validator.validationErrors(
            ProfileEntity(
                host = "127.0.0.1",
                password = "obfs-key",
                protocol = "kari_klwe_sha256",
                protocolParam = "64",
                obfs = "tls1.2_ticket_auth",
                method = "none",
            ),
        )

        assertEquals(
            listOf("kari_klwe_sha256 needs the protocol param psk_id:psk (16 hex chars, a colon, 64 hex chars)."),
            errors,
        )
    }
}
