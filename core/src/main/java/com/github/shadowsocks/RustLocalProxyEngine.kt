package com.github.shadowsocks

import android.content.Context
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.net.VpnService
import android.os.SystemClock
import android.os.ParcelFileDescriptor
import android.system.Os
import android.util.Log
import com.github.shadowsocks.core.compat.ProfileCompatibilityValidator
import com.github.shadowsocks.core.data.entity.ProfileEntity
import com.github.shadowsocks.core.route.RouteMode
import com.github.shadowsocks.core.runtime.LocalProxyEngine
import com.github.shadowsocks.core.runtime.ProxyEngineConfig
import com.github.shadowsocks.core.runtime.TrafficSnapshot
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class RustLocalProxyEngine(
    private val context: Context,
    private val validator: ProfileCompatibilityValidator,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : LocalProxyEngine {
    @Volatile
    private var process: Process? = null
    private var stdoutThread: Thread? = null
    private var stderrThread: Thread? = null
    private var protectThread: Thread? = null
    private var exitWatchThread: Thread? = null
    @Volatile
    private var protectSocket: LocalSocket? = null
    private var configFile: File? = null
    private var controlSocketFile: File? = null
    private var protectSocketFile: File? = null
    private var tunSocketFile: File? = null

    /**
     * Whether this session's config actually asked ssrr-local to take a tun fd.
     * Callers branch on this rather than re-reading the setting: a toggle
     * flipped between writing the config and establishing the VPN would
     * otherwise leave one side waiting for a handshake the other never starts.
     */
    val builtinTunEnabled: Boolean
        get() = tunSocketFile != null

    override suspend fun start(config: ProxyEngineConfig): Result<Unit> = withContext(dispatcher) {
        stop().getOrThrow()
        try {
            val profile = config.profile
            val errors = validator.validationErrors(profile)
            if (errors.isNotEmpty()) {
                error(errors.joinToString(separator = "\n"))
            }
            val executable = findExecutable()
                ?: error("ssrr-local executable was not found in nativeLibraryDir.")
            val workingDirectory = File(context.noBackupFilesDir, "ssrr-local").apply { mkdirs() }
            val routeMode = RouteMode.fromValue(profile.route)
            val appSettings = AppServices.appSettingsStore.state.value
            val routeAclFile = File(workingDirectory, "runtime.acl")
            val hasRouteAcl = ChinaRouteData.writeRouteAcl(
                context = context,
                destination = routeAclFile,
                routeMode = routeMode,
                settings = appSettings,
            )
            val profileConfig = File(workingDirectory, "config-${profile.localPort}.toml")
            val controlSocket = File(workingDirectory, "control-${profile.localPort}.sock")
            val protectSocket = File(workingDirectory, "protect-${profile.localPort}.sock")
            val tunSocket = File(workingDirectory, "tun-${profile.localPort}.sock")
            val useBuiltinTun = appSettings.useBuiltinTun
            profileConfig.writeText(
                profile.toSsrrLocalToml(
                    serverRemote = profile.toServerRemoteEndpoint(),
                    controlSocketPath = controlSocket.absolutePath,
                    protectSocketPath = protectSocket.absolutePath,
                    customAclFile = routeAclFile.takeIf { hasRouteAcl },
                    vpnMtu = appSettings.vpnMtu,
                    tunFdSocketPath = tunSocket.absolutePath.takeIf { useBuiltinTun },
                ),
                Charsets.UTF_8,
            )
            configFile = profileConfig
            controlSocketFile = controlSocket
            protectSocketFile = protectSocket
            tunSocketFile = tunSocket.takeIf { useBuiltinTun }

            val started = ProcessBuilder(
                executable.absolutePath,
                "--config",
                profileConfig.absolutePath,
            )
                .directory(workingDirectory)
                .redirectErrorStream(false)
                .start()
            process = started
            protectThread = startSocketProtectClient(protectSocket)
            stdoutThread = drain(started.inputStream, error = false)
            stderrThread = drain(started.errorStream, error = true)
            waitUntilReady(started, profile.localPort)
            Result.success(Unit)
        } catch (error: Throwable) {
            runCatching { stop().getOrThrow() }
            Result.failure(error)
        }
    }

    override suspend fun notifyNetworkChanged(): Result<Unit> = withContext(dispatcher) {
        runCatching {
            val socketFile = controlSocketFile ?: return@runCatching
            if (process?.isAlive != true) return@runCatching
            LocalSocket().use { socket ->
                socket.connect(
                    LocalSocketAddress(
                        socketFile.absolutePath,
                        LocalSocketAddress.Namespace.FILESYSTEM,
                    ),
                )
                socket.outputStream.write(NETWORK_CHANGED_COMMAND)
                socket.outputStream.flush()
            }
        }
    }

    // ssrr-local binds the tun fd socket from its own task after `start()` returns, so
    // connecting has to retry until that task catches up instead of failing on the first
    // ECONNREFUSED/ENOENT.
    suspend fun attachTunFd(fd: java.io.FileDescriptor): Result<Unit> = withContext(dispatcher) {
        runCatching {
            val socketFile = tunSocketFile ?: error("Built-in tun is not enabled for this session.")
            val deadline = SystemClock.elapsedRealtime() + TUN_FD_ATTACH_TIMEOUT_MILLIS
            var lastError: Throwable? = null
            while (SystemClock.elapsedRealtime() < deadline) {
                if (process?.isAlive != true) {
                    error("ssrr-local exited before accepting the tun descriptor.")
                }
                try {
                    LocalSocket().use { socket ->
                        socket.connect(
                            LocalSocketAddress(
                                socketFile.absolutePath,
                                LocalSocketAddress.Namespace.FILESYSTEM,
                            ),
                        )
                        // The fd only rides along with the next write, and a zero-length
                        // write carries no ancillary data, so one payload byte is required.
                        socket.setFileDescriptorsForSend(arrayOf(fd))
                        socket.outputStream.write(1)
                        socket.outputStream.flush()
                        val ack = socket.inputStream.read()
                        if (ack != 1) {
                            error("ssrr-local did not acknowledge the tun descriptor (ack=$ack).")
                        }
                    }
                    return@runCatching
                } catch (error: IOException) {
                    lastError = error
                    delay(TUN_FD_ATTACH_RETRY_DELAY_MILLIS)
                }
            }
            throw IOException("Timed out attaching the tun descriptor to ssrr-local", lastError)
        }
    }

    /**
     * Watches for an exit of the ssrr-local process that this engine did not
     * ask for, and reports its exit code.
     *
     * Nothing else notices: the VPN interface outlives the process, so a
     * crash, an OOM kill, or a fatal runtime error leaves the tunnel looking
     * connected while every packet is dropped. Callers use this the same way
     * the hev path uses its own fatal callback -- to surface the failure and
     * tear the tunnel down.
     *
     * Only the exit code is reported. ssrr-local's own diagnostics stay in
     * logcat, where they belong.
     */
    fun watchForUnexpectedExit(onExit: (Int) -> Unit) {
        val watched = process ?: error("ssrr-local is not running.")
        exitWatchThread = thread(
            start = true,
            isDaemon = true,
            name = "ssrr-local-exit",
        ) {
            val code = try {
                watched.waitFor()
            } catch (_: InterruptedException) {
                return@thread
            }
            // `stop()` clears `process` before destroying it, so the reference
            // still matching means nobody asked for this exit.
            if (process !== watched) return@thread
            onExit(code)
        }
    }

    override suspend fun stop(): Result<Unit> = withContext(dispatcher) {
        runCatching {
            val current = process
            val controlSocket = controlSocketFile
            val protectSocketPath = protectSocketFile
            val tunSocketPath = tunSocketFile
            process = null
            controlSocketFile = null
            protectSocketFile = null
            tunSocketFile = null
            closeProtectSocket()
            current?.stopProcess()
            joinDrainer(protectThread)
            joinDrainer(stdoutThread)
            joinDrainer(stderrThread)
            joinDrainer(exitWatchThread)
            protectThread = null
            stdoutThread = null
            stderrThread = null
            exitWatchThread = null
            runCatching { controlSocket?.delete() }
            runCatching { protectSocketPath?.delete() }
            runCatching { tunSocketPath?.delete() }
            Unit
        }
    }

    override fun isRunning(): Boolean = process?.isAlive == true

    override fun trafficSnapshot(sampledAtMillis: Long): TrafficSnapshot {
        val socketFile = controlSocketFile ?: return TrafficSnapshot(sampledAtMillis = sampledAtMillis)
        if (process?.isAlive != true) return TrafficSnapshot(sampledAtMillis = sampledAtMillis)
        return try {
            LocalSocket().use { socket ->
                socket.connect(
                    LocalSocketAddress(
                        socketFile.absolutePath,
                        LocalSocketAddress.Namespace.FILESYSTEM,
                    ),
                )
                socket.outputStream.write(GET_STATS_COMMAND)
                socket.outputStream.flush()
                socket.shutdownOutput()
                val response = socket.inputStream.bufferedReader(Charsets.UTF_8).readLine()
                parseTrafficResponse(response, sampledAtMillis)
            }
        } catch (_: IOException) {
            TrafficSnapshot(sampledAtMillis = sampledAtMillis)
        }
    }

    private fun parseTrafficResponse(response: String?, sampledAtMillis: Long): TrafficSnapshot {
        if (response == null) return TrafficSnapshot(sampledAtMillis = sampledAtMillis)
        val parts = response.split(' ')
        if (parts.size < 2) return TrafficSnapshot(sampledAtMillis = sampledAtMillis)
        val tx = parts[0].toLongOrNull() ?: return TrafficSnapshot(sampledAtMillis = sampledAtMillis)
        val rx = parts[1].toLongOrNull() ?: return TrafficSnapshot(sampledAtMillis = sampledAtMillis)
        val directTx = parts.getOrNull(2)?.toLongOrNull() ?: 0L
        val directRx = parts.getOrNull(3)?.toLongOrNull() ?: 0L
        return TrafficSnapshot(
            txTotalBytes = tx,
            rxTotalBytes = rx,
            directTxTotalBytes = directTx,
            directRxTotalBytes = directRx,
            sampledAtMillis = sampledAtMillis,
        )
    }

    private fun findExecutable(): File? {
        val libDir = File(context.applicationInfo.nativeLibraryDir)
        return listOf(
            File(libDir, "libssrr-local.so"),
            File(libDir, "ssrr-local"),
        ).firstOrNull { it.canExecute() || it.setExecutable(true, false) }
    }

    private suspend fun waitUntilReady(process: Process, port: Int) {
        val deadline = SystemClock.elapsedRealtime() + START_TIMEOUT_MILLIS
        var lastError: Throwable? = null
        while (SystemClock.elapsedRealtime() < deadline) {
            if (!process.isAlive) {
                error("ssrr-local exited before opening SOCKS port, exit code: ${process.exitValue()}")
            }
            try {
                Socket().use { socket ->
                    socket.connect(
                        InetSocketAddress(InetAddress.getByName("127.0.0.1"), port),
                        READY_CONNECT_TIMEOUT_MILLIS.toInt(),
                    )
                }
                return
            } catch (error: IOException) {
                lastError = error
                delay(READY_RETRY_DELAY_MILLIS)
            }
        }
        throw IOException("Timed out waiting for ssrr-local on 127.0.0.1:$port", lastError)
    }

    private fun drain(input: InputStream, error: Boolean): Thread {
        return thread(
            start = true,
            isDaemon = true,
            name = if (error) "ssrr-local-stderr" else "ssrr-local-stdout",
        ) {
            try {
                input.bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        if (error) Log.w(TAG, line) else Log.d(TAG, line)
                    }
                }
            } catch (_: IOException) {
                Unit
            }
        }
    }

    private fun startSocketProtectClient(socketFile: File): Thread {
        val service = context as? VpnService
            ?: error("RustLocalProxyEngine requires a VpnService context for socket protection.")
        return thread(
            start = true,
            isDaemon = true,
            name = "ssrr-local-protect",
        ) {
            while (process?.isAlive == true && !Thread.currentThread().isInterrupted) {
                try {
                    LocalSocket().use { socket ->
                        protectSocket = socket
                        socket.connect(
                            LocalSocketAddress(
                                socketFile.absolutePath,
                                LocalSocketAddress.Namespace.FILESYSTEM,
                            ),
                        )
                        val buffer = ByteArray(1)
                        while (process?.isAlive == true && !Thread.currentThread().isInterrupted) {
                            val read = socket.inputStream.read(buffer)
                            if (read < 0) break
                            val protected = socket.ancillaryFileDescriptors
                                ?.firstOrNull()
                                ?.let { descriptor -> protectDescriptor(service, descriptor) }
                                ?: false
                            socket.outputStream.write(if (protected) 1 else 0)
                            socket.outputStream.flush()
                        }
                    }
                } catch (error: IOException) {
                    if (process?.isAlive == true && !Thread.currentThread().isInterrupted) {
                        SystemClock.sleep(PROTECT_RECONNECT_DELAY_MILLIS)
                    }
                } finally {
                    protectSocket = null
                }
            }
        }
    }

    private fun protectDescriptor(service: VpnService, descriptor: java.io.FileDescriptor): Boolean {
        var dup: ParcelFileDescriptor? = null
        return try {
            dup = ParcelFileDescriptor.dup(descriptor)
            service.protect(dup.fd)
        } catch (error: Throwable) {
            Log.w(TAG, "Failed to protect ssrr-local socket", error)
            false
        } finally {
            runCatching { dup?.close() }
            runCatching { Os.close(descriptor) }
        }
    }

    private fun closeProtectSocket() {
        runCatching { protectSocket?.close() }
        protectSocket = null
    }

    private fun joinDrainer(thread: Thread?) {
        if (thread == null || thread === Thread.currentThread()) return
        try {
            thread.join(PROCESS_STOP_TIMEOUT_MILLIS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    private fun Process.stopProcess() {
        destroy()
        try {
            if (!waitFor(PROCESS_STOP_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)) {
                destroyForcibly()
                waitFor(PROCESS_STOP_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
            }
        } catch (_: InterruptedException) {
            destroyForcibly()
            Thread.currentThread().interrupt()
        }
    }

    private companion object {
        const val TAG = "RustLocalProxyEngine"
        const val START_TIMEOUT_MILLIS = 3_000L
        const val READY_CONNECT_TIMEOUT_MILLIS = 100L
        const val READY_RETRY_DELAY_MILLIS = 50L
        const val TUN_FD_ATTACH_TIMEOUT_MILLIS = 3_000L
        const val TUN_FD_ATTACH_RETRY_DELAY_MILLIS = 50L
        const val PROCESS_STOP_TIMEOUT_MILLIS = 1_000L
        const val PROTECT_RECONNECT_DELAY_MILLIS = 100L
        val NETWORK_CHANGED_COMMAND = "network_changed\n".toByteArray(Charsets.UTF_8)
        val GET_STATS_COMMAND = "get_stats\n".toByteArray(Charsets.UTF_8)
    }
}

internal fun ProfileEntity.toServerRemoteEndpoint(): String {
    val host = host.trim()
        .removePrefix("[")
        .removeSuffix("]")
        .trim()
        .trimEnd('.')
    require(host.isNotBlank()) { "server.remote must not be empty." }
    val formattedHost = if (':' in host && !host.startsWith("[")) "[$host]" else host
    return "$formattedHost:$remotePort"
}

internal fun ProfileEntity.toSsrrLocalToml(
    serverRemote: String,
    controlSocketPath: String,
    protectSocketPath: String,
    customAclFile: File?,
    vpnMtu: Int = AppSettingsStore.DEFAULT_VPN_MTU,
    tunFdSocketPath: String? = null,
): String {
    return buildString {
        appendLine("[logging]")
        appendLine("level = \"warn\"")
        appendLine()
        appendLine("[local]")
        appendTomlString("listen", "127.0.0.1:$localPort")
        // Rust relay allocates ~8 buffers of this size per TCP connection; 1 MiB thrashed the CPU cache.
        appendLine("read_buffer_size = 262144")
        // Long-haul routes need headroom so the remote receive window does not slam
        // shut; a queue only grows this far while actually congested. Kept to four
        // read buffers: the growth is never given back, so a phone that congested
        // once on many connections holds the peak until each one closes.
        appendLine("relay_backlog_size = 1048576")
        appendLine()
        appendLine("[control]")
        appendTomlString("listen", controlSocketPath)
        appendTomlString("protect_path", protectSocketPath)
        appendLine()
        // Omitted entirely when disabled: ssrr-local only waits for a tun fd once
        // tun.fd_path is non-empty, so a stray section here would hang it forever.
        if (tunFdSocketPath != null) {
            appendLine("[tun]")
            appendTomlString("fd_path", tunFdSocketPath)
            appendLine("mtu = $vpnMtu")
            appendLine("shards = 3")
            appendLine()
        }
        appendLine("[server]")
        appendTomlString("remote", serverRemote)
        appendTomlString("cipher", method.trim().lowercase())
        appendLine()
        appendLine("[obfs]")
        appendTomlString("method", obfs.trim().lowercase())
        appendTomlString("obfs_param", obfsParam)
        appendTomlString("host", obfsParam)
        appendLine()
        if (obfs.trim().lowercase() == "tls1.3_ticket_auth") {
            appendLine("[obfs.udp]")
            appendLine("enabled = true")
            appendLine("resume_0rtt = ${udp0Rtt}")
            appendLine()
        }
        appendLine("[protocol]")
        appendTomlString("method", protocol.trim().lowercase())
        appendTomlString("password", password)
        appendTomlString("protocol_param", protocolParam)
        appendLine("tcp_mss = 0")
        appendLine("overhead = 4")
        appendLine("udp_packet_size = $vpnMtu")
        appendLine()
        appendLine("[dns]")
        appendTomlString("virtual_dns", "172.19.0.2:53")
        appendTomlString("remote", parsePrimaryDnsEndpoint(dns).toResolvedSocketAddressString())
        appendTomlString("china", parseChinaDnsEndpoint(chinaDns).toResolvedSocketAddressString())
        appendTomlString("custom_acl_file", customAclFile?.absolutePath.orEmpty())
    }
}

private fun DnsEndpoint.toResolvedSocketAddressString(): String {
    val normalizedHost = runCatching { InetAddress.getByName(host.trim()).hostAddress }.getOrNull()
        ?: host.trim()
    val formattedHost = if (':' in normalizedHost && !normalizedHost.startsWith("[")) {
        "[$normalizedHost]"
    } else {
        normalizedHost
    }
    return "$formattedHost:$port"
}

private fun StringBuilder.appendTomlString(key: String, value: String) {
    append(key)
    append(" = ")
    append('"')
    value.forEach { char ->
        when (char) {
            '\\' -> append("\\\\")
            '"' -> append("\\\"")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> append(char)
        }
    }
    appendLine('"')
}
