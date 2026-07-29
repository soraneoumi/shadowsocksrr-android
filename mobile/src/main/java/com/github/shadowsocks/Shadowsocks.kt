package com.github.shadowsocks

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.text.format.Formatter
import android.view.View
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.floatingactionbutton.FloatingActionButton
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class Shadowsocks : AppCompatActivity() {
    private lateinit var toolbar: Toolbar
    private lateinit var fab: FloatingActionButton
    private lateinit var statView: View
    private lateinit var connectionView: TextView
    private lateinit var txView: TextView
    private lateinit var rxView: TextView
    private lateinit var txRateView: TextView
    private lateinit var rxRateView: TextView
    private var trafficMode = 0
    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (!granted) {
            showTransientMessage(findViewById(android.R.id.content), "Notifications are disabled; foreground service alerts may be less visible.")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.layout_main)

        toolbar = findViewById(R.id.toolbar)
        configureToolbar(toolbar, R.string.app_name)
        configureMainToolbar()

        statView = findViewById(R.id.stat)
        connectionView = findViewById(R.id.connection_test)
        txView = findViewById(R.id.tx)
        rxView = findViewById(R.id.rx)
        txRateView = findViewById(R.id.txRate)
        rxRateView = findViewById(R.id.rxRate)
        trafficMode = getPreferences(MODE_PRIVATE).getInt("traffic_mode", 0)
        statView.setOnClickListener {
            trafficMode = (trafficMode + 1) % 3
            getPreferences(MODE_PRIVATE).edit().putInt("traffic_mode", trafficMode).apply()
            renderTunnelState(AppServices.tunnelController.state.value)
        }
        fab = findViewById(R.id.fab)

        fab.setOnClickListener {
            AppServices.tunnelController.reconcileWithService()
            when (AppServices.tunnelController.state.value.status) {
                TunnelStatus.Connected,
                TunnelStatus.Connecting,
                TunnelStatus.Stopping,
                -> AppServices.tunnelController.stop(this)
                else -> AppServices.tunnelController.startFromUi(this)
            }
        }

        maybeRequestNotificationPermission()

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    AppServices.tunnelController.state.collect(::renderTunnelState)
                }
                launch {
                    while (isActive) {
                        AppServices.tunnelController.reconcileWithService()
                        delay(1_000L)
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        AppServices.tunnelController.reconcileWithService()
    }

    private fun configureMainToolbar() {
        (0 until toolbar.childCount)
            .asSequence()
            .map { toolbar.getChildAt(it) }
            .filterIsInstance<TextView>()
            .firstOrNull()
            ?.apply {
                text = "shadowsocks R"
                setCompoundDrawablesWithIntrinsicBounds(0, 0, R.drawable.ic_arrow_drop_down, 0)
                compoundDrawablePadding = resources.getDimensionPixelSize(R.dimen.toolbar_title_drawable_padding)
                setOnClickListener {
                    startActivity(Intent(this@Shadowsocks, ProfileManagerActivity::class.java))
                }
            }
    }

    private fun renderTunnelState(state: TunnelState) {
        connectionView.text = when {
            state.status != TunnelStatus.Connected -> state.message ?: "Idle"
            trafficMode == 1 -> "Direct"
            trafficMode == 2 -> "Total"
            else -> "Proxy"
        }
        val connected = state.status == TunnelStatus.Connected
        statView.visibility = if (connected) View.VISIBLE else View.GONE
        fab.setImageResource(
            when (state.status) {
                TunnelStatus.Connected -> R.drawable.ic_start_connected
                TunnelStatus.Connecting -> R.drawable.ic_start_busy
                else -> R.drawable.ic_start_idle
            },
        )
        val t = state.traffic
        when (trafficMode) {
            1 -> {
                txView.text = formatBytes(t.directTxTotalBytes)
                rxView.text = formatBytes(t.directRxTotalBytes)
                txRateView.text = formatRate(t.directTxRateBytesPerSecond)
                rxRateView.text = formatRate(t.directRxRateBytesPerSecond)
            }
            2 -> {
                txView.text = formatBytes(t.txTotalBytes + t.directTxTotalBytes)
                rxView.text = formatBytes(t.rxTotalBytes + t.directRxTotalBytes)
                txRateView.text = formatRate(t.txRateBytesPerSecond + t.directTxRateBytesPerSecond)
                rxRateView.text = formatRate(t.rxRateBytesPerSecond + t.directRxRateBytesPerSecond)
            }
            else -> {
                txView.text = formatBytes(t.txTotalBytes)
                rxView.text = formatBytes(t.rxTotalBytes)
                txRateView.text = formatRate(t.txRateBytesPerSecond)
                rxRateView.text = formatRate(t.rxRateBytesPerSecond)
            }
        }
    }

    private fun formatBytes(bytes: Long): String = Formatter.formatShortFileSize(this, bytes.coerceAtLeast(0L))

    private fun formatRate(bytesPerSecond: Long): String = "${formatBytes(bytesPerSecond)}/s"

    private fun maybeRequestNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
