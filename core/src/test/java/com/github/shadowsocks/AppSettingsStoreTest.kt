package com.github.shadowsocks

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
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

        val store = AppSettingsStore(application)
        delay(200)

        assertTrue(store.state.value.autoConnect)
    }
}
