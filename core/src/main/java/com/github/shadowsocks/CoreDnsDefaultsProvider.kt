package com.github.shadowsocks

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

data class CoreDnsDefaults(
    val remote: String,
    val china: String,
)

class CoreDnsDefaultsProvider internal constructor(
    private val context: Context,
    private val executableFinder: (Context) -> File? = SsrrLocalExecutable::find,
    private val query: (File) -> String = ::queryCoreDnsDefaults,
) {
    private val mutex = Mutex()
    private var cached: CoreDnsDefaults? = null

    suspend fun load(): Result<CoreDnsDefaults> = withContext(Dispatchers.IO) {
        mutex.withLock {
            cached?.let { return@withLock Result.success(it) }
            runCatching {
                val executable = executableFinder(context)
                    ?: error("ssrr-local executable was not found in nativeLibraryDir")
                parseCoreDnsDefaults(query(executable))
            }.onSuccess { cached = it }
        }
    }
}

internal fun parseCoreDnsDefaults(output: String): CoreDnsDefaults {
    require(output.length <= MAX_DEFAULT_DNS_OUTPUT_CHARS) {
        "ssrr-local default DNS output is too large"
    }
    val json = JSONObject(output.trim())
    val remote = json.optString("remote").trim()
    val china = json.optString("china").trim()
    require(remote.isNotEmpty()) { "ssrr-local default DNS output is missing remote" }
    require(china.isNotEmpty()) { "ssrr-local default DNS output is missing china" }
    return CoreDnsDefaults(remote = remote, china = china)
}

private fun queryCoreDnsDefaults(executable: File): String {
    val process = ProcessBuilder(executable.absolutePath, "--print-default-dns")
        .redirectErrorStream(true)
        .start()
    if (!process.waitFor(DEFAULT_DNS_QUERY_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
        process.destroyForcibly()
        process.waitFor()
        error("ssrr-local default DNS query timed out")
    }
    val output = process.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    check(process.exitValue() == 0) {
        "ssrr-local default DNS query failed with code ${process.exitValue()}: ${output.take(512)}"
    }
    return output
}

private const val DEFAULT_DNS_QUERY_TIMEOUT_SECONDS = 5L
private const val MAX_DEFAULT_DNS_OUTPUT_CHARS = 16 * 1024
