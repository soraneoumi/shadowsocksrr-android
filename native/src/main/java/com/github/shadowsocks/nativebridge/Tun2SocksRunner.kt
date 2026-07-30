package com.github.shadowsocks.nativebridge

import android.content.Context
import android.os.Process
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.io.FileDescriptor
import java.io.IOException
import kotlin.concurrent.thread

data class Tun2SocksConfig(
    val socksServerAddress: String,
    val mtu: Int = 1500,
    val enableUdpRelay: Boolean = true,
    val inet4Address: String = "172.19.0.1/30",
    val inet6Address: String? = null,
)

internal fun buildHevSocks5TunnelConfig(config: Tun2SocksConfig): String {
    require(config.enableUdpRelay) { "hev-socks5-tunnel requires UDP relay enabled." }
    val (host, port) = splitHostPort(config.socksServerAddress)
    return buildString {
        appendLine("tunnel:")
        appendLine("  name: tun0")
        appendLine("  mtu: ${config.mtu}")
        appendLine("  multi-queue: false")
        appendLine("  ipv4: ${config.inet4Address.substringBefore('/')}")
        config.inet6Address?.takeIf(String::isNotBlank)?.let { address ->
            appendLine("  ipv6: '${address.substringBefore('/')}'")
        }
        appendLine("socks5:")
        appendLine("  address: ${yamlSingleQuoted(host)}")
        appendLine("  port: $port")
        appendLine("  udp: 'udp'")
        appendLine("misc:")
        appendLine("  task-stack-size: 131072")
        appendLine("  tcp-buffer-size: 65536")
        appendLine("  udp-read-write-timeout: 30000")
        appendLine("  log-file: stderr")
        appendLine("  log-level: error")
    }
}

private fun splitHostPort(address: String): Pair<String, Int> {
    val separator = address.lastIndexOf(':')
    require(separator > 0 && separator + 1 < address.length) { "Invalid SOCKS address: $address" }
    val host = address.substring(0, separator).removePrefix("[").removeSuffix("]")
    val port = address.substring(separator + 1).toIntOrNull()
    require(port != null && port in 1..65535) { "Invalid SOCKS port: $address" }
    return host to port
}

private fun yamlSingleQuoted(value: String): String {
    return "'${value.replace("'", "''")}'"
}

internal object HevSocks5Tunnel {
    init {
        System.loadLibrary("hev-jni")
    }

    external fun run(configPath: String, tunFileDescriptor: FileDescriptor): Int
    external fun quit()
}

class Tun2SocksRunner(
    private val context: Context,
) {
    private var guard: Guard? = null

    @Synchronized
    fun start(
        config: Tun2SocksConfig,
        tunFileDescriptor: FileDescriptor,
        onRestart: () -> Unit = {},
        onFatal: (Throwable) -> Unit = {},
    ): Result<Unit> = runCatching {
        stopLocked()
        guard = Guard(
            configFile = File(context.noBackupFilesDir, HEV_CONFIG_FILE_NAME),
            config = config,
            tunFileDescriptor = tunFileDescriptor,
            onFatal = onFatal,
        ).also { it.start() }
        onRestart()
    }

    @Synchronized
    fun isRunning(): Boolean = guard?.isRunning() == true

    fun stop() {
        val current = synchronized(this) {
            val guard = guard
            this.guard = null
            guard
        } ?: return
        current.stop()
    }

    private fun stopLocked() {
        val current = guard ?: return
        guard = null
        current.stop()
    }

    private class Guard(
        private val configFile: File,
        private val config: Tun2SocksConfig,
        private val tunFileDescriptor: FileDescriptor,
        private val onFatal: (Throwable) -> Unit,
    ) {
        @Volatile
        private var stopping = false
        private var tunnelThread: Thread? = null

        fun start() {
            configFile.writeText(buildHevSocks5TunnelConfig(config))
            tunnelThread = thread(
                start = true,
                isDaemon = true,
                name = "ssrr-hev-tun",
            ) {
                runTunnel()
            }
        }

        fun isRunning(): Boolean = tunnelThread?.isAlive == true

        fun stop() {
            stopping = true
            runCatching { HevSocks5Tunnel.quit() }
            val tunnel = tunnelThread
            if (tunnel != null && tunnel !== Thread.currentThread()) {
                try {
                    tunnel.join(TUNNEL_STOP_TIMEOUT_MILLIS)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                }
            }
        }

        private fun runTunnel() {
            // This thread blocks in hev_socks5_tunnel_main and carries the whole lwIP TCP/IP stack
            // (lwIP is built NO_SYS=1, so all IO, timers and per-session coroutines run here).
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY) }
            Log.i(TAG, "Starting hev-socks5-tunnel: ${configFile.absolutePath}")
            val startedAt = SystemClock.elapsedRealtime()
            val exitCode = runCatching {
                HevSocks5Tunnel.run(configFile.absolutePath, tunFileDescriptor)
            }.getOrElse { error ->
                if (!stopping) onFatal(error)
                return
            }
            if (stopping) return
            val uptime = SystemClock.elapsedRealtime() - startedAt
            val error = IOException("hev-socks5-tunnel exited with code $exitCode after ${uptime}ms")
            Log.e(TAG, error.message.orEmpty())
            onFatal(error)
        }
    }

    private companion object {
        const val TAG = "Tun2SocksRunner"
        const val HEV_CONFIG_FILE_NAME = "hev-socks5-tunnel.yml"
        const val TUNNEL_STOP_TIMEOUT_MILLIS = 1_000L
    }
}
