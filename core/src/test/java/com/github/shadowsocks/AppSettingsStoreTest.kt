package com.github.shadowsocks

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        assertEquals(1500, store.readVpnMtuBlocking())
        store.setVpnMtu(2000)
        assertEquals(9000, store.state.value.vpnMtu)
        assertEquals(9000, store.readVpnMtuBlocking())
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

}
