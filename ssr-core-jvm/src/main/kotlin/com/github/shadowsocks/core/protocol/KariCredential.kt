package com.github.shadowsocks.core.protocol

/**
 * The credential of a `kari_klwe_sha256` profile, carried in the protocol
 * param as `psk_id:psk` (16 hex chars, a colon, 64 hex chars). The password
 * field stays the obfs layer's key, as for every other protocol, so the two
 * layers never share a secret.
 */
data class KariCredential(
    val pskId: String,
    val psk: String,
) {
    companion object {
        const val PROTOCOL = "kari_klwe_sha256"
        const val PARAM_FORMAT = "psk_id:psk (16 hex chars, a colon, 64 hex chars)"
        private val FORMAT = Regex("^([0-9a-fA-F]{16}):([0-9a-fA-F]{64})$")

        fun isKari(protocol: String): Boolean = protocol.trim().lowercase() == PROTOCOL

        /** The credential in `protocolParam`, or `null` if it is not in [PARAM_FORMAT]. */
        fun parse(protocolParam: String): KariCredential? {
            val match = FORMAT.matchEntire(protocolParam.trim()) ?: return null
            return KariCredential(match.groupValues[1].lowercase(), match.groupValues[2].lowercase())
        }
    }
}
