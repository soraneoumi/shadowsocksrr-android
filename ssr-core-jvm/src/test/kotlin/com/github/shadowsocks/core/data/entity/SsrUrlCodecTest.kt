package com.github.shadowsocks.core.data.entity

import java.nio.charset.StandardCharsets
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SsrUrlCodecTest {
    @Test
    fun `decodes bracketed ipv6 ssr uri`() {
        val profile = SsrUrlCodec.decodeProfiles(
            "ssr://" + SsrUrlCodec.encodeUrlSafe(
                "[2001:db8::1]:8388:auth_chain_d:none:tls1.2_ticket_auth:${SsrUrlCodec.encodeUrlSafe("secret")}/?remarks=${SsrUrlCodec.encodeUrlSafe("ipv6")}",
            ),
        ).single()

        assertEquals("2001:db8::1", profile.host)
        assertEquals(8388, profile.remotePort)
        assertEquals("auth_chain_d", profile.protocol)
        assertEquals("none", profile.method)
        assertEquals("tls1.2_ticket_auth", profile.obfs)
        assertEquals("secret", profile.password)
        assertEquals("ipv6", profile.name)
    }

    @Test
    fun `encodes ipv6 host with brackets for round trip`() {
        val profile = ProfileEntity(
            host = "2001:db8::9",
            remotePort = 443,
            password = "secret",
            method = "none",
            protocol = "auth_chain_d",
            obfs = "tls1.2_ticket_auth",
            name = "ipv6-roundtrip",
        )

        val encoded = profile.toSsrUri()
        assertTrue(encoded.startsWith("ssr://"))

        val decoded = SsrUrlCodec.decodeProfiles(encoded).single()
        assertEquals("2001:db8::9", decoded.host)
        assertEquals(443, decoded.remotePort)
        assertEquals("secret", decoded.password)
        assertEquals("ipv6-roundtrip", decoded.name)
    }

    @Test
    fun `share uri round trips query fields with url reserved characters`() {
        val profile = ProfileEntity(
            host = "share.example.com",
            remotePort = 8388,
            password = "secret",
            method = "none",
            protocol = "auth_chain_d",
            obfs = "tls1.2_ticket_auth",
            name = "A+B 100%",
            urlGroup = "team+A%beta",
            protocolParam = "proto+param%keep",
            obfsParam = "obfs+param%keep",
        )

        val decoded = SsrUrlCodec.decodeProfiles(profile.toSsrUri()).single()

        assertEquals(profile.name, decoded.name)
        assertEquals(profile.urlGroup, decoded.urlGroup)
        assertEquals(profile.protocolParam, decoded.protocolParam)
        assertEquals(profile.obfsParam, decoded.obfsParam)
    }

    @Test
    fun `decode profiles accepts standard base64 outer payload`() {
        val host = findStandardBase64Host()
        val raw = "$host:8388:auth_chain_d:none:tls1.2_ticket_auth:YWJj/?remarks=fn5-"
        val encoded = Base64.getEncoder()
            .withoutPadding()
            .encodeToString(raw.toByteArray(StandardCharsets.UTF_8))

        assertTrue(encoded.any { it == '+' || it == '/' })

        val decoded = SsrUrlCodec.decodeProfiles("ssr://$encoded").single()
        assertEquals(host, decoded.host)
        assertEquals("abc", decoded.password)
        assertEquals("~~~", decoded.name)
    }

    @Test
    fun `decode profiles accepts standard base64 query payloads`() {
        val remarks = findStandardBase64String('/') ?: findStandardBase64String('+') ?: error("Failed to build standard base64 query payload.")
        val remarksPayload = Base64.getEncoder()
            .withoutPadding()
            .encodeToString(remarks.toByteArray(StandardCharsets.UTF_8))
        val encoded = SsrUrlCodec.encodeUrlSafe(
            "query.example.com:8388:auth_chain_d:none:tls1.2_ticket_auth:${SsrUrlCodec.encodeUrlSafe("secret")}/?remarks=$remarksPayload",
        )

        assertTrue(remarksPayload.any { it == '+' || it == '/' })

        val decoded = SsrUrlCodec.decodeProfiles("ssr://$encoded").single()
        assertEquals(remarks, decoded.name)
    }

    @Test
    fun `decode profiles preserves legacy query fields without url decoding`() {
        val encoded = SsrUrlCodec.encodeUrlSafe(
            "legacy.example.com:8388:auth_chain_d:none:tls1.2_ticket_auth:${SsrUrlCodec.encodeUrlSafe("secret")}/" +
                "?remarks=${SsrUrlCodec.encodeUrlSafe("A+B 100%")}" +
                "&group=${SsrUrlCodec.encodeUrlSafe("team+raw%group")}" +
                "&obfsparam=${SsrUrlCodec.encodeUrlSafe("obfs+raw%param")}" +
                "&protoparam=${SsrUrlCodec.encodeUrlSafe("proto+raw%param")}",
        )

        val decoded = SsrUrlCodec.decodeProfiles("ssr://$encoded").single()

        assertEquals("A+B 100%", decoded.name)
        assertEquals("team+raw%group", decoded.urlGroup)
        assertEquals("obfs+raw%param", decoded.obfsParam)
        assertEquals("proto+raw%param", decoded.protocolParam)
    }

    private fun findStandardBase64String(requiredChar: Char): String? {
        return (1..128)
            .asSequence()
            .map { "?".repeat(it) }
            .firstOrNull { candidate ->
                Base64.getEncoder()
                    .withoutPadding()
                    .encodeToString(candidate.toByteArray(StandardCharsets.UTF_8))
                    .contains(requiredChar)
            }
    }

    private fun findStandardBase64Host(): String {
        return (1..128)
            .asSequence()
            .map { "std${"a".repeat(it)}.example.com" }
            .first { host ->
                Base64.getEncoder()
                    .withoutPadding()
                    .encodeToString("$host:8388:auth_chain_d:none:tls1.2_ticket_auth:YWJj/?remarks=fn5-".toByteArray(StandardCharsets.UTF_8))
                    .any { it == '+' || it == '/' }
            }
    }

}
