package com.github.shadowsocks

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
    fun storesSingTunStackPreference() {
        val application = ApplicationProvider.getApplicationContext<Application>()
        val store = AppSettingsStore(application, "app_settings_sing_tun_stack.preferences_pb")

        store.setSingTunStack("mixed")

        assertEquals("mixed", store.state.value.singTunStack)
        assertEquals("mixed", store.readSingTunStackBlocking())
    }

    @Test
    fun fallsBackToSystemForUnsupportedSingTunStack() {
        val application = ApplicationProvider.getApplicationContext<Application>()
        val store = AppSettingsStore(application, "app_settings_invalid_sing_tun_stack.preferences_pb")

        store.setSingTunStack("userspace")

        assertEquals("system", store.state.value.singTunStack)
        assertEquals("system", store.readSingTunStackBlocking())
    }
}
