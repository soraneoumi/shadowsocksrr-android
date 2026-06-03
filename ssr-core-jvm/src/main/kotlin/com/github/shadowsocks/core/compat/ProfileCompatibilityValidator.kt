package com.github.shadowsocks.core.compat

import com.github.shadowsocks.core.data.entity.ProfileEntity
import com.github.shadowsocks.core.protocol.RuntimeSupportCatalog

class ProfileCompatibilityValidator(
    private val enforcePhaseOneSupport: Boolean = true,
) {
    companion object {
        const val MAX_LOCAL_PORT = 65482
    }

    fun isRustCompatible(profile: ProfileEntity): Boolean {
        return RuntimeSupportCatalog.isRustTargeted(profile)
    }

    fun basicValidationErrors(profile: ProfileEntity): List<String> {
        val errors = mutableListOf<String>()
        if (profile.host.isBlank()) errors += "Host must not be empty."
        if (profile.password.isBlank()) errors += "Password must not be empty."
        if (profile.remotePort !in 1..65535) errors += "Remote port must be within 1..65535."
        if (profile.localPort !in 1025..MAX_LOCAL_PORT) errors += "Local port must be within 1025..$MAX_LOCAL_PORT."
        return errors
    }

    fun validationErrors(profile: ProfileEntity): List<String> {
        val errors = basicValidationErrors(profile).toMutableList()
        val runtimeErrors = RuntimeSupportCatalog.runtimeCompatibilityErrors(profile)
        errors += runtimeErrors
        if (enforcePhaseOneSupport && runtimeErrors.isEmpty()) {
            errors += rustCompatibilityErrors(profile)
        }
        return errors
    }

    fun rustCompatibilityErrors(profile: ProfileEntity): List<String> {
        if (isRustCompatible(profile)) return emptyList()
        return listOf(
            "Embedded runtime requires method=none, auth_akarin/auth_chain_d-e-f, and tls1.2_ticket_auth/tls1.2_ticket_fastauth.",
        )
    }
}
