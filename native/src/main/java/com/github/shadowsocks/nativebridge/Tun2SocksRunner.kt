package com.github.shadowsocks.nativebridge

import android.content.Context
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

internal const val GVISOR_EXECUTABLE_NAME = "libtun2socks-gvisor.so"
internal const val GVISOR_TCP_BUFFER_SIZE_BYTES = 4 * 1024 * 1024

data class Tun2SocksConfig(
    val socksServerAddress: String,
    val mtu: Int = 1500,
    val enableUdpRelay: Boolean = true,
    val socketPath: String,
)

internal fun buildGvisorTun2SocksCommand(
    executable: File,
    config: Tun2SocksConfig,
): List<String> {
    require(config.enableUdpRelay) { "gVisor tun2socks requires UDP relay enabled." }
    return listOf(
        executable.absolutePath,
        "--device",
        "socketfd://${config.socketPath}",
        "--proxy",
        "socks5://${config.socksServerAddress}",
        "--mtu",
        config.mtu.toString(),
        "--loglevel",
        "warning",
        "--tcp-auto-tuning",
        "--tcp-sndbuf",
        GVISOR_TCP_BUFFER_SIZE_BYTES.toString(),
        "--tcp-rcvbuf",
        GVISOR_TCP_BUFFER_SIZE_BYTES.toString(),
        "--udp-timeout",
        "30s",
    )
}

class Tun2SocksRunner(
    private val context: Context,
) {
    private var guard: Guard? = null

    @Synchronized
    fun start(
        config: Tun2SocksConfig,
        onRestart: () -> Unit = {},
        onFatal: (Throwable) -> Unit = {},
    ): Result<Unit> = runCatching {
        stopLocked()
        val executable = findExecutable()
            ?: error("tun2socks executable was not found in nativeLibraryDir.")

        val command = buildGvisorTun2SocksCommand(executable, config)
        guard = Guard(
            command = command,
            workingDirectory = context.noBackupFilesDir,
            onRestart = onRestart,
            onFatal = onFatal,
        ).also { it.start() }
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

    private inner class Guard(
        private val command: List<String>,
        private val workingDirectory: File,
        private val onRestart: () -> Unit,
        private val onFatal: (Throwable) -> Unit,
    ) {
        @Volatile
        private var stopping = false
        @Volatile
        private var process: Process? = null
        private var monitorThread: Thread? = null

        fun start() {
            process = startProcess()
            monitorThread = thread(
                start = true,
                isDaemon = true,
                name = "ssrr-tun2socks-guard",
            ) {
                monitorLoop()
            }
        }

        fun isRunning(): Boolean = process?.isAlive == true

        fun stop() {
            stopping = true
            val current = process
            process = null
            current?.stopProcess()
            val monitor = monitorThread
            if (monitor != null && monitor !== Thread.currentThread()) {
                try {
                    monitor.join(PROCESS_STOP_TIMEOUT_MILLIS)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                }
            }
        }

        private fun monitorLoop() {
            while (!stopping) {
                val current = process ?: return
                drain(current.inputStream, error = false)
                drain(current.errorStream, error = true)
                val startedAt = SystemClock.elapsedRealtime()
                val exitCode = try {
                    current.waitFor()
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return
                }
                if (stopping) return

                val uptime = SystemClock.elapsedRealtime() - startedAt
                if (uptime < MIN_RESTARTABLE_UPTIME_MILLIS) {
                    val error = IOException("tun2socks exits too fast, exit code: $exitCode")
                    Log.e(TAG, error.message.orEmpty())
                    onFatal(error)
                    return
                }

                Log.w(TAG, "tun2socks exited with code $exitCode; restarting")
                val restarted = runCatching { startProcess() }.getOrElse { error ->
                    Log.e(TAG, "Failed to restart tun2socks", error)
                    onFatal(error)
                    return
                }
                process = restarted
                runCatching(onRestart).exceptionOrNull()?.let { error ->
                    Log.e(TAG, "Failed to resend TUN fd after tun2socks restart", error)
                    onFatal(error)
                    return
                }
            }
        }

        private fun startProcess(): Process {
            Log.i(TAG, "Starting tun2socks: ${command.joinToString(" ")}")
            return ProcessBuilder(command)
                .directory(workingDirectory)
                .start()
        }

        private fun drain(input: InputStream, error: Boolean) {
            thread(
                start = true,
                isDaemon = true,
                name = if (error) "ssrr-tun2socks-stderr" else "ssrr-tun2socks-stdout",
            ) {
                try {
                    input.bufferedReader().useLines { lines ->
                        lines.forEach { line ->
                            if (error) Log.w(TAG, line) else Log.d(TAG, line)
                        }
                    }
                } catch (_: IOException) {
                    // Process termination closes the stream.
                }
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
    }

    private fun findExecutable(): File? {
        val libDir = File(context.applicationInfo.nativeLibraryDir)
        val candidates = listOf(
            File(libDir, GVISOR_EXECUTABLE_NAME),
        )
        return candidates.firstOrNull(File::exists)
    }

    private companion object {
        const val TAG = "Tun2SocksRunner"
        const val PROCESS_STOP_TIMEOUT_MILLIS = 1_000L
        const val MIN_RESTARTABLE_UPTIME_MILLIS = 1_000L
    }
}
