package com.github.shadowsocks

import android.app.Application
import android.app.Service
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.github.shadowsocks.core.data.entity.ProfileEntity
import com.github.shadowsocks.core.route.RouteMode
import com.github.shadowsocks.core.runtime.LocalProxyEngine
import com.github.shadowsocks.core.runtime.ProxyEngineConfig
import com.github.shadowsocks.core.runtime.TrafficSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowTestVpnService::class])
class ShadowsocksVpnServiceTest {
    @Before
    fun setUp() {
        AppServices.initialize(ApplicationProvider.getApplicationContext<Application>())
        AppServices.tunnelController.updateState(TunnelState())
        ShadowTestVpnService.prepareIntent = null
    }

    @Test
    fun onDestroyPreservesErrorStateWhenStartupAlreadyReportedFailure() {
        val controller = Robolectric.buildService(ShadowsocksVpnService::class.java).create()
        val service = controller.get()
        setPrivateBoolean(service, "preserveErrorStateOnStop", true)
        AppServices.tunnelController.updateState(
            TunnelState(
                status = TunnelStatus.Error,
                message = "Failed to establish VPN",
                localPort = 1080,
            ),
        )

        controller.destroy()

        assertEquals(TunnelStatus.Error, AppServices.tunnelController.state.value.status)
        assertEquals("Failed to establish VPN", AppServices.tunnelController.state.value.message)
    }

    @Test
    fun onDestroyClearsStateWhenServiceStopsNormally() {
        val controller = Robolectric.buildService(ShadowsocksVpnService::class.java).create()
        AppServices.tunnelController.updateState(
            TunnelState(
                status = TunnelStatus.Connected,
                message = "VPN active",
                localPort = 1080,
            ),
        )

        controller.destroy()

        assertEquals(TunnelStatus.Idle, AppServices.tunnelController.state.value.status)
        assertEquals(null, AppServices.tunnelController.state.value.message)
    }

    @Test
    fun onStartCommandIgnoresStickyRelaunchWithoutIntent() {
        val controller = Robolectric.buildService(ShadowsocksVpnService::class.java).create()

        val result = controller.get().onStartCommand(null, 0, 1)

        assertEquals(Service.START_NOT_STICKY, result)
        assertEquals(TunnelStatus.Idle, AppServices.tunnelController.state.value.status)
    }

    @Test
    fun onStartCommandIgnoresUnknownAction() {
        val controller = Robolectric.buildService(ShadowsocksVpnService::class.java).create()

        val result = controller.get().onStartCommand(Intent("unknown"), 0, 1)

        assertEquals(Service.START_NOT_STICKY, result)
        assertEquals(TunnelStatus.Idle, AppServices.tunnelController.state.value.status)
    }

    @Test
    fun onRevokePublishesStoppingThenIdle() {
        val controller = Robolectric.buildService(ShadowsocksVpnService::class.java).create()
        val service = controller.get()
        val engine = BlockingStopEngine()
        setPrivateField(service, "engine", engine)
        AppServices.tunnelController.updateState(
            TunnelState(
                status = TunnelStatus.Connected,
                message = "VPN active",
                localPort = 1080,
                traffic = TrafficSnapshot(txTotalBytes = 128L, rxTotalBytes = 256L),
            ),
        )

        service.onRevoke()

        assertEquals(TunnelStatus.Stopping, AppServices.tunnelController.state.value.status)
        assertTrue(engine.stopEntered.await(1, TimeUnit.SECONDS))
        engine.releaseStop.countDown()
        waitForTunnelStatus(TunnelStatus.Idle)
    }

    @Test
    fun explicitStartFailsWhenVpnPermissionWasRevokedBeforeServiceRuns() {
        ShadowTestVpnService.prepareIntent = Intent("prepare-vpn")
        val controller = Robolectric.buildService(ShadowsocksVpnService::class.java).create()

        val result = controller.get().onStartCommand(
            ShadowsocksVpnService.intent(ApplicationProvider.getApplicationContext(), ShadowsocksVpnService.ACTION_START),
            0,
            1,
        )

        assertEquals(Service.START_NOT_STICKY, result)
        assertEquals(TunnelStatus.Error, AppServices.tunnelController.state.value.status)
        assertEquals("VPN permission is required.", AppServices.tunnelController.state.value.message)
    }

    @Test
    fun tun2SocksConfigBuildsHevProxyEndpoint() {
        val profile = ProfileEntity(
            localPort = 12000,
            ipv6 = true,
        )

        val config = ShadowsocksVpnService.tun2SocksConfig(
            profile = profile,
        )

        assertEquals("127.0.0.1:12000", config.socksServerAddress)
        assertEquals(9000, config.mtu)
        assertTrue(config.enableUdpRelay)
    }

    @Test
    fun vpnRouteSpecsUseFullRoutesForAllProxy() {
        val routes = ShadowsocksVpnService.vpnRouteSpecs(
            routeMode = RouteMode.ALL_PROXY,
            ipv6 = true,
            publicIpv4Routes = listOf("8.0.0.0/7"),
        )

        assertTrue(routes.contains(VpnRouteSpec("0.0.0.0", 0)))
        assertTrue(routes.contains(VpnRouteSpec("::", 0)))
        assertFalse(routes.contains(VpnRouteSpec("8.0.0.0", 7)))
    }

