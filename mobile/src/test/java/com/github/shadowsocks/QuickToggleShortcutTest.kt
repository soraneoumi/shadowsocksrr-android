package com.github.shadowsocks

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.VpnService
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowService

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], shadows = [MobileShadowVpnService::class])
class QuickToggleShortcutTest {
    private lateinit var application: Application

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        AppServices.initialize(application)
        AppServices.tunnelController.updateState(TunnelState())
        MobileShadowVpnService.prepareIntent = null
        shadowOf(application).clearNextStartedActivities()
        shadowOf(application).clearStartedServices()
    }

    @Test
    fun launchingShortcutStartsTunnelWhenIdle() {
        Robolectric.buildActivity(
            QuickToggleShortcut::class.java,
            Intent(application, QuickToggleShortcut::class.java).setAction(Intent.ACTION_MAIN),
        ).setup()

        val startedService = shadowOf(application).nextStartedService
        assertNotNull(startedService)
        assertEquals(ShadowsocksVpnService::class.java.name, startedService.component?.className)
        assertEquals(ShadowsocksVpnService.ACTION_START, startedService.action)
        assertNull(shadowOf(application).nextStartedActivity)
        assertEquals(TunnelStatus.Connecting, AppServices.tunnelController.state.value.status)
    }

    @Test
    fun launchingShortcutOpensRunnerWhenVpnConsentIsMissing() {
        MobileShadowVpnService.prepareIntent = Intent("prepare-vpn")

        Robolectric.buildActivity(
            QuickToggleShortcut::class.java,
            Intent(application, QuickToggleShortcut::class.java).setAction(Intent.ACTION_MAIN),
        ).setup()

        val startedActivity = shadowOf(application).nextStartedActivity
        assertNotNull(startedActivity)
        assertEquals(ShadowsocksRunnerActivity::class.java.name, startedActivity.component?.className)
        assertNull(shadowOf(application).nextStartedService)
    }
}

@Implements(VpnService::class)
class MobileShadowVpnService : ShadowService() {
    companion object {
        var prepareIntent: Intent? = null

        @JvmStatic
        @Implementation
        fun prepare(context: Context): Intent? = prepareIntent
    }
}
