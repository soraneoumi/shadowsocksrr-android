package com.github.shadowsocks

import android.app.Application
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

data class FrontProxyConfig(
    val enabled: Boolean = false,
    val type: String = "http",
    val address: String = "",
    val port: Int = 0,
    val username: String = "",
    val password: String = "",
)

class FrontProxyConfigStore(
    private val application: Application,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val store: DataStore<Preferences> = PreferenceDataStoreFactory.create(
        scope = scope,
        produceFile = { application.filesDir.resolve("front_proxy.preferences_pb") },
    )

    private val enabledKey = booleanPreferencesKey("front_proxy_enabled")
    private val typeKey = stringPreferencesKey("front_proxy_type")
    private val addressKey = stringPreferencesKey("front_proxy_address")
    private val portKey = intPreferencesKey("front_proxy_port")
    private val usernameKey = stringPreferencesKey("front_proxy_username")
    private val passwordKey = stringPreferencesKey("front_proxy_password")

    private val stateFlow = MutableStateFlow(FrontProxyConfig())
    val state: StateFlow<FrontProxyConfig> = stateFlow.asStateFlow()

    init {
        scope.launch {
            stateFlow.value = importLegacyIfNeeded(readCurrent())
        }
    }

    fun save(config: FrontProxyConfig) {
        stateFlow.value = config
        scope.launch {
            store.edit { prefs ->
                prefs[enabledKey] = config.enabled
                prefs[typeKey] = config.type
                prefs[addressKey] = config.address
                prefs[portKey] = config.port
                prefs[usernameKey] = config.username
                prefs[passwordKey] = config.password
            }
        }
    }

    suspend fun readCurrent(): FrontProxyConfig {
        val prefs = store.data.first()
        return FrontProxyConfig(
            enabled = prefs[enabledKey] ?: false,
            type = prefs[typeKey] ?: "http",
            address = prefs[addressKey] ?: "",
            port = prefs[portKey] ?: 0,
            username = prefs[usernameKey] ?: "",
            password = prefs[passwordKey] ?: "",
        )
    }

    private suspend fun importLegacyIfNeeded(current: FrontProxyConfig): FrontProxyConfig {
        if (current != FrontProxyConfig()) return current
        val legacy = readLegacyConfig() ?: return current
        save(legacy)
        return legacy
    }

    private fun readLegacyConfig(): FrontProxyConfig? {
        val prefNames = listOf(
            "in.zhaoj.shadowsocksrr_preferences",
            "com.github.shadowsocks_preferences",
        )
        prefNames.forEach { name ->
            val prefs = application.getSharedPreferences(name, Application.MODE_PRIVATE)
            val enabled = firstBoolean(
                prefs,
                "frontproxy_enable",
                "frontProxyEnable",
                "isFrontProxyEnabled",
            )
            val address = firstString(
                prefs,
                "frontproxy_addr",
                "frontProxyAddr",
                "frontProxyAddress",
            )
            val port = firstInt(
                prefs,
                "frontproxy_port",
                "frontProxyPort",
            )
            val type = firstString(
                prefs,
                "frontproxy_type",
                "frontProxyType",
            ) ?: "http"
            val username = firstString(
                prefs,
                "frontproxy_username",
                "frontProxyUsername",
            ).orEmpty()
            val password = firstString(
                prefs,
                "frontproxy_password",
                "frontProxyPassword",
            ).orEmpty()

            if (enabled != null || !address.isNullOrBlank() || port != null || username.isNotBlank() || password.isNotBlank()) {
                return FrontProxyConfig(
                    enabled = enabled ?: false,
                    type = type,
                    address = address.orEmpty(),
                    port = port ?: 0,
                    username = username,
                    password = password,
                )
            }
        }
        return null
    }
}

private fun firstBoolean(
    prefs: android.content.SharedPreferences,
    vararg keys: String,
): Boolean? {
    keys.forEach { key ->
        if (prefs.contains(key)) return prefs.getBoolean(key, false)
    }
    return null
}

private fun firstString(
    prefs: android.content.SharedPreferences,
    vararg keys: String,
): String? {
    keys.forEach { key ->
        if (prefs.contains(key)) return prefs.getString(key, null)
    }
    return null
}

private fun firstInt(
    prefs: android.content.SharedPreferences,
    vararg keys: String,
): Int? {
    keys.forEach { key ->
        if (prefs.contains(key)) return prefs.getInt(key, 0)
    }
    return null
}
