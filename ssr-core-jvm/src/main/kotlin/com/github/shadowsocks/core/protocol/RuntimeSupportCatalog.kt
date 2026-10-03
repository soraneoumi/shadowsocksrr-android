package com.github.shadowsocks.core.protocol

import com.github.shadowsocks.core.data.entity.ProfileEntity

object RuntimeSupportCatalog {
    val rustTargetedProtocols: Set<String> = linkedSetOf(
        "auth_chain_d",
        "auth_chain_e",
        "auth_chain_f",
        "auth_akarin_rand",
        "auth_akarin_spec_a",
        "auth_akarin_spec_a_v2",
        "auth_akarin_spec_time_v2",
        "kari_klwe_sha256",
    )

    val rustTargetedObfs: Set<String> = linkedSetOf(
        "tls1.2_ticket_auth",
        "tls1.2_ticket_fastauth",
        "tls1.3_ticket_auth",
    )

    private val runtimeCipherMethods = setOf("none")

    fun supportedProtocols(): Set<String> = rustTargetedProtocols

    fun supportedObfs(): Set<String> = rustTargetedObfs

    fun isCipherImplemented(method: String): Boolean = method.normalizedSupportName() in runtimeCipherMethods

    fun isProtocolImplemented(protocol: String): Boolean = protocol.normalizedSupportName() in rustTargetedProtocols

    fun isObfsImplemented(obfs: String): Boolean = obfs.normalizedSupportName() in rustTargetedObfs

    fun isRustTargeted(profile: ProfileEntity): Boolean {
        return isCipherImplemented(profile.method) &&
            profile.protocol.normalizedSupportName() in rustTargetedProtocols &&
            profile.obfs.normalizedSupportName() in rustTargetedObfs
    }

    fun runtimeCompatibilityErrors(profile: ProfileEntity): List<String> {
        val errors = mutableListOf<String>()
        if (!isCipherImplemented(profile.method)) {
            errors += "Cipher ${profile.method} is not implemented yet. Only method=none is currently supported."
        }
        if (!isProtocolImplemented(profile.protocol)) {
            errors += "Protocol ${profile.protocol} is not supported in this build."
        }
        if (!isObfsImplemented(profile.obfs)) {
            errors += "Obfs ${profile.obfs} is not supported in this build."
        }
        return errors
    }
}

private fun String.normalizedSupportName(): String = trim().lowercase()
