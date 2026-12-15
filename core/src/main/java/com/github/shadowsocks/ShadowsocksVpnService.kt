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
import android.os.Handler
import android.os.IBinder
import android.os.Looper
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

        // Outlasts the 30-second linger period of AOSP; see onUnderlyingCapabilities.
        private const val MOBILE_DATA_WATCH_MILLIS = 35_000L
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
    @Volatile
    private var underlyingNetwork: Network? = null

    // Whether the default network was Wi-Fi at its last report, or null before
    // the first report after the listener starts.
    @Volatile
    private var underlyingOnWifi: Boolean? = null

    // True while the service outlives an automatic stop; see onUnderlyingCapabilities.
    @Volatile
    private var watchingForMobileData = false
    private val mainHandler = Handler(Looper.getMainLooper())
    private val endMobileDataWatch = Runnable { finishMobileDataWatch() }
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            useUnderlyingNetwork(network)
            scheduleNetworkChangedNotification("available")
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            onUnderlyingCapabilities(networkCapabilities)
        }

        override fun onLost(network: Network) {
            if (underlyingNetwork == network) useUnderlyingNetwork(null)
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
    }

    override fun onBind(intent: Intent): IBinder? {
        return if (intent.action == SERVICE_INTERFACE) super.onBind(intent) else null
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startRuntime()
            ACTION_STOP -> stopRuntime(AfterStop.StopService)
            else -> stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    override fun onRevoke() {
        stopRuntime(AfterStop.StopService)
    }

    override fun onDestroy() {
        stopRuntime(AfterStop.LeaveForeground, async = false)
        scope.cancel()
        super.onDestroy()
    }

    private fun startRuntime() {
        if (runtimeStartInProgress || engine != null) return
        cancelMobileDataWatch()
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
                    failStartup(profile, "VPN mode currently requires UDP DNS.", generation)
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

    /** What the service does once the runtime it stops is cleaned up. */
    private enum class AfterStop {
        StopService,

        /** Leaves the foreground only, for a service that is already being destroyed. */
        LeaveForeground,

        /** Stays in the foreground with the network listener; see onUnderlyingCapabilities. */
        WatchForMobileData,
    }

    private fun stopRuntime(afterStop: AfterStop, async: Boolean = true) {
        cancelMobileDataWatch()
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
                when (afterStop) {
                    // On the main thread, where startRuntime() runs: a start
                    // that got in first has moved the generation on, and a
                    // later one cancels the watch.
                    AfterStop.WatchForMobileData -> mainHandler.post {
                        if (runtimeGeneration.get() == generation) startMobileDataWatch()
                    }
                    AfterStop.StopService,
                    AfterStop.LeaveForeground,
                    -> {
                        stopNetworkChangeListener()
                        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                        if (afterStop == AfterStop.StopService) stopSelf()
                    }
                }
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
        runCatching { vpnInterface?.close() }
        vpnInterface = null
    }

    private fun createEngine(): RustLocalProxyEngine {
        return RustLocalProxyEngine(
            context = this,
            validator = validator,
        )
    }

    /**
     * Follows the system default among non-VPN networks, which is the network
     * that the protected sockets use. From Android 9 the default network
     * callback of an app inside the VPN reports the VPN itself, so Android 9
     * to 11 file a request instead (which needs CHANGE_NETWORK_STATE): the
     * single best network, which is the default, satisfies it. Android 12
     * added a callback for exactly that best network.
     */
    private fun startNetworkChangeListener() {
        if (networkCallbackRegistered) return
        runCatching {
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
                    connectivityManager.registerBestMatchingNetworkCallback(
                        underlyingNetworkRequest,
                        networkCallback,
                        mainHandler,
                    )
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.P ->
                    connectivityManager.requestNetwork(underlyingNetworkRequest, networkCallback, mainHandler)
                else -> connectivityManager.registerDefaultNetworkCallback(networkCallback, mainHandler)
            }
            networkCallbackRegistered = true
        }.onFailure { error ->
            Log.w(TAG, "Failed to register network change callback", error)
        }
    }

    private fun stopNetworkChangeListener() {
        networkEventSequence.incrementAndGet()
        underlyingNetwork = null
        underlyingOnWifi = null
        if (!networkCallbackRegistered) return
        runCatching { connectivityManager.unregisterNetworkCallback(networkCallback) }
        networkCallbackRegistered = false
    }

    /**
     * Declares which real network carries the tunnel. The VPN network
     * otherwise advertises only TRANSPORT_VPN, so an app deciding by
     * transport or metered state -- a "wifi only" download, say -- cannot see
     * what is underneath it.
     *
     * The callback follows the system default among non-VPN networks, which
     * is what the protected sockets use. Null restores the system default,
     * which is what the framework assumes when this is never called at all.
     */
    private fun useUnderlyingNetwork(network: Network?) {
        underlyingNetwork = network
        runCatching { setUnderlyingNetworks(network?.let { arrayOf(it) }) }
            .onFailure { error ->
                Log.d(TAG, "Failed to declare the underlying network", error)
            }
    }

    /**
     * The stop side of [NetworkAutoSwitch]: stops the tunnel at once when the
     * default network moves from another network onto Wi-Fi. Only a move
     * counts, so a tunnel that the user starts on Wi-Fi stays up, just as a
     * tunnel that the user stops on mobile data stays down until the next
     * move. A spell with no network in between does not reset the last known
     * transport.
     *
     * After that stop the service stays in the foreground for
     * [MOBILE_DATA_WATCH_MILLIS] and keeps this listener, and restarts the
     * tunnel if mobile data takes the default back. The start trigger cannot
     * cover that period: mobile data that has just lost the default keeps its
     * foreground capability while the system lingers it (30 seconds in AOSP),
     * so a Wi-Fi drop then does not make it newly match. Listening without a
     * foreground service would not hold either: Android 14 and later freeze
     * cached processes after a few seconds.
     */
    private fun onUnderlyingCapabilities(capabilities: NetworkCapabilities) {
        val onWifi = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        val previous = underlyingOnWifi
        underlyingOnWifi = onWifi
        when {
            // startRuntime() ends the watch; until then, repeated reports hit
            // the tunnel controller, which ignores a start while one runs.
            watchingForMobileData && capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ->
                scope.launch {
                    if (!AppServices.appSettingsStore.readNetworkAutoSwitch()) return@launch
                    AppServices.tunnelController.startPreparedTunnel(this@ShadowsocksVpnService)
                }
            previous == false && onWifi -> scope.launch {
                if (!AppServices.appSettingsStore.readNetworkAutoSwitch()) return@launch
                // The listener outlives a user stop until its cleanup ends;
                // that stop must not turn into a watch.
                if (engine == null && !runtimeStartInProgress) return@launch
                stopRuntime(AfterStop.WatchForMobileData)
            }
        }
    }

    private fun startMobileDataWatch() {
        watchingForMobileData = true
        startForegroundCompat(TunnelState())
        mainHandler.postDelayed(endMobileDataWatch, MOBILE_DATA_WATCH_MILLIS)
    }

    private fun finishMobileDataWatch() {
        watchingForMobileData = false
        stopNetworkChangeListener()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun cancelMobileDataWatch() {
        watchingForMobileData = false
        mainHandler.removeCallbacks(endMobileDataWatch)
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
            runtimeEngine.attachTunFd(tun.fileDescriptor).getOrThrow()
            // ssrr-local carries the whole tunnel, and the VPN interface stays
            // up if it dies, so without this the tunnel keeps reporting
            // Connected while dropping every packet.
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
        stopRuntime(AfterStop.StopService)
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
