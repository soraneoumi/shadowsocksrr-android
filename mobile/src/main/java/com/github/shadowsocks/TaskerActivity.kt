package com.github.shadowsocks

import android.os.Bundle
import android.widget.Switch
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.launch

class TaskerActivity : AppCompatActivity() {
    private lateinit var serviceSwitch: Switch
    private var bindingSwitch = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.layout_tasker)
        configureToolbar(findViewById<Toolbar>(R.id.toolbar), R.string.quick_switch, showHomeAsUp = true)
        serviceSwitch = findViewById(R.id.serviceSwitch)
        serviceSwitch.setOnCheckedChangeListener { _, isChecked ->
            if (bindingSwitch) return@setOnCheckedChangeListener
            if (isChecked) AppServices.tunnelController.startFromUi(this)
            else AppServices.tunnelController.stop(this)
        }
        findViewById<RecyclerView>(R.id.profilesList).apply {
            layoutManager = LinearLayoutManager(this@TaskerActivity)
            adapter = ProfileListAdapter(
                selectedId = { AppServices.profileRepository.currentProfileId.value },
                onProfileSelected = { profile -> AppServices.profileRepository.selectProfile(profile.id) },
            ).also { adapter ->
                lifecycleScope.launch {
                    repeatOnLifecycle(Lifecycle.State.STARTED) {
                        launch {
                            AppServices.profileRepository.profiles.collect(adapter::submit)
                        }
                        launch {
                            AppServices.tunnelController.state.collect { state ->
                                bindingSwitch = true
                                serviceSwitch.isChecked = state.status == TunnelStatus.Connected || state.status == TunnelStatus.Connecting
                                bindingSwitch = false
                            }
                        }
                    }
                }
            }
        }
    }
}
