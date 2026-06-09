package com.github.shadowsocks

import android.app.Application
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

data class AppSettings(
    val autoConnect: Boolean = false,
    val singTunStack: String = AppSettingsStore.DEFAULT_SING_TUN_STACK,
    val chinaIpv4RouteUrl: String = "",
    val chinaIpv6RouteUrl: String = "",
    val gfwListUrl: String = "",
    val customAclUrl: String = "",
)

class AppSettingsStore(
    private val application: Application,
    private val preferencesFileName: String = "app_settings.preferences_pb",
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val store: DataStore<Preferences> = PreferenceDataStoreFactory.create(
        scope = scope,
        produceFile = { application.filesDir.resolve(preferencesFileName) },
    )
    private val autoConnectKey = booleanPreferencesKey("auto_connect")
    private val singTunStackKey = stringPreferencesKey("sing_tun_stack")
    private val chinaIpv4RouteUrlKey = stringPreferencesKey("china_ipv4_route_url")
    private val chinaIpv6RouteUrlKey = stringPreferencesKey("china_ipv6_route_url")
    private val gfwListUrlKey = stringPreferencesKey("gfwlist_url")
    private val customAclUrlKey = stringPreferencesKey("custom_acl_url")
    @Volatile
    private var pendingSingTunStack: String? = null
    private val stateFlow = MutableStateFlow(AppSettings())
    val state: StateFlow<AppSettings> = stateFlow.asStateFlow()

    init {
        scope.launch {
            val prefs = store.data.first()
            val loaded = importLegacyIfNeeded(
                AppSettings(
                    autoConnect = prefs[autoConnectKey] ?: false,
                    singTunStack = sanitizeSingTunStack(prefs[singTunStackKey]),
                    chinaIpv4RouteUrl = prefs[chinaIpv4RouteUrlKey].orEmpty(),
                    chinaIpv6RouteUrl = prefs[chinaIpv6RouteUrlKey].orEmpty(),
                    gfwListUrl = prefs[gfwListUrlKey].orEmpty(),
                    customAclUrl = prefs[customAclUrlKey].orEmpty(),
                ),
            )
            stateFlow.update { pendingSingTunStack?.let { loaded.copy(singTunStack = it) } ?: loaded }
        }
    }

    fun setSingTunStack(stack: String) {
        val value = sanitizeSingTunStack(stack)
        pendingSingTunStack = value
        stateFlow.value = stateFlow.value.copy(singTunStack = value)
        scope.launch {
            store.edit { prefs -> prefs[singTunStackKey] = value }
        }
    }

    fun setAutoConnect(enabled: Boolean) {
        stateFlow.value = stateFlow.value.copy(autoConnect = enabled)
        scope.launch {
            store.edit { prefs -> prefs[autoConnectKey] = enabled }
        }
    }

    fun readAutoConnectBlocking(): Boolean {
        return runBlocking(Dispatchers.IO) {
            store.data.first()[autoConnectKey] ?: readLegacyAutoConnect() ?: false
        }
    }

    fun readSingTunStackBlocking(): String {
        pendingSingTunStack?.let { return it }
        return runBlocking(Dispatchers.IO) {
            sanitizeSingTunStack(store.data.first()[singTunStackKey])
        }
    }

    fun setChinaIpv4RouteUrl(url: String) {
        val value = url.trim()
        stateFlow.value = stateFlow.value.copy(chinaIpv4RouteUrl = value)
        scope.launch {
            store.edit { prefs -> prefs[chinaIpv4RouteUrlKey] = value }
        }
    }

    fun setChinaIpv6RouteUrl(url: String) {
        val value = url.trim()
        stateFlow.value = stateFlow.value.copy(chinaIpv6RouteUrl = value)
        scope.launch {
            store.edit { prefs -> prefs[chinaIpv6RouteUrlKey] = value }
        }
    }

    fun setGfwListUrl(url: String) {
        val value = url.trim()
        stateFlow.value = stateFlow.value.copy(gfwListUrl = value)
        scope.launch {
            store.edit { prefs -> prefs[gfwListUrlKey] = value }
        }
    }

    fun setCustomAclUrl(url: String) {
        val value = url.trim()
        stateFlow.value = stateFlow.value.copy(customAclUrl = value)
        scope.launch {
            store.edit { prefs -> prefs[customAclUrlKey] = value }
        }
    }

    private suspend fun importLegacyIfNeeded(current: AppSettings): AppSettings {
        if (current.autoConnect) return current
        val legacy = readLegacyAutoConnect() ?: return current
        setAutoConnect(legacy)
        return current.copy(autoConnect = legacy)
    }

    private fun readLegacyAutoConnect(): Boolean? {
        val prefNames = listOf(
            "in.zhaoj.shadowsocksrr_preferences",
            "com.github.shadowsocks_preferences",
        )
        val candidateKeys = listOf(
            "isAutoConnect",
            "auto_connect",
            "autoConnect",
        )
        prefNames.forEach { name ->
            val prefs = application.getSharedPreferences(name, Application.MODE_PRIVATE)
            candidateKeys.forEach { key ->
                if (prefs.contains(key)) return prefs.getBoolean(key, false)
            }
        }
        return null
    }

    private fun sanitizeSingTunStack(stack: String?): String {
        return stack?.takeIf { it in SUPPORTED_SING_TUN_STACKS } ?: DEFAULT_SING_TUN_STACK
    }

    companion object {
        const val DEFAULT_SING_TUN_STACK = "system"
        val SUPPORTED_SING_TUN_STACKS = setOf("system", "gvisor", "mixed")
    }
}
