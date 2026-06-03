package com.github.shadowsocks

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.VpnService
import androidx.test.core.app.ApplicationProvider
import com.github.shadowsocks.core.data.entity.ProfileEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowTestVpnService::class])
class TunnelControllerTest {
    private lateinit var application: Application
    private lateinit var controller: TunnelController

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        controller = TunnelController(FakeProfileRepository())
        ShadowTestVpnService.prepareIntent = null
        setPublishedState(TunnelState())
        shadowOf(application).clearStartedServices()
        shadowOf(application).clearNextStartedActivities()
    }

    @Test
    fun startLaunchesRunnerActivityWhenVpnConsentIsMissing() {
        ShadowTestVpnService.prepareIntent = Intent("prepare-vpn")
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()

        controller.startFromUi(activity)

        val startedActivity = shadowOf(activity).nextStartedActivity
        assertNotNull(startedActivity)
        assertEquals(ShadowsocksRunnerActivity::class.java.name, startedActivity.component?.className)
        assertEquals(TunnelStatus.Idle, controller.state.value.status)
        assertNull(shadowOf(activity).nextStartedService)
    }

    @Test
    fun startFromUiRunsForegroundServiceWhenVpnConsentAlreadyGranted() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()

        controller.startFromUi(activity)

        val startedService = shadowOf(activity).nextStartedService
        assertNotNull(startedService)
        assertEquals(ShadowsocksVpnService::class.java.name, startedService.component?.className)
        assertEquals(ShadowsocksVpnService.ACTION_START, startedService.action)
        assertEquals(TunnelStatus.Connecting, controller.state.value.status)
    }

    @Test
    fun preparedStartDoesNotLaunchConsentActivityFromBackgroundContext() {
        ShadowTestVpnService.prepareIntent = Intent("prepare-vpn")

        controller.startPreparedTunnel(application)

        assertNull(shadowOf(application).nextStartedActivity)
        assertNull(shadowOf(application).nextStartedService)
        assertEquals(TunnelStatus.Error, controller.state.value.status)
        assertEquals("VPN permission is required.", controller.state.value.message)
    }

    @Test
    fun stopDeliversActionStopWithoutDirectStopServiceRace() {
        setPublishedState(TunnelState(status = TunnelStatus.Connected, message = "VPN active", localPort = 1080))
        controller.updateState(TunnelState(status = TunnelStatus.Connected, message = "VPN active", localPort = 1080))

        controller.stop(application)

        val startedService = shadowOf(application).nextStartedService
        assertNotNull(startedService)
        assertEquals(ShadowsocksVpnService::class.java.name, startedService.component?.className)
        assertEquals(ShadowsocksVpnService.ACTION_STOP, startedService.action)
        assertNull(shadowOf(application).nextStoppedService)
        assertEquals(TunnelStatus.Stopping, controller.state.value.status)
    }

    @Test
    fun reconcileRestoresActiveServiceStateWhenLocalStateIsIdle() {
        setPublishedState(TunnelState(status = TunnelStatus.Connected, message = "VPN active", localPort = 1080))
        controller.updateState(TunnelState())

        controller.reconcileWithService()

        assertEquals(TunnelStatus.Connected, controller.state.value.status)
        assertEquals("VPN active", controller.state.value.message)
        assertEquals(1080, controller.state.value.localPort)
    }

    @Suppress("UNCHECKED_CAST")
    private fun setPublishedState(state: TunnelState) {
        val field = ShadowsocksVpnService::class.java.getDeclaredField("publishedState")
        field.isAccessible = true
        (field.get(null) as AtomicReference<TunnelState>).set(state)
    }

    private class FakeProfileRepository(
        profile: ProfileEntity = ProfileEntity(
            id = 1,
            host = "127.0.0.1",
            password = "secret",
            protocol = "auth_chain_d",
            obfs = "tls1.2_ticket_auth",
            method = "none",
        ),
    ) : ProfileRepository {
        private val profilesState = MutableStateFlow(listOf(profile))
        private val currentProfileIdState = MutableStateFlow(profile.id)
        private val currentProfileState = MutableStateFlow(profile)

        override val profiles: StateFlow<List<ProfileEntity>> = profilesState
        override val currentProfileId: StateFlow<Int> = currentProfileIdState
        override val currentProfile: StateFlow<ProfileEntity> = currentProfileState

        override fun selectProfile(id: Int) = error("Not needed in this test.")

        override fun updateCurrentProfile(transform: (ProfileEntity) -> ProfileEntity) = error("Not needed in this test.")

        override fun applyPerAppProxySettingsToAllProfiles(
            proxyApps: Boolean,
            bypass: Boolean,
            individual: String,
        ) = error("Not needed in this test.")

        override fun addProfile(profile: ProfileEntity): ProfileEntity = error("Not needed in this test.")

        override fun deleteProfile(id: Int): Boolean = error("Not needed in this test.")

        override fun importProfiles(raw: CharSequence): List<ProfileEntity> = error("Not needed in this test.")

        override fun exportProfiles(): String = error("Not needed in this test.")
    }
}

@Implements(VpnService::class)
class ShadowTestVpnService : ShadowService() {
    companion object {
        var prepareIntent: Intent? = null

        @JvmStatic
        @Implementation
        fun prepare(context: Context): Intent? = prepareIntent
    }
}
