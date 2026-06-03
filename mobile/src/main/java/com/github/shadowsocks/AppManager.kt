package com.github.shadowsocks

import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.Switch
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Collator
import java.util.Locale

class AppManager : AppCompatActivity() {
    private lateinit var loadingView: ProgressBar
    private lateinit var listView: RecyclerView
    private lateinit var onSwitch: Switch
    private lateinit var bypassSwitch: Switch

    private val selectedPackages = linkedSetOf<String>()
    private lateinit var adapter: InstalledAppAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.layout_apps)
        configureToolbar(findViewById<Toolbar>(R.id.toolbar), R.string.proxied_apps, showHomeAsUp = true)

        loadingView = findViewById(R.id.loading)
        listView = findViewById(R.id.applistview)
        onSwitch = findViewById(R.id.onSwitch)
        bypassSwitch = findViewById(R.id.bypassSwitch)

        val profile = AppServices.profileRepository.currentProfile.value
        selectedPackages += profile.individual.lineSequence().map(String::trim).filter(String::isNotBlank).toList()

        onSwitch.isChecked = profile.proxyApps
        bypassSwitch.isChecked = profile.bypass

        onSwitch.setOnCheckedChangeListener { _, isChecked ->
            AppServices.profileRepository.updateCurrentProfile { it.copy(proxyApps = isChecked) }
        }
        bypassSwitch.setOnCheckedChangeListener { _, isChecked ->
            AppServices.profileRepository.updateCurrentProfile { it.copy(bypass = isChecked) }
        }

        adapter = InstalledAppAdapter(
            selectedPackages = selectedPackages,
            onSelectionChanged = { persistSelection() },
        )
        listView.layoutManager = LinearLayoutManager(this)
        listView.adapter = adapter

        lifecycleScope.launch {
            val apps = withContext(Dispatchers.Default) { loadInstalledApps() }
            adapter.submit(apps)
            loadingView.visibility = View.GONE
            listView.visibility = View.VISIBLE
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.app_manager_menu, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_export -> {
                exportSelection()
                true
            }
            R.id.action_import -> {
                importSelection()
                true
            }
            R.id.action_apply_all -> {
                applySelectionToAllProfiles()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun persistSelection() {
        val serialized = selectedPackages.joinToString(separator = "\n")
        AppServices.profileRepository.updateCurrentProfile { it.copy(individual = serialized) }
    }

    private fun exportSelection() {
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Proxy apps", selectedPackages.joinToString(separator = "\n")))
        showTransientMessage(findViewById(R.id.applistview), getString(R.string.action_export_msg))
    }

    private fun importSelection() {
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
        val payload = clipboard.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
        selectedPackages.clear()
        selectedPackages += payload.lineSequence().map(String::trim).filter(String::isNotBlank).toList()
        persistSelection()
        adapter.notifyDataSetChanged()
        showTransientMessage(findViewById(R.id.applistview), getString(R.string.action_import_msg))
    }

    private fun applySelectionToAllProfiles() {
        val serialized = selectedPackages.joinToString(separator = "\n")
        AppServices.profileRepository.applyPerAppProxySettingsToAllProfiles(
            proxyApps = onSwitch.isChecked,
            bypass = bypassSwitch.isChecked,
            individual = serialized,
        )
        showTransientMessage(findViewById(R.id.applistview), getString(R.string.action_apply_all_msg))
    }

    private fun loadInstalledApps(): List<InstalledApp> {
        val packageManager = packageManager
        val collator = Collator.getInstance(Locale.getDefault())
        @Suppress("DEPRECATION")
        val installed = packageManager.getInstalledApplications(0)
        return installed
            .asSequence()
            .filterNot { it.packageName == packageName }
            .filter { packageManager.getLaunchIntentForPackage(it.packageName) != null }
            .map { info ->
                InstalledApp(
                    packageName = info.packageName,
                    label = packageManager.getApplicationLabel(info).toString(),
                    icon = packageManager.getApplicationIcon(info),
                )
            }
            .sortedWith { left, right -> collator.compare(left.label, right.label) }
            .toList()
    }
}

private data class InstalledApp(
    val packageName: String,
    val label: String,
    val icon: Drawable,
)

private class InstalledAppAdapter(
    private val selectedPackages: MutableSet<String>,
    private val onSelectionChanged: () -> Unit,
) : RecyclerView.Adapter<InstalledAppAdapter.AppViewHolder>() {
    private val apps = mutableListOf<InstalledApp>()

    fun submit(items: List<InstalledApp>) {
        apps.clear()
        apps.addAll(items)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): AppViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.layout_apps_item, parent, false)
        return AppViewHolder(view, selectedPackages, onSelectionChanged)
    }

    override fun getItemCount(): Int = apps.size

    override fun onBindViewHolder(holder: AppViewHolder, position: Int) {
        holder.bind(apps[position])
    }

    class AppViewHolder(
        view: View,
        private val selectedPackages: MutableSet<String>,
        private val onSelectionChanged: () -> Unit,
    ) : RecyclerView.ViewHolder(view) {
        private val icon = view.findViewById<ImageView>(R.id.itemicon)
        private val toggle = view.findViewById<Switch>(R.id.itemcheck)
        private var binding = false

        init {
            toggle.setOnCheckedChangeListener { _: CompoundButton, isChecked: Boolean ->
                if (binding) return@setOnCheckedChangeListener
                val packageName = toggle.tag as? String ?: return@setOnCheckedChangeListener
                if (isChecked) selectedPackages += packageName else selectedPackages -= packageName
                onSelectionChanged()
            }
            itemView.setOnClickListener {
                toggle.isChecked = !toggle.isChecked
            }
        }

        fun bind(app: InstalledApp) {
            binding = true
            icon.setImageDrawable(app.icon)
            toggle.tag = app.packageName
            toggle.text = app.label
            toggle.isChecked = app.packageName in selectedPackages
            binding = false
        }
    }
}
