package com.github.shadowsocks

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch

class ShadowsocksQuickSwitchActivity : AppCompatActivity() {
    private val adapter = ProfileListAdapter(
        selectedId = { AppServices.profileRepository.currentProfileId.value },
        onProfileSelected = { profile ->
            AppServices.profileRepository.selectProfile(profile.id)
            AppServices.tunnelController.startFromUi(this)
            finish()
        },
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.layout_quick_switch)
        configureToolbar(findViewById<Toolbar>(R.id.toolbar), R.string.quick_switch, showHomeAsUp = true)
        findViewById<RecyclerView>(R.id.profilesList).apply {
            layoutManager = LinearLayoutManager(this@ShadowsocksQuickSwitchActivity)
            adapter = this@ShadowsocksQuickSwitchActivity.adapter
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    AppServices.profileRepository.profiles.collect(adapter::submit)
                }
            }
        }
    }
}
