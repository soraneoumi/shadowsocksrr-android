package com.github.shadowsocks

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.Build
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import com.github.shadowsocks.core.compat.ProfileCompatibilityValidator
import com.github.shadowsocks.core.data.entity.ProfileEntity
import com.github.shadowsocks.core.route.RouteMode
import com.github.shadowsocks.core.runtime.LocalProxyEngine
import com.github.shadowsocks.core.runtime.ProxyEngineConfig
import com.github.shadowsocks.core.runtime.TrafficSnapshot
import com.github.shadowsocks.nativebridge.Tun2SocksConfig
import com.github.shadowsocks.nativebridge.Tun2SocksRunner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class ShadowsocksVpnService : VpnService() {
    companion object {
        const val ACTION_START = "com.github.shadowsocks.action.START"
        const val ACTION_STOP = "com.github.shadowsocks.action.STOP"
        private const val PRIVATE_VLAN4_CLIENT = "172.19.0.1"
        private const val PRIVATE_VLAN4_DNS = "172.19.0.2"
        private const val PRIVATE_VLAN4_PREFIX_LENGTH = 30
        private const val PRIVATE_VLAN6_CLIENT = "fdfe:dcba:9876::1"
        private const val PRIVATE_VLAN6_PREFIX_LENGTH = 126
        private const val TRAFFIC_UPDATE_INTERVAL_MILLIS = 1_000L
        private const val NETWORK_CHANGE_NOTIFY_DEBOUNCE_MILLIS = 300L
        private const val TAG = "ShadowsocksVpnService"
        private val publishedState = AtomicReference(TunnelState())

        fun intent(context: Context, action: String): Intent {
            return Intent(context, ShadowsocksVpnService::class.java).setAction(action)
        }

        internal fun hasActiveRuntime(): Boolean {
            return when (publishedState.get().status) {
                TunnelStatus.Connecting,
                TunnelStatus.Connected,
                TunnelStatus.Stopping,
                -> true
                TunnelStatus.Idle,
                TunnelStatus.Error,
                -> false
            }
        }

        internal fun currentPublishedState(): TunnelState = publishedState.get()

        internal fun tun2SocksConfig(
            profile: ProfileEntity,
            vpnMtu: Int = AppSettingsStore.DEFAULT_VPN_MTU,
        ): Tun2SocksConfig {
            return Tun2SocksConfig(
                socksServerAddress = "127.0.0.1:${profile.localPort}",
                mtu = vpnMtu,
                enableUdpRelay = true,
                inet6Address = if (profile.ipv6) "$PRIVATE_VLAN6_CLIENT/$PRIVATE_VLAN6_PREFIX_LENGTH" else null,
            )
        }

        internal fun vpnRouteSpecs(
            routeMode: RouteMode,
            ipv6: Boolean,
            publicIpv4Routes: List<String>,
        ): List<VpnRouteSpec> {
            val routes = mutableListOf<VpnRouteSpec>()
            when (routeMode) {
                RouteMode.ALL_PROXY,
                RouteMode.CUSTOM,
                -> {
                    routes += VpnRouteSpec("0.0.0.0", 0)
                    if (ipv6) routes += VpnRouteSpec("::", 0)
                }
                RouteMode.BYPASS_PRIVATE,
                RouteMode.PROXY_GFW,
                -> {
                    publicIpv4Routes.mapNotNull(::parseRouteSpec).forEach(routes::add)
                    if (ipv6) routes += VpnRouteSpec("2000::", 3)
                }
                RouteMode.BYPASS_CN,
                -> {
                    publicIpv4Routes.mapNotNull(::parseRouteSpec).forEach(routes::add)
                    if (ipv6) {
                        routes += VpnRouteSpec("2000::", 3)
                    }
                }
            }
            return routes
        }

        internal fun vpnDnsEndpoint(): DnsEndpoint {
            return DnsEndpoint(PRIVATE_VLAN4_DNS, 53)
        }

        private fun parseRouteSpec(cidr: String): VpnRouteSpec? {
            val parts = cidr.split('/')
            if (parts.size != 2) return null
            val prefix = parts[1].toIntOrNull() ?: return null
            return VpnRouteSpec(parts[0], prefix)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val validator = ProfileCompatibilityValidator()
    private lateinit var connectivityManager: ConnectivityManager
    private lateinit var notification: ServiceNotification
    private lateinit var tun2SocksRunner: Tun2SocksRunner
    private var engine: LocalProxyEngine? = null
    private var trafficJob: Job? = null
    private var vpnInterface: ParcelFileDescriptor? = null
    private var networkCallbackRegistered = false
    private var preserveErrorStateOnStop = false
    private var runtimeStartInProgress = false
    private val runtimeGeneration = AtomicInteger(0)
    private val networkEventSequence = AtomicInteger(0)
    private val underlyingNetworkRequest = NetworkRequest.Builder()
        .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
        .build()
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            scheduleNetworkChangedNotification("available")
        }

        override fun onLost(network: Network) {
            scheduleNetworkChangedNotification("lost")
        }

        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
            scheduleNetworkChangedNotification("link-properties")
        }
    }

    override fun onCreate() {
        super.onCreate()
        connectivityManager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        notification = ServiceNotification(this)
        notification.ensureChannel()
        tun2SocksRunner = Tun2SocksRunner(this)
    }

    override fun onBind(intent: Intent): IBinder? {
        return if (intent.action == SERVICE_INTERFACE) super.onBind(intent) else null
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startRuntime()
            ACTION_STOP -> stopRuntime(stopSelf = true)
            else -> stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    override fun onRevoke() {
        stopRuntime(stopSelf = true)
    }

    override fun onDestroy() {
        stopRuntime(stopSelf = false, async = false)
        scope.cancel()
        super.onDestroy()
    }

    private fun startRuntime() {
        if (runtimeStartInProgress || engine != null) return
        val generation = runtimeGeneration.incrementAndGet()
        runtimeStartInProgress = true
        preserveErrorStateOnStop = false
        val profile = AppServices.profileRepository.currentProfile.value
        val connectingState = TunnelState(
            status = TunnelStatus.Connecting,
            message = "Binding local proxy on 127.0.0.1:${profile.localPort}",
            localPort = profile.localPort,
        )
        publishTunnelState(connectingState)
        startForegroundCompat(connectingState)
        if (VpnService.prepare(this) != null) {
            failStartup(profile, "VPN permission is required.", generation)
            return
        }
        scope.launch {
            var activeEngine: LocalProxyEngine? = null
            try {
                val errors = validator.validationErrors(profile)
                if (errors.isNotEmpty()) {
                    failStartup(profile, errors.joinToString(separator = "\n"), generation)
                    return@launch
                }
                if (!profile.udpdns) {
                    failStartup(profile, "VPN mode currently requires UDP DNS for tun2socks forwarding.", generation)
                    return@launch
                }

                val candidateEngine = createEngine()
                activeEngine = candidateEngine
                val result = candidateEngine.start(ProxyEngineConfig(profile))
                if (result.isSuccess) {
                    if (!isStartupCurrent(generation)) {
                        candidateEngine.stop()
                        activeEngine = null
                        return@launch
                    }
                    val vpnResult = runCatching { establishVpn(profile, generation, candidateEngine) }
                    if (vpnResult.isFailure) {
                        candidateEngine.stop()
                        activeEngine = null
                        failStartup(
                            profile,
                            vpnResult.exceptionOrNull()?.message ?: "Failed to establish VPN",
                            generation,
                        )
                        return@launch
                    }
                    if (!isStartupCurrent(generation)) {
                        closeVpnStack()
                        candidateEngine.stop()
                        activeEngine = null
                        return@launch
                    }
                    engine = candidateEngine
                    activeEngine = null
                    startNetworkChangeListener()
                    val initialTraffic = candidateEngine.trafficSnapshot(SystemClock.elapsedRealtime())
                    publishTunnelState(
                        TunnelState(
                            status = TunnelStatus.Connected,
                            localPort = profile.localPort,
                            traffic = initialTraffic,
                        ),
                    )
                    startTrafficUpdates(candidateEngine, profile, generation, initialTraffic)
                    startForegroundCompat(AppServices.tunnelController.state.value)
                } else {
                    failStartup(profile, result.exceptionOrNull()?.message ?: "Failed to start runtime", generation)
                }
            } finally {
                if (runtimeGeneration.get() == generation) runtimeStartInProgress = false
                activeEngine?.stop()
            }
        }
    }

    private fun stopRuntime(stopSelf: Boolean, async: Boolean = true) {
        val generation = runtimeGeneration.incrementAndGet()
        runtimeStartInProgress = false
        stopTrafficUpdates()
        val activeEngine = engine
        engine = null
        val preserveErrorState = preserveErrorStateOnStop
        val stateBeforeStop = AppServices.tunnelController.state.value
        if (!preserveErrorState && stateBeforeStop.status != TunnelStatus.Idle) {
            publishTunnelState(
                TunnelState(
                    status = TunnelStatus.Stopping,
                    message = "Stopping embedded SSR runtime",
                    localPort = stateBeforeStop.localPort,
                    traffic = stateBeforeStop.traffic,
                ),
            )
        }
        val cleanup: suspend () -> Unit = {
            closeVpnStack()
            val stopJob = activeEngine?.let { engineToStop ->
                scope.launch {
                    val result = runCatching { engineToStop.stop() }
                    result.exceptionOrNull()?.let { error ->
                        Log.w(TAG, "Local proxy engine stop failed", error)
                    }
                    result.getOrNull()?.exceptionOrNull()?.let { error ->
                        Log.w(TAG, "Local proxy engine stop reported failure", error)
                    }
                }
            }
            val stopCompleted = stopJob?.let { job ->
                withTimeoutOrNull(2_000L) {
                    job.join()
                } != null
            } ?: true
            if (!stopCompleted) {
                Log.w(TAG, "Timed out stopping local proxy engine; finishing VPN service stop.")
                stopJob?.cancel()
            }
            if (runtimeGeneration.get() == generation) {
                if (!preserveErrorState) {
                    publishTunnelState(TunnelState())
                } else {
                    val currentState = AppServices.tunnelController.state.value
                    publishedState.set(
                        if (currentState.status == TunnelStatus.Error) {
                            currentState
                        } else {
                            currentState.copy(status = TunnelStatus.Error)
                        },
                    )
                }
                preserveErrorStateOnStop = false
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                if (stopSelf) stopSelf()
            }
        }
        if (async) {
            scope.launch { cleanup() }
        } else {
            runBlocking { cleanup() }
        }
    }

    private fun startTrafficUpdates(
        activeEngine: LocalProxyEngine,
        profile: ProfileEntity,
        generation: Int,
        initialTraffic: TrafficSnapshot,
    ) {
        stopTrafficUpdates()
        trafficJob = scope.launch {
            var previous = initialTraffic
            while (isActive && runtimeGeneration.get() == generation) {
                delay(TRAFFIC_UPDATE_INTERVAL_MILLIS)
                if (engine !== activeEngine || !activeEngine.isRunning()) break
                val current = activeEngine
                    .trafficSnapshot(SystemClock.elapsedRealtime())
                    .withRatesFrom(previous)
                previous = current
                publishTunnelState(
                    TunnelState(
                        status = TunnelStatus.Connected,
                        localPort = profile.localPort,
                        traffic = current,
                    ),
                )
                refreshNotification(current, profile)
            }
        }
    }

    private fun refreshNotification(traffic: TrafficSnapshot, profile: ProfileEntity) {
        val state = TunnelState(
            status = TunnelStatus.Connected,
            localPort = profile.localPort,
            traffic = traffic,
        )
        val builtNotification = notification.build(state)
        NotificationManagerCompat.from(this).notify(ServiceNotification.NOTIFICATION_ID, builtNotification)
    }

    private fun stopTrafficUpdates() {
        trafficJob?.cancel()
        trafficJob = null
    }

    private fun isStartupCurrent(generation: Int): Boolean {
        return runtimeGeneration.get() == generation && runtimeStartInProgress
    }

    private fun closeVpnStack() {
        stopNetworkChangeListener()
        tun2SocksRunner.stop()
        runCatching { vpnInterface?.close() }
        vpnInterface = null
    }

    private fun createEngine(): RustLocalProxyEngine {
        return RustLocalProxyEngine(
            context = this,
            validator = validator,
        )
    }

    private fun startNetworkChangeListener() {
        if (networkCallbackRegistered) return
        runCatching {
            connectivityManager.registerNetworkCallback(underlyingNetworkRequest, networkCallback)
            networkCallbackRegistered = true
        }.onFailure { error ->
            Log.w(TAG, "Failed to register network change callback", error)
        }
    }

    private fun stopNetworkChangeListener() {
        networkEventSequence.incrementAndGet()
        if (!networkCallbackRegistered) return
        runCatching { connectivityManager.unregisterNetworkCallback(networkCallback) }
        networkCallbackRegistered = false
    }

    private fun scheduleNetworkChangedNotification(reason: String) {
        val sequence = networkEventSequence.incrementAndGet()
        scope.launch {
            delay(NETWORK_CHANGE_NOTIFY_DEBOUNCE_MILLIS)
            if (networkEventSequence.get() != sequence) return@launch
            val activeEngine = engine ?: return@launch
            if (!activeEngine.isRunning()) return@launch
            val error = runCatching { activeEngine.notifyNetworkChanged() }
                .fold(
                    onSuccess = { result -> result.exceptionOrNull() },
                    onFailure = { throwable -> throwable },
                )
            if (error != null) {
                Log.d(TAG, "Failed to notify local proxy about network change: $reason", error)
            }
        }
    }

    private suspend fun establishVpn(profile: ProfileEntity, generation: Int, runtimeEngine: RustLocalProxyEngine) {
        try {
            val vpnMtu = AppServices.appSettingsStore.readVpnMtuBlocking()
            val tun = buildTunnel(profile, vpnMtu)
            vpnInterface = tun
            if (runtimeEngine.builtinTunEnabled) {
                runtimeEngine.attachTunFd(tun.fileDescriptor).getOrThrow()
            } else {
                tun2SocksRunner.start(
                    config = tun2SocksConfig(
                        profile = profile,
                        vpnMtu = vpnMtu,
                    ),
                    tunFileDescriptor = tun.fileDescriptor,
                    onFatal = { error ->
                        scope.launch {
                            failRunningTunnel(profile, error, generation)
                        }
                    },
                )
                    .getOrThrow()
            }
            // ssrr-local carries the whole tunnel in both modes, and the VPN
            // interface stays up if it dies, so without this the tunnel keeps
            // reporting Connected while dropping every packet.
            runtimeEngine.watchForUnexpectedExit { code ->
                scope.launch {
                    failRunningTunnel(
                        profile,
                        IllegalStateException("ssrr-local exited unexpectedly with code $code."),
                        generation,
                    )
                }
            }
        } catch (error: Throwable) {
            closeVpnStack()
            throw error
        }
    }

    private fun buildTunnel(profile: ProfileEntity, vpnMtu: Int): ParcelFileDescriptor {
        val builder = Builder()
            .setSession(profile.name.ifBlank { "shadowsocks R" })
            .setMtu(vpnMtu)
            .addAddress(PRIVATE_VLAN4_CLIENT, PRIVATE_VLAN4_PREFIX_LENGTH)

        if (profile.ipv6) {
            builder.addAddress(PRIVATE_VLAN6_CLIENT, PRIVATE_VLAN6_PREFIX_LENGTH)
        }

        applyAppSelection(builder, profile)

        val routeMode = RouteMode.fromValue(profile.route)
        vpnRouteSpecs(
            routeMode = routeMode,
            ipv6 = profile.ipv6,
            publicIpv4Routes = loadVpnPublicIpv4Routes(),
        ).forEach { route ->
            builder.addRoute(route.address, route.prefixLength)
        }
        addProfileDnsServer(builder)

        return builder.establish()
            ?: error("Failed to establish VPN interface.")
    }

    private fun applyAppSelection(builder: Builder, profile: ProfileEntity) {
        if (profile.proxyApps) {
            val packages = profile.individual
                .lineSequence()
                .map(String::trim)
                .filter(String::isNotBlank)
                .distinct()
                .toList()
            var allowedApplications = 0
            var ownPackageAllowed = false
            packages.forEach { packageName ->
                try {
                    if (profile.bypass) {
                        if (packageName != this.packageName) {
                            builder.addDisallowedApplication(packageName)
                        }
                    } else {
                        builder.addAllowedApplication(packageName)
                        allowedApplications += 1
                        if (packageName == this.packageName) ownPackageAllowed = true
                    }
                } catch (_: PackageManager.NameNotFoundException) {
                    Unit
                }
            }
            if (profile.bypass) {
                Unit
            } else if (allowedApplications == 0) {
                error("Per-app proxy is enabled, but no selected applications are installed.")
            } else if (!ownPackageAllowed) {
                builder.addAllowedApplicationIfInstalled(this.packageName)
            }
        }
    }

    private fun Builder.addAllowedApplicationIfInstalled(packageName: String) {
        try {
            addAllowedApplication(packageName)
        } catch (_: PackageManager.NameNotFoundException) {
            Unit
        }
    }

    private fun startForegroundCompat(state: TunnelState) {
        ServiceCompat.startForeground(
            this,
            ServiceNotification.NOTIFICATION_ID,
            notification.build(state),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED
            } else {
                0
            },
        )
    }

    private fun addProfileDnsServer(builder: Builder) {
        val endpoint = vpnDnsEndpoint()
        val address = InetAddress.getByName(endpoint.host)
        builder.addDnsServer(address)
        builder.addRoute(address.hostAddress.orEmpty(), 32)
    }

    private fun loadVpnPublicIpv4Routes(): List<String> {
        return PUBLIC_IPV4_CIDRS.map(Ipv4Cidr::toCidrString)
    }

    private fun failStartup(profile: ProfileEntity, message: String, generation: Int) {
        if (runtimeGeneration.get() != generation) return
        runtimeStartInProgress = false
        preserveErrorStateOnStop = true
        publishTunnelState(
            TunnelState(
                status = TunnelStatus.Error,
                message = message,
                localPort = profile.localPort,
            ),
        )
        stopSelf()
    }

    private fun failRunningTunnel(profile: ProfileEntity, error: Throwable, generation: Int) {
        if (runtimeGeneration.get() != generation) return
        Log.e(TAG, "VPN runtime failed", error)
        preserveErrorStateOnStop = true
        publishTunnelState(
            TunnelState(
                status = TunnelStatus.Error,
                message = error.message ?: "VPN runtime stopped unexpectedly.",
                localPort = profile.localPort,
            ),
        )
        stopRuntime(stopSelf = true)
    }

    private fun publishTunnelState(state: TunnelState) {
        publishedState.set(state)
        AppServices.tunnelController.updateState(state)
    }

}

internal data class VpnRouteSpec(
    val address: String,
    val prefixLength: Int,
)
