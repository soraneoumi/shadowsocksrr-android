package com.github.shadowsocks

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.SwitchPreferenceCompat
import androidx.lifecycle.lifecycleScope
import com.github.shadowsocks.core.compat.ProfileCompatibilityValidator
import com.github.shadowsocks.core.data.entity.ProfileEntity
import com.github.shadowsocks.core.protocol.KariCredential
import com.github.shadowsocks.preferences.DropDownPreference
import com.github.shadowsocks.preferences.NumberPickerPreference
import com.github.shadowsocks.preferences.PasswordEditTextPreference
import com.github.shadowsocks.preferences.SummaryEditTextPreference
import kotlinx.coroutines.launch

class ShadowsocksSettings : PreferenceFragmentCompat() {
    private var coreDnsDefaults: CoreDnsDefaults? = null

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.pref_all, rootKey)
        syncListEntries()
        bindProfile(AppServices.profileRepository.currentProfile.value)
        bindAppSettings(AppServices.appSettingsStore.state.value)
        installListeners()
        loadCoreDnsDefaults()
    }

    override fun onResume() {
        super.onResume()
        bindProfile(AppServices.profileRepository.currentProfile.value)
        bindAppSettings(AppServices.appSettingsStore.state.value)
    }

    private fun syncListEntries() {
        findPreference<DropDownPreference>("encMethod")?.apply {
            entries = SupportedOptions.methods.toTypedArray()
            entryValues = SupportedOptions.methods.toTypedArray()
        }
        findPreference<DropDownPreference>("protocol")?.apply {
            entries = SupportedOptions.protocols.toTypedArray()
            entryValues = SupportedOptions.protocols.toTypedArray()
        }
        findPreference<DropDownPreference>("obfs")?.apply {
            entries = SupportedOptions.obfs.toTypedArray()
            entryValues = SupportedOptions.obfs.toTypedArray()
        }
        findPreference<DropDownPreference>("route")?.apply {
            entries = resources.getStringArray(R.array.route_entry)
            entryValues = SupportedOptions.routes.toTypedArray()
        }
    }

    private fun bindProfile(profile: ProfileEntity) {
        findPreference<SummaryEditTextPreference>("groupName")?.apply {
            text = profile.urlGroup
        }
        findPreference<SummaryEditTextPreference>("profileName")?.apply {
            text = profile.name
        }
        findPreference<SummaryEditTextPreference>("proxy")?.apply {
            text = profile.host
        }
        findPreference<NumberPickerPreference>("remotePortNum")?.apply {
            text = profile.remotePort.toString()
        }
        findPreference<NumberPickerPreference>("localPortNum")?.apply {
            text = profile.localPort.toString()
        }
        findPreference<PasswordEditTextPreference>("sitekey")?.apply {
            text = profile.password
        }
        findPreference<DropDownPreference>("encMethod")?.apply {
            value = profile.method
            summary = profile.method
        }
        findPreference<DropDownPreference>("protocol")?.apply {
            value = profile.protocol
            summary = profile.protocol
        }
        findPreference<SummaryEditTextPreference>("protocol_param")?.apply {
            text = profile.protocolParam
        }
        bindProtocolParamHint(profile.protocol)
        findPreference<DropDownPreference>("obfs")?.apply {
            value = profile.obfs
            summary = profile.obfs
        }
        findPreference<SummaryEditTextPreference>("obfs_param")?.apply {
            text = profile.obfsParam
        }
        bindUdp0RttPreference(profile)
        findPreference<DropDownPreference>("route")?.apply {
            value = profile.route
            summary = profile.route
        }
        findPreference<SwitchPreferenceCompat>("isIpv6")?.isChecked = profile.ipv6
        findPreference<SwitchPreferenceCompat>("isProxyApps")?.isChecked = profile.proxyApps
        findPreference<SwitchPreferenceCompat>("isUdpDns")?.isChecked = profile.udpdns
        findPreference<SwitchPreferenceCompat>("isUdpDns")?.isEnabled = false
        findPreference<SummaryEditTextPreference>("china_dns")?.apply {
            fallbackText = coreDnsDefaults?.china
            text = profile.chinaDns
        }
        findPreference<SummaryEditTextPreference>("dns")?.apply {
            fallbackText = coreDnsDefaults?.remote
            text = profile.dns
        }
    }

    /** kari_klwe_sha256 carries its PSK credential in the protocol param; say so where it is typed. */
    private fun bindProtocolParamHint(protocol: String) {
        findPreference<SummaryEditTextPreference>("protocol_param")?.fallbackText =
            if (KariCredential.isKari(protocol)) getString(R.string.protocol_param_summary_kari) else null
    }

    private fun bindAppSettings(settings: AppSettings) {
        findPreference<SwitchPreferenceCompat>("isAutoConnect")?.isChecked = settings.autoConnect
        findPreference<SwitchPreferenceCompat>("isNetworkAutoSwitch")?.isChecked = settings.networkAutoSwitch
        findPreference<DropDownPreference>("vpn_mtu")?.apply {
            val value = settings.vpnMtu.toString()
            this.value = value
            summary = value
        }
        findPreference<SummaryEditTextPreference>("proxied_lan_addresses")?.apply {
            fallbackText = getString(R.string.proxied_lan_addresses_example)
            text = settings.proxiedLanAddresses
        }
        findPreference<SummaryEditTextPreference>("acl_file_url")?.apply {
            text = settings.customAclUrl
        }
        findPreference<SummaryEditTextPreference>("gfwlist_url")?.apply {
            text = settings.gfwListUrl
        }
        findPreference<SummaryEditTextPreference>("china_ipv4_route_url")?.apply {
            text = settings.chinaIpv4RouteUrl
        }
        findPreference<SummaryEditTextPreference>("china_ipv6_route_url")?.apply {
            text = settings.chinaIpv6RouteUrl
        }
    }

    private fun installListeners() {
        findPreference<Preference>("about")?.setOnPreferenceClickListener {
            startActivity(Intent(requireContext(), AboutActivity::class.java))
            true
        }
        findPreference<Preference>("logcat")?.setOnPreferenceClickListener {
            startActivity(Intent(requireContext(), LogcatActivity::class.java))
            true
        }
        findPreference<Preference>("ignore_battery_optimization")?.setOnPreferenceClickListener {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            true
        }
        findPreference<Preference>("recovery")?.setOnPreferenceClickListener {
            AppServices.profileRepository.updateCurrentProfile {
                it.copy(
                    host = "",
                    remotePort = 8388,
                    localPort = 1080,
                    password = "",
                    method = "none",
                    protocol = "auth_chain_d",
                    protocolParam = "",
                    obfs = "tls1.2_ticket_auth",
                    obfsParam = "",
                    dns = "",
                    chinaDns = "",
                    ipv6 = false,
                    udpdns = true,
                    proxyApps = false,
                    bypass = false,
                    individual = "",
                    route = "all_proxy",
                    urlGroup = "",
                )
            }
            bindProfile(AppServices.profileRepository.currentProfile.value)
            true
        }
        findPreference<Preference>("frontproxy")?.setOnPreferenceClickListener {
            false
        }
        findPreference<Preference>("frontproxy")?.isEnabled = false
        findPreference<SummaryEditTextPreference>("groupName")?.setOnPreferenceChangeListener { preference, newValue ->
            val value = newValue?.toString().orEmpty()
            AppServices.profileRepository.updateCurrentProfile { it.copy(urlGroup = value) }
            (preference as SummaryEditTextPreference).text = value
            true
        }
        findPreference<SummaryEditTextPreference>("profileName")?.setOnPreferenceChangeListener { preference, newValue ->
            val value = newValue?.toString().orEmpty()
            AppServices.profileRepository.updateCurrentProfile { it.copy(name = value) }
            (preference as SummaryEditTextPreference).text = value
            true
        }
        findPreference<SummaryEditTextPreference>("proxy")?.setOnPreferenceChangeListener { preference, newValue ->
            val value = newValue?.toString().orEmpty()
            AppServices.profileRepository.updateCurrentProfile { it.copy(host = value) }
            (preference as SummaryEditTextPreference).text = value
            true
        }
        findPreference<NumberPickerPreference>("remotePortNum")?.setOnPreferenceChangeListener { preference, newValue ->
            if (!(preference as NumberPickerPreference).isValidNumber(newValue?.toString())) {
                Toast.makeText(requireContext(), "Remote port must be within 1..65535.", Toast.LENGTH_SHORT).show()
                return@setOnPreferenceChangeListener false
            }
            val value = newValue?.toString()?.toIntOrNull() ?: return@setOnPreferenceChangeListener false
            AppServices.profileRepository.updateCurrentProfile { it.copy(remotePort = value) }
            preference.text = value.toString()
            true
        }
        findPreference<NumberPickerPreference>("localPortNum")?.setOnPreferenceChangeListener { preference, newValue ->
            if (!(preference as NumberPickerPreference).isValidNumber(newValue?.toString())) {
                Toast.makeText(
                    requireContext(),
                    "Local port must be within 1025..${ProfileCompatibilityValidator.MAX_LOCAL_PORT}.",
                    Toast.LENGTH_SHORT,
                ).show()
                return@setOnPreferenceChangeListener false
            }
            val value = newValue?.toString()?.toIntOrNull() ?: return@setOnPreferenceChangeListener false
            AppServices.profileRepository.updateCurrentProfile { it.copy(localPort = value) }
            preference.text = value.toString()
            true
        }
        findPreference<PasswordEditTextPreference>("sitekey")?.setOnPreferenceChangeListener { preference, newValue ->
            val value = newValue?.toString().orEmpty()
            AppServices.profileRepository.updateCurrentProfile { it.copy(password = value) }
            (preference as PasswordEditTextPreference).text = value
            true
        }
        findPreference<DropDownPreference>("encMethod")?.setOnPreferenceChangeListener { preference, newValue ->
            val value = newValue?.toString().orEmpty()
            AppServices.profileRepository.updateCurrentProfile { it.copy(method = value) }
            preference.summary = value
            true
        }
        findPreference<DropDownPreference>("protocol")?.setOnPreferenceChangeListener { preference, newValue ->
            val value = newValue?.toString().orEmpty()
            AppServices.profileRepository.updateCurrentProfile { it.copy(protocol = value) }
            preference.summary = value
            bindProtocolParamHint(value)
            true
        }
        findPreference<SummaryEditTextPreference>("protocol_param")?.setOnPreferenceChangeListener { preference, newValue ->
            val value = newValue?.toString().orEmpty()
            AppServices.profileRepository.updateCurrentProfile { it.copy(protocolParam = value) }
            (preference as SummaryEditTextPreference).text = value
            true
        }
        findPreference<DropDownPreference>("obfs")?.setOnPreferenceChangeListener { preference, newValue ->
            val value = newValue?.toString().orEmpty()
            AppServices.profileRepository.updateCurrentProfile { it.copy(obfs = value) }
            preference.summary = value
            bindUdp0RttPreference(
                AppServices.profileRepository.currentProfile.value.copy(obfs = value),
            )
            true
        }
        findPreference<SummaryEditTextPreference>("obfs_param")?.setOnPreferenceChangeListener { preference, newValue ->
            val value = newValue?.toString().orEmpty()
            AppServices.profileRepository.updateCurrentProfile { it.copy(obfsParam = value) }
            (preference as SummaryEditTextPreference).text = value
            true
        }
        findPreference<SwitchPreferenceCompat>("udp0Rtt")?.setOnPreferenceChangeListener { _, newValue ->
            AppServices.profileRepository.updateCurrentProfile { it.copy(udp0Rtt = newValue as Boolean) }
            true
        }
        findPreference<DropDownPreference>("route")?.setOnPreferenceChangeListener { preference, newValue ->
            val value = newValue?.toString().orEmpty()
            AppServices.profileRepository.updateCurrentProfile { it.copy(route = value) }
            preference.summary = value
            true
        }
        findPreference<SwitchPreferenceCompat>("isIpv6")?.setOnPreferenceChangeListener { _, newValue ->
            AppServices.profileRepository.updateCurrentProfile { it.copy(ipv6 = newValue as Boolean) }
            true
        }
        findPreference<SwitchPreferenceCompat>("isProxyApps")?.setOnPreferenceChangeListener { _, newValue ->
            startActivity(Intent(requireContext(), AppManager::class.java))
            AppServices.profileRepository.updateCurrentProfile { it.copy(proxyApps = newValue as Boolean) }
            true
        }
        findPreference<SwitchPreferenceCompat>("isUdpDns")?.setOnPreferenceChangeListener { _, _ ->
            false
        }
        findPreference<SummaryEditTextPreference>("china_dns")?.setOnPreferenceChangeListener { preference, newValue ->
            val value = newValue?.toString().orEmpty()
            AppServices.profileRepository.updateCurrentProfile { it.copy(chinaDns = value) }
            (preference as SummaryEditTextPreference).text = value
            true
        }
        findPreference<SummaryEditTextPreference>("dns")?.setOnPreferenceChangeListener { preference, newValue ->
            val value = newValue?.toString().orEmpty()
            AppServices.profileRepository.updateCurrentProfile { it.copy(dns = value) }
            (preference as SummaryEditTextPreference).text = value
            true
        }
        findPreference<SwitchPreferenceCompat>("isAutoConnect")?.setOnPreferenceChangeListener { _, newValue ->
            AppServices.appSettingsStore.setAutoConnect(newValue as Boolean)
            true
        }
        findPreference<SwitchPreferenceCompat>("isNetworkAutoSwitch")?.let { preference ->
            if (NetworkAutoSwitch.isSupported) {
                preference.setOnPreferenceChangeListener { _, newValue ->
                    NetworkAutoSwitch.setEnabled(requireContext(), newValue as Boolean)
                    true
                }
            } else {
                preference.isVisible = false
            }
        }
        findPreference<DropDownPreference>("vpn_mtu")?.setOnPreferenceChangeListener { preference, newValue ->
            val value = newValue?.toString()?.toIntOrNull() ?: AppSettingsStore.DEFAULT_VPN_MTU
            AppServices.appSettingsStore.setVpnMtu(value)
            val normalized = AppServices.appSettingsStore.state.value.vpnMtu.toString()
            (preference as DropDownPreference).value = normalized
            preference.summary = normalized
            true
        }
        findPreference<SummaryEditTextPreference>("proxied_lan_addresses")?.setOnPreferenceChangeListener { _, newValue ->
            try {
                AppServices.appSettingsStore.setProxiedLanAddresses(newValue?.toString().orEmpty())
                true
            } catch (_: IllegalArgumentException) {
                Toast.makeText(requireContext(), R.string.proxied_lan_addresses_invalid, Toast.LENGTH_LONG).show()
                false
            }
        }
        findPreference<SummaryEditTextPreference>("acl_file_url")?.setOnPreferenceChangeListener {
            preference,
            newValue,
            ->
            val value = newValue?.toString().orEmpty()
            AppServices.appSettingsStore.setCustomAclUrl(value)
            (preference as SummaryEditTextPreference).text = value
            true
        }
        findPreference<SummaryEditTextPreference>("gfwlist_url")?.setOnPreferenceChangeListener {
            preference,
            newValue,
            ->
            val value = newValue?.toString().orEmpty()
            AppServices.appSettingsStore.setGfwListUrl(value)
            (preference as SummaryEditTextPreference).text = value
            true
        }
        findPreference<SummaryEditTextPreference>("china_ipv4_route_url")?.setOnPreferenceChangeListener {
            preference,
            newValue,
            ->
            val value = newValue?.toString().orEmpty()
            AppServices.appSettingsStore.setChinaIpv4RouteUrl(value)
            (preference as SummaryEditTextPreference).text = value
            true
        }
        findPreference<SummaryEditTextPreference>("china_ipv6_route_url")?.setOnPreferenceChangeListener {
            preference,
            newValue,
            ->
            val value = newValue?.toString().orEmpty()
            AppServices.appSettingsStore.setChinaIpv6RouteUrl(value)
            (preference as SummaryEditTextPreference).text = value
            true
        }

    }

    private fun bindUdp0RttPreference(profile: ProfileEntity) {
        val supported = profile.obfs.trim().lowercase() == "tls1.3_ticket_auth"
        findPreference<SwitchPreferenceCompat>("udp0Rtt")?.apply {
            isEnabled = supported
            isChecked = profile.udp0Rtt
        }
    }

    private fun loadCoreDnsDefaults() {
        lifecycleScope.launch {
            AppServices.coreDnsDefaultsProvider.load()
                .onSuccess { defaults ->
                    coreDnsDefaults = defaults
                    bindProfile(AppServices.profileRepository.currentProfile.value)
                }
                .onFailure { error ->
                    Log.w(TAG, "Unable to read ssrr-local DNS defaults", error)
                }
        }
    }

    private companion object {
        const val TAG = "ShadowsocksSettings"
    }
}
