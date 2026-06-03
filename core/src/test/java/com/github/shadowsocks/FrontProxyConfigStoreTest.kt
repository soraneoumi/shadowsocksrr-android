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
class FrontProxyConfigStoreTest {
    @Test
    fun importsLegacyFrontProxyPreference() = runBlocking {
        val application = ApplicationProvider.getApplicationContext<Application>()
        application.getSharedPreferences("in.zhaoj.shadowsocksrr_preferences", Application.MODE_PRIVATE)
            .edit()
            .putBoolean("frontproxy_enable", true)
            .putString("frontproxy_type", "socks5")
            .putString("frontproxy_addr", "127.0.0.1")
            .putInt("frontproxy_port", 10808)
            .putString("frontproxy_username", "demo")
            .putString("frontproxy_password", "secret")
            .apply()

        val store = FrontProxyConfigStore(application)
        delay(200)

        assertTrue(store.state.value.enabled)
        assertEquals("socks5", store.state.value.type)
        assertEquals("127.0.0.1", store.state.value.address)
        assertEquals(10808, store.state.value.port)
        assertEquals("demo", store.state.value.username)
        assertEquals("secret", store.state.value.password)
    }
}
