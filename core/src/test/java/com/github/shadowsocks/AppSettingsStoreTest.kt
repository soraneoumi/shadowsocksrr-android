package com.github.shadowsocks

import android.app.Application
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AppSettingsStoreTest {
    @Test
    fun importsLegacyAutoConnectPreference() = runBlocking {
        val application = ApplicationProvider.getApplicationContext<Application>()
        application.getSharedPreferences("in.zhaoj.shadowsocksrr_preferences", Application.MODE_PRIVATE)
            .edit()
            .putBoolean("isAutoConnect", true)
            .apply()

        val store = AppSettingsStore(application, "app_settings_legacy_auto_connect.preferences_pb")
        delay(200)

        assertTrue(store.state.value.autoConnect)
    }

    @Test
    fun normalizesVpnMtuToSupportedValues() = runBlocking {
        val application = ApplicationProvider.getApplicationContext<Application>()
        val store = AppSettingsStore(application, "app_settings_vpn_mtu.preferences_pb")
        delay(200)

        assertEquals(9000, store.state.value.vpnMtu)
        store.setVpnMtu(1500)
        assertEquals(1500, store.state.value.vpnMtu)
        assertEquals(1500, store.loadedState().vpnMtu)
        store.setVpnMtu(2000)
        assertEquals(9000, store.state.value.vpnMtu)
        assertEquals(9000, store.loadedState().vpnMtu)
    }

    @Test
    fun persistsNetworkAutoSwitch() = runBlocking {
        val application = ApplicationProvider.getApplicationContext<Application>()
        val fileName = "app_settings_network_auto_switch.preferences_pb"
        val store = AppSettingsStore(application, fileName)
        delay(200)

        assertFalse(store.state.value.networkAutoSwitch)
        store.setNetworkAutoSwitch(true)
        assertTrue(store.state.value.networkAutoSwitch)
        assertTrue(store.readNetworkAutoSwitchBlocking())
    }

    @Test
    fun loadedStateWaitsForTheStoredSettings() = runBlocking {
        val application = ApplicationProvider.getApplicationContext<Application>()
        val file = application.filesDir.resolve("app_settings_loaded_state.preferences_pb")
        // DataStore allows one open store per file: this one ends before the tested one starts.
        val writer = Job()
        PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + writer), produceFile = { file })
            .edit { prefs -> prefs[stringPreferencesKey("proxied_lan_addresses")] = "192.168.1.201" }
        writer.cancelAndJoin()

        val store = AppSettingsStore(application, file.name)

        assertEquals("192.168.1.201", store.loadedState().proxiedLanAddresses)
    }

    @Test
    fun refusesInvalidProxiedLanAddresses() = runBlocking {
        val application = ApplicationProvider.getApplicationContext<Application>()
        val store = AppSettingsStore(application, "app_settings_proxied_lan.preferences_pb")
        store.loadedState()

        store.setProxiedLanAddresses(" 192.168.1.201 ")
        assertEquals("192.168.1.201", store.state.value.proxiedLanAddresses)
        assertThrows(IllegalArgumentException::class.java) { store.setProxiedLanAddresses("8.8.8.8") }
        assertEquals("192.168.1.201", store.state.value.proxiedLanAddresses)
    }
}
