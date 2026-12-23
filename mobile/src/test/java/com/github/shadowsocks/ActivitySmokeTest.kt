package com.github.shadowsocks

import android.app.Application
import android.content.ClipboardManager
import android.content.Context
import android.text.format.Formatter
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.preference.Preference
import androidx.preference.SwitchPreferenceCompat
import androidx.test.core.app.ApplicationProvider
import com.github.shadowsocks.core.data.entity.ProfileEntity
import com.github.shadowsocks.core.runtime.TrafficSnapshot
import com.github.shadowsocks.preferences.DropDownPreference
import com.github.shadowsocks.preferences.NumberPickerPreference
import com.github.shadowsocks.preferences.SummaryEditTextPreference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.fakes.RoboMenuItem

@RunWith(RobolectricTestRunner::class)
class ActivitySmokeTest {
    @Before
    fun setUp() {
        AppServices.initialize(ApplicationProvider.getApplicationContext<Application>())
    }

    @Test
    fun launchesShadowsocksActivity() {
        val activity = Robolectric.buildActivity(Shadowsocks::class.java).setup().get()
        assertNotNull(activity.findViewById(R.id.fab))
        assertNotNull(activity.findViewById(R.id.toolbar))
    }

    @Test
    fun rendersConnectedTrafficSnapshot() {
        val activity = Robolectric.buildActivity(Shadowsocks::class.java).setup().get()
        val traffic = TrafficSnapshot(
            txTotalBytes = 1_536L,
            rxTotalBytes = 2_048L,
            txRateBytesPerSecond = 512L,
            rxRateBytesPerSecond = 1_024L,
        )
        renderTunnelState(
            activity,
            TunnelState(
                status = TunnelStatus.Connected,
                message = "VPN active",
                localPort = 1080,
                traffic = traffic,
            ),
        )

        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.stat).visibility)
        assertEquals(Formatter.formatShortFileSize(activity, traffic.txTotalBytes), activity.findViewById<TextView>(R.id.tx).text)
        assertEquals(Formatter.formatShortFileSize(activity, traffic.rxTotalBytes), activity.findViewById<TextView>(R.id.rx).text)
        assertEquals("${Formatter.formatShortFileSize(activity, traffic.txRateBytesPerSecond)}/s", activity.findViewById<TextView>(R.id.txRate).text)
        assertEquals("${Formatter.formatShortFileSize(activity, traffic.rxRateBytesPerSecond)}/s", activity.findViewById<TextView>(R.id.rxRate).text)
    }

    @Test
    fun settingsRejectsPortsOutsideRuntimeRange() {
        AppServices.profileRepository.updateCurrentProfile { it.copy(remotePort = 8388, localPort = 1080) }
        val activity = Robolectric.buildActivity(Shadowsocks::class.java).setup().get()
        val settings = activity.supportFragmentManager.findFragmentById(R.id.settings_container) as ShadowsocksSettings

        val remotePort = settings.findPreference<NumberPickerPreference>("remotePortNum")
        val localPort = settings.findPreference<NumberPickerPreference>("localPortNum")

        assertNotNull(remotePort)
        assertNotNull(localPort)
        assertFalse(remotePort!!.callChangeListener("0"))
        assertFalse(localPort!!.callChangeListener("65483"))
        assertEquals(8388, AppServices.profileRepository.currentProfile.value.remotePort)
        assertEquals(1080, AppServices.profileRepository.currentProfile.value.localPort)
    }

    @Test
    fun settingsBindsAndPersistsGroupName() {
        AppServices.profileRepository.updateCurrentProfile { it.copy(urlGroup = "old-group") }
        val activity = Robolectric.buildActivity(Shadowsocks::class.java).setup().get()
        val settings = activity.supportFragmentManager.findFragmentById(R.id.settings_container) as ShadowsocksSettings

        val groupName = settings.findPreference<SummaryEditTextPreference>("groupName")

        assertNotNull(groupName)
        assertEquals("old-group", groupName!!.text)
        assertTrue(groupName.callChangeListener("new-group"))
        assertEquals("new-group", AppServices.profileRepository.currentProfile.value.urlGroup)
    }

    @Test
    fun settingsBindsAndPersistsServerHostWithoutPort() {
        AppServices.profileRepository.updateCurrentProfile { it.copy(host = "131.186.56.232", remotePort = 443) }
        val activity = Robolectric.buildActivity(Shadowsocks::class.java).setup().get()
        val settings = activity.supportFragmentManager.findFragmentById(R.id.settings_container) as ShadowsocksSettings

        val server = settings.findPreference<SummaryEditTextPreference>("proxy")

        assertNotNull(server)
        assertEquals("131.186.56.232", server!!.text)
        assertEquals("131.186.56.232", server.summary)
        assertTrue(server.callChangeListener("203.0.113.8"))
        assertEquals("203.0.113.8", AppServices.profileRepository.currentProfile.value.host)
        assertEquals(443, AppServices.profileRepository.currentProfile.value.remotePort)
    }

    @Test
    fun launchesProfileManagerActivity() {
        val activity = Robolectric.buildActivity(ProfileManagerActivity::class.java).setup().get()
        assertNotNull(activity.findViewById(R.id.profilesList))
        assertTrue(activity.findViewById<android.view.View>(R.id.menu).isShown)
        assertEquals(3, countFloatingActionButtons(activity.findViewById(R.id.menu)))
    }

    @Test
    fun profileShareCopiesSingleSsrLinkToClipboard() {
        val activity = Robolectric.buildActivity(ProfileManagerActivity::class.java).setup().get()
        val profile = ProfileEntity(
            id = 987,
            name = "Share Target",
            host = "example.com",
            password = "secret",
            method = "none",
            protocol = "auth_chain_d",
            obfs = "tls1.2_ticket_auth",
        )
        val adapter = ProfileListAdapter(
            selectedId = { profile.id },
            onProfileSelected = {},
        ).apply {
            submit(listOf(profile))
        }
        val holder = adapter.onCreateViewHolder(FrameLayout(activity), 0)

        adapter.onBindViewHolder(holder, 0)
        holder.itemView.findViewById<View>(R.id.share).performClick()

        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        assertEquals(profile.toSsrUri(), clipboard.primaryClip?.getItemAt(0)?.coerceToText(activity).toString())
    }

    @Test
    fun profileLongPressRequestsDelete() {
        val activity = Robolectric.buildActivity(ProfileManagerActivity::class.java).setup().get()
        val profile = ProfileEntity(
            id = 988,
            name = "Delete Target",
            host = "example.com",
            password = "secret",
            method = "none",
            protocol = "auth_chain_d",
            obfs = "tls1.2_ticket_auth",
        )
        var requestedDelete: ProfileEntity? = null
        val adapter = ProfileListAdapter(
            selectedId = { profile.id },
            onProfileSelected = {},
            onProfileDeleteRequested = { requestedDelete = it },
        ).apply {
            submit(listOf(profile))
        }
        val holder = adapter.onCreateViewHolder(FrameLayout(activity), 0)

        adapter.onBindViewHolder(holder, 0)

        assertTrue(holder.itemView.performLongClick())
        assertEquals(profile, requestedDelete)
    }

    @Test
    fun repositoryDeletesProfileAndMovesSelection() {
        val created = AppServices.profileRepository.addProfile(
            ProfileEntity(
                name = "Delete Repository Target",
                host = "example.com",
                password = "secret",
                method = "none",
                protocol = "auth_chain_d",
                obfs = "tls1.2_ticket_auth",
            ),
        )

        assertTrue(AppServices.profileRepository.deleteProfile(created.id))

        assertFalse(AppServices.profileRepository.profiles.value.any { it.id == created.id })
        assertFalse(AppServices.profileRepository.currentProfileId.value == created.id)
    }

    @Test
    fun settingsHidesUnsupportedPhaseOneEntries() {
        val activity = Robolectric.buildActivity(Shadowsocks::class.java).setup().get()
        val settings = activity.supportFragmentManager.findFragmentById(R.id.settings_container) as ShadowsocksSettings

        assertNotNull(settings.findPreference<SwitchPreferenceCompat>("isAutoConnect"))
        assertNull(settings.findPreference<androidx.preference.Preference>("tcp_fastopen"))
        assertNull(settings.findPreference<androidx.preference.Preference>("isNAT"))
        assertNull(settings.findPreference<androidx.preference.Preference>("aclupdate"))
    }

    @Test
    fun settingsDisablesUnsupportedFrontProxyAndUdpControls() {
        val activity = Robolectric.buildActivity(Shadowsocks::class.java).setup().get()
        val settings = activity.supportFragmentManager.findFragmentById(R.id.settings_container) as ShadowsocksSettings

        val udpDns = settings.findPreference<SwitchPreferenceCompat>("isUdpDns")
        val udp0Rtt = settings.findPreference<SwitchPreferenceCompat>("udp0Rtt")
        val frontProxy = settings.findPreference<Preference>("frontproxy")

        assertNotNull(udpDns)
        assertNotNull(udp0Rtt)
        assertNotNull(frontProxy)
        assertFalse(udpDns!!.isEnabled)
        assertFalse(udp0Rtt!!.isEnabled)
        assertFalse(frontProxy!!.isEnabled)
    }

    @Test
    fun settingsKeepsUdp0RttCheckedWhenCurrentObfsDoesNotSupportIt() {
        AppServices.profileRepository.updateCurrentProfile {
            it.copy(obfs = "tls1.2_ticket_auth", udp0Rtt = true)
        }
        val activity = Robolectric.buildActivity(Shadowsocks::class.java).setup().get()
        val settings = activity.supportFragmentManager.findFragmentById(R.id.settings_container) as ShadowsocksSettings

        val udp0Rtt = settings.findPreference<SwitchPreferenceCompat>("udp0Rtt")

        assertNotNull(udp0Rtt)
        assertFalse(udp0Rtt!!.isEnabled)
        assertTrue(udp0Rtt.isChecked)
    }

    @Test
    fun settingsEnablesUdp0RttForTls13Obfs() {
        AppServices.profileRepository.updateCurrentProfile {
            it.copy(obfs = "tls1.3_ticket_auth", udp0Rtt = true)
        }
        val activity = Robolectric.buildActivity(Shadowsocks::class.java).setup().get()
        val settings = activity.supportFragmentManager.findFragmentById(R.id.settings_container) as ShadowsocksSettings

        val udp0Rtt = settings.findPreference<SwitchPreferenceCompat>("udp0Rtt")

        assertNotNull(udp0Rtt)
        assertTrue(udp0Rtt!!.isEnabled)
        assertTrue(udp0Rtt.isChecked)
    }

    @Test
    fun settingsShowsProxyGfwListRouteOption() {
        val activity = Robolectric.buildActivity(Shadowsocks::class.java).setup().get()
        val settings = activity.supportFragmentManager.findFragmentById(R.id.settings_container) as ShadowsocksSettings

        val route = settings.findPreference<DropDownPreference>("route")

        assertNotNull(route)
        assertTrue(route!!.entries.any { it.toString() == "Proxy GFWList" })
        assertTrue(route.entryValues.any { it.toString() == "gfwlist" })
        assertTrue(activity.resources.getStringArray(R.array.route_entry).any { it == "Proxy GFWList" })
    }

    @Test
    fun settingsBindsAndPersistsVpnMtu() {
        val activity = Robolectric.buildActivity(Shadowsocks::class.java).setup().get()
        val settings = activity.supportFragmentManager.findFragmentById(R.id.settings_container) as ShadowsocksSettings

        val vpnMtu = settings.findPreference<DropDownPreference>("vpn_mtu")

        assertNotNull(vpnMtu)
        assertTrue(vpnMtu!!.entryValues.any { it.toString() == "1500" })
        assertTrue(vpnMtu.entryValues.any { it.toString() == "9000" })
        assertTrue(vpnMtu.callChangeListener("1500"))
        assertEquals(1500, AppServices.appSettingsStore.state.value.vpnMtu)
        AppServices.appSettingsStore.setVpnMtu(9000)
    }

    @Test
    fun settingsPersistsProxiedLanAddressesAndRefusesOthers() {
        val activity = Robolectric.buildActivity(Shadowsocks::class.java).setup().get()
        val settings = activity.supportFragmentManager.findFragmentById(R.id.settings_container) as ShadowsocksSettings

        val addresses = settings.findPreference<SummaryEditTextPreference>("proxied_lan_addresses")

        assertNotNull(addresses)
        assertEquals(activity.getString(R.string.proxied_lan_addresses_example), addresses!!.summary)
        assertTrue(addresses.callChangeListener("192.168.1.201"))
        assertFalse(addresses.callChangeListener("8.8.8.8"))
        assertEquals("192.168.1.201", AppServices.appSettingsStore.state.value.proxiedLanAddresses)
        AppServices.appSettingsStore.setProxiedLanAddresses("")
    }

    @Test
    fun appManagerApplyAllCopiesPerAppSettingsToEveryProfile() {
        AppServices.profileRepository.addProfile(
            ProfileEntity(
                name = "Apply all target",
                host = "127.0.0.1",
                password = "secret",
                method = "none",
                protocol = "auth_chain_d",
                obfs = "tls1.2_ticket_auth",
            ),
        )
        AppServices.profileRepository.updateCurrentProfile {
            it.copy(proxyApps = true, bypass = true, individual = "com.example.a\ncom.example.b")
        }
        val activity = Robolectric.buildActivity(AppManager::class.java).setup().get()

        assertTrue(activity.onOptionsItemSelected(RoboMenuItem(R.id.action_apply_all)))

        assertTrue(
            AppServices.profileRepository.profiles.value.all { profile ->
                profile.proxyApps && profile.bypass && profile.individual == "com.example.a\ncom.example.b"
            },
        )
    }

    @Test
    fun launchesAboutActivity() {
        val activity = Robolectric.buildActivity(AboutActivity::class.java).setup().get()
        assertNotNull(activity.findViewById(R.id.aboutWebView))
    }

    @Test
    fun launchesQuickSwitchActivity() {
        val activity = Robolectric.buildActivity(ShadowsocksQuickSwitchActivity::class.java).setup().get()
        assertNotNull(activity.findViewById(R.id.profilesList))
    }

    private fun countFloatingActionButtons(root: View): Int {
        val isFab = root.javaClass.name == "com.github.clans.fab.FloatingActionButton"
        if (root !is ViewGroup) return if (isFab) 1 else 0
        var count = if (isFab) 1 else 0
        for (index in 0 until root.childCount) {
            count += countFloatingActionButtons(root.getChildAt(index))
        }
        return count
    }

    private fun renderTunnelState(activity: Shadowsocks, state: TunnelState) {
        Shadowsocks::class.java.getDeclaredMethod("renderTunnelState", TunnelState::class.java).apply {
            isAccessible = true
            invoke(activity, state)
        }
    }
}
