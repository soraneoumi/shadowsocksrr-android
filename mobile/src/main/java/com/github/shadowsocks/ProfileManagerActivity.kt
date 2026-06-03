package com.github.shadowsocks

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.github.shadowsocks.core.data.entity.ProfileEntity
import kotlinx.coroutines.launch

class ProfileManagerActivity : AppCompatActivity() {
    private val adapter = ProfileListAdapter(
        selectedId = { AppServices.profileRepository.currentProfileId.value },
        onProfileSelected = { profile ->
            AppServices.profileRepository.selectProfile(profile.id)
            finish()
        },
        onProfileDeleteRequested = { profile -> confirmDeleteProfile(profile) },
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.layout_profiles)
        configureToolbar(findViewById<Toolbar>(R.id.toolbar), R.string.profiles, showHomeAsUp = true)

        findViewById<RecyclerView>(R.id.profilesList).apply {
            layoutManager = LinearLayoutManager(this@ProfileManagerActivity)
            adapter = this@ProfileManagerActivity.adapter
        }

        bindFab(R.id.fab_manual_add) {
            AppServices.profileRepository.addProfile(
                ProfileEntity(
                    name = "Profile ${System.currentTimeMillis() % 10000}",
                    method = "none",
                    protocol = "auth_chain_d",
                    obfs = "tls1.2_ticket_auth",
                    udpdns = true,
                ),
            )
            finish()
        }
        bindFab(R.id.fab_import_add) { importFromClipboard() }
        bindFab(R.id.fab_qrcode_add) { startActivity(Intent(this, ScannerActivity::class.java)) }

        handleIntent(intent)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { AppServices.profileRepository.profiles.collect(adapter::submit) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent) {
        val importData = intent.dataString?.takeIf { it.startsWith("ssr://", ignoreCase = true) }
            ?: intent.getStringExtra(Intent.EXTRA_TEXT)
        if (!importData.isNullOrBlank()) {
            val imported = AppServices.profileRepository.importProfiles(importData)
            if (imported.isNotEmpty()) showTransientMessage(findViewById(R.id.menu), "Imported ${imported.size} profile(s)")
        }
    }

    private fun importFromClipboard() {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = clipboard.primaryClip?.getItemAt(0)?.coerceToText(this)
        val imported = AppServices.profileRepository.importProfiles(text ?: "")
        showTransientMessage(findViewById(R.id.menu), if (imported.isEmpty()) "Clipboard does not contain SSR links" else "Imported ${imported.size} profile(s)")
    }

    private fun exportToClipboard() {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val payload = AppServices.profileRepository.exportProfiles()
        clipboard.setPrimaryClip(ClipData.newPlainText("SSR Profiles", payload))
        showTransientMessage(findViewById(R.id.menu), getString(R.string.action_export_msg))
    }

    private fun confirmDeleteProfile(profile: ProfileEntity) {
        val displayName = profile.name.ifBlank { profile.host }.ifBlank { getString(R.string.profile_untitled) }
        AlertDialog.Builder(this)
            .setTitle(R.string.delete_profile_title)
            .setMessage(getString(R.string.delete_profile_message, displayName))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val deleted = AppServices.profileRepository.deleteProfile(profile.id)
                showTransientMessage(
                    findViewById(R.id.menu),
                    getString(if (deleted) R.string.delete_profile_done else R.string.delete_profile_missing),
                )
            }
            .show()
    }

    private fun bindFab(id: Int, action: () -> Unit) {
        findViewById<View>(id).setOnClickListener { action() }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.profile_manager_menu, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_export -> {
                exportToClipboard()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }
}
