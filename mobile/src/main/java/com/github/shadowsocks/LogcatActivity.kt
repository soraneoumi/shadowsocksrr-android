package com.github.shadowsocks

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class LogcatActivity : AppCompatActivity() {
    private lateinit var statusView: TextView
    private lateinit var logcatView: TextView
    private lateinit var scrollView: ScrollView
    private var currentLog = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.layout_logcat)
        configureToolbar(findViewById<Toolbar>(R.id.toolbar), R.string.logcat, showHomeAsUp = true)
        statusView = findViewById(R.id.logcat_status)
        logcatView = findViewById(R.id.logcat_text)
        scrollView = findViewById(R.id.logcat_scroll)
        refreshLogcat()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.logcat_menu, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_refresh -> {
                refreshLogcat()
                true
            }
            R.id.action_clear -> {
                clearLogcat()
                true
            }
            R.id.action_copy -> {
                copyLogcat()
                true
            }
            R.id.action_share -> {
                shareLogcat()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun refreshLogcat() {
        statusView.setText(R.string.logcat_loading)
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runLogcatCommand(LogcatCommandSpec.dumpCommand())
            }
            currentLog = result.output
            logcatView.text = result.displayText()
            val status = when {
                result.output.isBlank() -> getString(R.string.logcat_empty)
                result.exitCode == 0 -> getString(
                    R.string.logcat_loaded,
                    result.lineCount,
                    DateFormat.getTimeInstance(DateFormat.MEDIUM).format(Date()),
                )
                else -> "logcat exited with ${result.exitCode}"
            }
            statusView.text = if (result.truncated) "$status; truncated" else status
            scrollView.post { scrollView.fullScroll(ScrollView.FOCUS_DOWN) }
        }
    }

    private fun clearLogcat() {
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runLogcatCommand(LogcatCommandSpec.clearCommand(), maxChars = COMMAND_OUTPUT_LIMIT)
            }
            if (result.exitCode == 0) {
                currentLog = ""
                logcatView.text = ""
                statusView.setText(R.string.logcat_cleared)
            } else {
                currentLog = result.output
                logcatView.text = result.displayText()
                statusView.text = "logcat -c exited with ${result.exitCode}"
            }
        }
    }

    private fun copyLogcat() {
        val text = currentLog.ifBlank { logcatView.text?.toString().orEmpty() }
        if (text.isBlank()) {
            Toast.makeText(this, R.string.logcat_empty, Toast.LENGTH_SHORT).show()
            return
        }
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.logcat), text))
        Toast.makeText(this, R.string.logcat_copied, Toast.LENGTH_SHORT).show()
    }

    private fun shareLogcat() {
        val text = currentLog.ifBlank { logcatView.text?.toString().orEmpty() }
        if (text.isBlank()) {
            Toast.makeText(this, R.string.logcat_empty, Toast.LENGTH_SHORT).show()
            return
        }
        val shareText = text.take(MAX_SHARE_CHARS)
        val intent = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, getString(R.string.logcat))
            .putExtra(Intent.EXTRA_TEXT, shareText)
        startActivity(Intent.createChooser(intent, getString(R.string.logcat_share_title)))
    }

    private fun runLogcatCommand(command: List<String>, maxChars: Int = LOGCAT_OUTPUT_LIMIT): LogcatCommandResult {
        return try {
            val process = ProcessBuilder(command)
                .redirectErrorStream(true)
                .start()
            val output = StringBuilder()
            var lineCount = 0
            var truncated = false
            val reader = thread(start = true, isDaemon = true, name = "ssrr-logcat-reader") {
                process.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        lineCount += 1
                        if (output.length < maxChars) {
                            val remaining = maxChars - output.length
                            if (line.length + 1 <= remaining) {
                                output.appendLine(line)
                            } else {
                                output.append(line.take(remaining))
                                truncated = true
                            }
                        } else {
                            truncated = true
                        }
                    }
                }
            }
            val finished = process.waitFor(COMMAND_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
            if (!finished) {
                truncated = true
                process.destroyForcibly()
            }
            reader.join(READER_JOIN_TIMEOUT_MILLIS)
            LogcatCommandResult(
                exitCode = if (finished) process.exitValue() else -1,
                output = output.toString(),
                lineCount = lineCount,
                truncated = truncated,
            )
        } catch (error: IOException) {
            LogcatCommandResult(
                exitCode = -1,
                output = "Failed to run logcat: ${error.message}",
                lineCount = 1,
                truncated = false,
            )
        } catch (error: InterruptedException) {
            Thread.currentThread().interrupt()
            LogcatCommandResult(
                exitCode = -1,
                output = "Interrupted while reading logcat.",
                lineCount = 1,
                truncated = false,
            )
        }
    }

    private data class LogcatCommandResult(
        val exitCode: Int,
        val output: String,
        val lineCount: Int,
        val truncated: Boolean,
    ) {
        fun displayText(): String {
            return output.ifBlank { "" }
        }
    }

    private companion object {
        const val LOGCAT_OUTPUT_LIMIT = 512 * 1024
        const val COMMAND_OUTPUT_LIMIT = 16 * 1024
        const val MAX_SHARE_CHARS = 512 * 1024
        const val COMMAND_TIMEOUT_MILLIS = 5_000L
        const val READER_JOIN_TIMEOUT_MILLIS = 500L
    }
}

internal object LogcatCommandSpec {
    const val LOGCAT_LINE_LIMIT = 1500
    private val LOGCAT_BUFFERS = listOf("main", "system", "crash")

    fun dumpCommand(lineLimit: Int = LOGCAT_LINE_LIMIT): List<String> {
        return buildList {
            add("logcat")
            addBuffers()
            add("-d")
            add("-v")
            add("threadtime")
            add("-t")
            add(lineLimit.toString())
        }
    }

    fun clearCommand(): List<String> {
        return buildList {
            add("logcat")
            addBuffers()
            add("-c")
        }
    }

    private fun MutableList<String>.addBuffers() {
        LOGCAT_BUFFERS.forEach { buffer ->
            add("-b")
            add(buffer)
        }
    }
}
