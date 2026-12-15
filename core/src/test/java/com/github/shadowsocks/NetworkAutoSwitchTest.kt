package com.github.shadowsocks

import android.app.Application
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], shadows = [ShadowTestVpnService::class])
class NetworkAutoSwitchTest {
    private lateinit var application: Application
    private lateinit var connectivity: ConnectivityManager

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        AppServices.initialize(application)
        AppServices.tunnelController.updateState(TunnelState())
        ShadowTestVpnService.prepareIntent = null
        shadowOf(application).clearStartedServices()
        connectivity = application.getSystemService(ConnectivityManager::class.java)
    }

    @Test
    fun receiverStartsTunnelWhenMobileDataIsInUse() {
        saveSwitch(true)
        useActiveNetwork(NetworkCapabilities.TRANSPORT_CELLULAR)

        NetworkAutoSwitchReceiver().onReceive(application, Intent())

        val started = shadowOf(application).nextStartedService
        assertEquals(ShadowsocksVpnService::class.java.name, started?.component?.className)
        assertEquals(ShadowsocksVpnService.ACTION_START, started?.action)
    }

    @Test
    fun receiverIgnoresTriggerWhileWifiIsInUse() {
        saveSwitch(true)
        useActiveNetwork(NetworkCapabilities.TRANSPORT_WIFI)

        NetworkAutoSwitchReceiver().onReceive(application, Intent())

        assertNull(shadowOf(application).nextStartedService)
    }

    @Test
    fun receiverIgnoresTriggerWhileAnotherVpnCarriesMobileData() {
        saveSwitch(true)
        useActiveNetwork(NetworkCapabilities.TRANSPORT_CELLULAR, NetworkCapabilities.TRANSPORT_VPN)

        NetworkAutoSwitchReceiver().onReceive(application, Intent())

        assertNull(shadowOf(application).nextStartedService)
    }

    @Test
    fun receiverIgnoresTriggerWhenSwitchIsOff() {
        saveSwitch(false)
        useActiveNetwork(NetworkCapabilities.TRANSPORT_CELLULAR)

        NetworkAutoSwitchReceiver().onReceive(application, Intent())

        assertNull(shadowOf(application).nextStartedService)
    }

    @Test
    fun togglingRegistersAndRemovesTrigger() {
        NetworkAutoSwitch.setEnabled(application, true)
        waitForRegisteredTriggers(1)
        assertEquals(true, runBlocking { AppServices.appSettingsStore.readNetworkAutoSwitch() })

        NetworkAutoSwitch.setEnabled(application, false)
        waitForRegisteredTriggers(0)
        assertEquals(false, runBlocking { AppServices.appSettingsStore.readNetworkAutoSwitch() })
    }

    @Test
    fun restoreRegistersMissingTriggerAndRemovesStaleOne() {
        saveSwitch(true)
        NetworkAutoSwitch.restore(application)
        waitForRegisteredTriggers(1)

        saveSwitch(false)
        NetworkAutoSwitch.restore(application)
        waitForRegisteredTriggers(0)
    }

    private fun saveSwitch(enabled: Boolean) {
        runBlocking { AppServices.appSettingsStore.setNetworkAutoSwitch(enabled) }
    }

    private fun useActiveNetwork(vararg transports: Int) {
        val capabilities = ShadowNetworkCapabilities.newInstance()
        transports.forEach { shadowOf(capabilities).addTransportType(it) }
        shadowOf(connectivity).setNetworkCapabilities(connectivity.activeNetwork, capabilities)
    }

    private fun waitForRegisteredTriggers(count: Int) {
        val deadline = System.currentTimeMillis() + 3_000L
        while (System.currentTimeMillis() < deadline) {
            if (shadowOf(connectivity).networkCallbackPendingIntents.size == count) return
            Thread.sleep(10L)
        }
        fail("Timed out waiting for $count registered triggers; current=${shadowOf(connectivity).networkCallbackPendingIntents.size}")
    }
}