    @Test
    fun vpnRouteSpecsUsePublicTableForBypassPrivate() {
        val routes = ShadowsocksVpnService.vpnRouteSpecs(
            routeMode = RouteMode.BYPASS_PRIVATE,
            ipv6 = true,
            publicIpv4Routes = listOf("8.0.0.0/7"),
        )

        assertTrue(routes.contains(VpnRouteSpec("8.0.0.0", 7)))
        assertFalse(routes.contains(VpnRouteSpec("172.19.0.2", 32)))
        assertTrue(routes.contains(VpnRouteSpec("2000::", 3)))
        assertFalse(routes.contains(VpnRouteSpec("0.0.0.0", 0)))
    }

    @Test
    fun vpnRouteSpecsUseCompactPublicTableForChinaSplit() {
        val routes = ShadowsocksVpnService.vpnRouteSpecs(
            routeMode = RouteMode.BYPASS_CN,
            ipv6 = true,
            publicIpv4Routes = listOf("1.0.0.0/8"),
        )

        assertTrue(routes.contains(VpnRouteSpec("1.0.0.0", 8)))
        assertTrue(routes.contains(VpnRouteSpec("2000::", 3)))
        assertFalse(routes.contains(VpnRouteSpec("1.128.0.0", 9)))
        assertFalse(routes.contains(VpnRouteSpec("3000::", 4)))
        assertFalse(routes.contains(VpnRouteSpec("0.0.0.0", 0)))
    }

    @Test
    fun vpnRouteSpecsUsePublicTableForGfwList() {
        val routes = ShadowsocksVpnService.vpnRouteSpecs(
            routeMode = RouteMode.PROXY_GFW,
            ipv6 = true,
            publicIpv4Routes = listOf("1.0.0.0/8"),
        )

        assertEquals(listOf(VpnRouteSpec("1.0.0.0", 8), VpnRouteSpec("2000::", 3)), routes)
    }

    @Test
    fun vpnRouteSpecsUseFullRoutesForCustomRules() {
        val routes = ShadowsocksVpnService.vpnRouteSpecs(
            routeMode = RouteMode.CUSTOM,
            ipv6 = true,
            publicIpv4Routes = listOf("8.0.0.0/7"),
        )

        assertTrue(routes.contains(VpnRouteSpec("0.0.0.0", 0)))
        assertTrue(routes.contains(VpnRouteSpec("::", 0)))
        assertFalse(routes.contains(VpnRouteSpec("8.0.0.0", 7)))
    }

    @Test
    fun vpnDnsEndpointUsesRemoteDnsForFullProxyModes() {
        val profile = ProfileEntity(
            dns = "8.8.8.8:53",
            chinaDns = "223.5.5.5:53",
        )

        assertEquals(DnsEndpoint("8.8.8.8", 53), ShadowsocksVpnService.vpnDnsEndpoint(profile, RouteMode.ALL_PROXY))
        assertEquals(DnsEndpoint("8.8.8.8", 53), ShadowsocksVpnService.vpnDnsEndpoint(profile, RouteMode.CUSTOM))
    }

    @Test
    fun vpnDnsEndpointUsesChinaDnsForSplitModes() {
        val profile = ProfileEntity(
            dns = "8.8.8.8:53",
            chinaDns = "223.5.5.5:53",
        )

        listOf(
            RouteMode.BYPASS_PRIVATE,
            RouteMode.BYPASS_CN,
            RouteMode.PROXY_GFW,
        ).forEach { routeMode ->
            assertEquals(
                "Unexpected VPN DNS for $routeMode",
                DnsEndpoint("223.5.5.5", 53),
                ShadowsocksVpnService.vpnDnsEndpoint(profile, routeMode),
            )
        }
    }

    private fun setPrivateBoolean(target: Any, fieldName: String, value: Boolean) {
        target.javaClass.getDeclaredField(fieldName).apply {
            isAccessible = true
            setBoolean(target, value)
        }
    }

    private fun setPrivateField(target: Any, fieldName: String, value: Any?) {
        target.javaClass.getDeclaredField(fieldName).apply {
            isAccessible = true
            set(target, value)
        }
    }

    private fun waitForTunnelStatus(status: TunnelStatus) {
        val deadline = System.currentTimeMillis() + 3_000L
        while (System.currentTimeMillis() < deadline) {
            if (AppServices.tunnelController.state.value.status == status) return
            Thread.sleep(10L)
        }
        fail("Timed out waiting for tunnel status $status; current=${AppServices.tunnelController.state.value.status}")
    }

    private class BlockingStopEngine : LocalProxyEngine {
        val stopEntered = CountDownLatch(1)
        val releaseStop = CountDownLatch(1)

        override suspend fun start(config: ProxyEngineConfig): Result<Unit> = Result.success(Unit)

        override suspend fun stop(): Result<Unit> {
            stopEntered.countDown()
            releaseStop.await(3, TimeUnit.SECONDS)
            return Result.success(Unit)
        }

        override fun isRunning(): Boolean = true

        override fun trafficSnapshot(sampledAtMillis: Long): TrafficSnapshot {
            return TrafficSnapshot(sampledAtMillis = sampledAtMillis)
        }
    }
}
