package com.github.shadowsocks

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckedTextView
import android.widget.ImageView
import androidx.recyclerview.widget.RecyclerView
import com.github.shadowsocks.core.data.entity.ProfileEntity

class ProfileListAdapter(
    private val profiles: MutableList<ProfileEntity> = mutableListOf(),
    private val selectedId: () -> Int,
    private val onProfileSelected: (ProfileEntity) -> Unit,
    private val onProfileDeleteRequested: ((ProfileEntity) -> Unit)? = null,
) : RecyclerView.Adapter<ProfileListAdapter.ProfileViewHolder>() {

    fun submit(items: List<ProfileEntity>) {
        profiles.clear()
        profiles.addAll(items)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ProfileViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.layout_profiles_item, parent, false)
        return ProfileViewHolder(view)
    }

    override fun getItemCount(): Int = profiles.size

    override fun onBindViewHolder(holder: ProfileViewHolder, position: Int) {
        holder.bind(profiles[position], profiles[position].id == selectedId())
    }

    inner class ProfileViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val text = view.findViewById<CheckedTextView>(android.R.id.text1)
        private val ping = view.findViewById<ImageView>(R.id.ping_single)
        private val share = view.findViewById<ImageView>(R.id.share)

        fun bind(profile: ProfileEntity, selected: Boolean) {
            text.text = buildString {
                append(profile.name)
                if (profile.host.isNotBlank()) append("\n${profile.host}:${profile.remotePort}")
            }
            text.isChecked = selected
            itemView.setOnClickListener { onProfileSelected(profile) }
            if (onProfileDeleteRequested == null) {
                itemView.setOnLongClickListener(null)
                itemView.isLongClickable = false
            } else {
                itemView.setOnLongClickListener {
                    onProfileDeleteRequested.invoke(profile)
                    true
                }
            }
            ping.setOnClickListener {
                val compatible = if (profile.isRustCompatible()) "Compatible" else "Needs migration"
                showToast(itemView.context, "$compatible: ${profile.protocol} / ${profile.obfs}")
            }
            share.setOnClickListener {
                val context = itemView.context
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(
                    ClipData.newPlainText(context.getString(R.string.profile_share_clip_label), profile.toSsrUri()),
                )
                showToast(context, context.getString(R.string.profile_share_copied))
            }
        }
    }
}

private fun showToast(context: Context, message: String) {
    android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_SHORT).show()
}
