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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

data class AppSettings(
    val autoConnect: Boolean = false,
    val networkAutoSwitch: Boolean = false,
    val vpnMtu: Int = AppSettingsStore.DEFAULT_VPN_MTU,
    val chinaIpv4RouteUrl: String = "",
    val chinaIpv6RouteUrl: String = "",
    val gfwListUrl: String = "",
    val customAclUrl: String = "",
    val proxiedLanAddresses: String = "",
)

class AppSettingsStore(
    private val application: Application,
    private val preferencesFileName: String = "app_settings.preferences_pb",
) {
    companion object {
        const val DEFAULT_VPN_MTU = 9000
        val SUPPORTED_VPN_MTU = setOf(1500, DEFAULT_VPN_MTU)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val store: DataStore<Preferences> = PreferenceDataStoreFactory.create(
        scope = scope,
        produceFile = { application.filesDir.resolve(preferencesFileName) },
    )
    private val autoConnectKey = booleanPreferencesKey("auto_connect")
    private val networkAutoSwitchKey = booleanPreferencesKey("network_auto_switch")
    private val vpnMtuKey = intPreferencesKey("vpn_mtu")
    private val chinaIpv4RouteUrlKey = stringPreferencesKey("china_ipv4_route_url")
    private val chinaIpv6RouteUrlKey = stringPreferencesKey("china_ipv6_route_url")
    private val gfwListUrlKey = stringPreferencesKey("gfwlist_url")
    private val customAclUrlKey = stringPreferencesKey("custom_acl_url")
    private val proxiedLanAddressesKey = stringPreferencesKey("proxied_lan_addresses")
    @Volatile
    private var pendingVpnMtu: Int? = null
    private val stateFlow = MutableStateFlow(AppSettings())
    val state: StateFlow<AppSettings> = stateFlow.asStateFlow()

    private val initialLoad = scope.launch {
        val prefs = store.data.first()
        val loaded = importLegacyIfNeeded(
            AppSettings(
                autoConnect = prefs[autoConnectKey] ?: false,
                networkAutoSwitch = prefs[networkAutoSwitchKey] ?: false,
                vpnMtu = normalizeVpnMtu(prefs[vpnMtuKey]),
                chinaIpv4RouteUrl = prefs[chinaIpv4RouteUrlKey].orEmpty(),
                chinaIpv6RouteUrl = prefs[chinaIpv6RouteUrlKey].orEmpty(),
                gfwListUrl = prefs[gfwListUrlKey].orEmpty(),
                customAclUrl = prefs[customAclUrlKey].orEmpty(),
                proxiedLanAddresses = prefs[proxiedLanAddressesKey].orEmpty(),
            ),
        )
        stateFlow.update { pendingVpnMtu?.let { mtu -> loaded.copy(vpnMtu = mtu) } ?: loaded }
    }

    /**
     * The settings once they have been read from disk. [state] still holds the
     * defaults when the system starts the process to bring the tunnel up, so
     * whatever configures the tunnel must read them here.
     */
    suspend fun loadedState(): AppSettings {
        initialLoad.join()
        return state.value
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

    suspend fun setNetworkAutoSwitch(enabled: Boolean) {
        stateFlow.update { it.copy(networkAutoSwitch = enabled) }
        store.edit { prefs -> prefs[networkAutoSwitchKey] = enabled }
    }

    suspend fun readNetworkAutoSwitch(): Boolean {
        return store.data.first()[networkAutoSwitchKey] ?: false
    }

    fun readNetworkAutoSwitchBlocking(): Boolean {
        return runBlocking(Dispatchers.IO) { readNetworkAutoSwitch() }
    }

    fun setVpnMtu(mtu: Int) {
        val value = normalizeVpnMtu(mtu)
        pendingVpnMtu = value
        stateFlow.value = stateFlow.value.copy(vpnMtu = value)
        scope.launch {
            store.edit { prefs -> prefs[vpnMtuKey] = value }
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

    /** @throws IllegalArgumentException if [addresses] is not a list that [ProxiedLan.parse] accepts. */
    fun setProxiedLanAddresses(addresses: String) {
        val value = addresses.trim()
        ProxiedLan.parse(value)
        stateFlow.value = stateFlow.value.copy(proxiedLanAddresses = value)
        scope.launch {
            store.edit { prefs -> prefs[proxiedLanAddressesKey] = value }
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

    private fun normalizeVpnMtu(mtu: Int?): Int {
        return mtu?.takeIf { it in SUPPORTED_VPN_MTU } ?: DEFAULT_VPN_MTU
    }

}
