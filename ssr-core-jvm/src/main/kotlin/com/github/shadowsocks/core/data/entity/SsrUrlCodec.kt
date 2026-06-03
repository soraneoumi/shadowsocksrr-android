package com.github.shadowsocks.core.data.entity

import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.Locale

object SsrUrlCodec {
    private const val COMPATIBLE_BASE64_TOKEN = "[A-Za-z0-9_\\-+/=]"
    private val ssrPattern = Regex("(?i)ssr://($COMPATIBLE_BASE64_TOKEN+)")
    private val headPattern = Regex("""^(\[[^\]]+]|[^:]+):(\d+):([^:]+):([^:]+):([^:]+):(.+)$""")

    fun decodeProfiles(data: CharSequence?): List<ProfileEntity> {
        if (data.isNullOrBlank()) return emptyList()
        val result = mutableListOf<ProfileEntity>()
        ssrPattern.findAll(data).forEach { match ->
            runCatching {
                decodeSsrSingle(match.groupValues[1])
            }.getOrNull()?.let(result::add)
        }
        return result
    }

    private fun decodeSsrSingle(payload: String): ProfileEntity {
        val uri = decodeUrlSafe(payload)
        val head = uri.substringBefore("/?")
        val match = requireNotNull(headPattern.matchEntire(head)) { "Invalid SSR head" }
        val query = uri.substringAfter("/?", "")
        val rawHost = match.groupValues[1]
        val host = rawHost.removePrefix("[").removeSuffix("]")
        return ProfileEntity(
            host = host.lowercase(Locale.ENGLISH),
            remotePort = match.groupValues[2].toInt(),
            protocol = match.groupValues[3].lowercase(Locale.ENGLISH),
            method = match.groupValues[4].lowercase(Locale.ENGLISH),
            obfs = match.groupValues[5].lowercase(Locale.ENGLISH),
            password = decodeUrlSafe(match.groupValues[6]),
            obfsParam = decodeQueryValue(query, "obfsparam"),
            protocolParam = decodeQueryValue(query, "protoparam"),
            name = decodeQueryValue(query, "remarks").ifBlank { host },
            urlGroup = decodeQueryValue(query, "group"),
        )
    }

    fun encodeUrlSafe(value: String): String {
        return Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(value.toByteArray(StandardCharsets.UTF_8))
    }

    fun encodeQueryValue(value: String): String {
        return encodeUrlSafe(value)
    }

    fun decodeUrlSafe(value: String): String {
        return decodeCompatibleBase64(value)
    }

    private fun decodeCompatibleBase64(value: String): String {
        val decoded = runCatching {
            Base64.getUrlDecoder().decode(value)
        }.recoverCatching {
            Base64.getDecoder().decode(value)
        }.getOrNull() ?: error("Invalid base64 payload.")
        return String(decoded, StandardCharsets.UTF_8)
    }

    private fun decodeQueryValue(query: String, key: String): String {
        val regex = Regex("(?i)(?:^|[?&])$key=($COMPATIBLE_BASE64_TOKEN*)")
        val raw = regex.find(query)?.groupValues?.getOrNull(1).orEmpty()
        if (raw.isBlank()) return ""
        return decodeUrlSafe(raw)
    }
}
