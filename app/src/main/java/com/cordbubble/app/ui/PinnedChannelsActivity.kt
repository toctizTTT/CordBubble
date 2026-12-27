package com.cordbubble.app.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.cordbubble.app.CordBubbleApp
import com.cordbubble.app.R
import com.cordbubble.app.compat.InsetUtils
import com.cordbubble.app.core.prefs.PinnedChannel
import com.cordbubble.app.core.prefs.PinnedChannelStore
import com.cordbubble.app.databinding.ActivityPinnedChannelsBinding
import com.cordbubble.app.databinding.ItemPinnedChannelBinding

class PinnedChannelsActivity : AppCompatActivity(), CordBubbleApp.StyleChangeListener {

    private lateinit var binding: ActivityPinnedChannelsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPinnedChannelsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        InsetUtils.applySystemBarInsets(
            activity = this,
            topView = binding.topBar,
            bottomView = binding.scrollBody,
            applyImeToBottom = true
        )

        binding.btnBack.setOnClickListener { finish() }
        binding.btnAddPinned.setOnClickListener { onAddChannelClicked() }
        CordBubbleApp.instance.registerStyleListener(this)
        com.cordbubble.app.core.theme.LauncherThemeApplier.apply(this, binding.root)
        renderList()
    }

    override fun onStyleChanged() {
        runOnUiThread {
            if (!isFinishing && !isDestroyed) {
                com.cordbubble.app.core.theme.LauncherThemeApplier.apply(this, binding.root)
            }
        }
    }

    override fun onDestroy() {
        CordBubbleApp.instance.unregisterStyleListener(this)
        super.onDestroy()
    }

    private fun onAddChannelClicked() {
        val rawUrl = binding.etChannelUrl.text?.toString().orEmpty().trim()
        val rawName = binding.etChannelName.text?.toString().orEmpty().trim()
        val normalized = PinnedChannelStore.normalizeDiscordChannelUrl(rawUrl)
        if (normalized == null) {
            Toast.makeText(this, R.string.msg_pinned_invalid, Toast.LENGTH_SHORT).show()
            return
        }
        val name = rawName.ifBlank { "Kênh ${normalized.substringAfterLast('/')}" }
        val setFirstAsDefault = PinnedChannelStore.getAll().isEmpty()
        PinnedChannelStore.addChannel(name = name, rawUrl = normalized, setDefault = setFirstAsDefault)
        binding.etChannelName.setText("")
        binding.etChannelUrl.setText("")
        notifyOverlayAndRender()
        Toast.makeText(this, R.string.msg_pinned_added, Toast.LENGTH_SHORT).show()
    }

    private fun renderList() {
        val list = PinnedChannelStore.getAll()
        binding.pinnedListContainer.removeAllViews()
        binding.tvPinnedEmpty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE

        val inflater = LayoutInflater.from(this)
        list.forEachIndexed { index, channel ->
            val itemBinding = ItemPinnedChannelBinding.inflate(inflater, binding.pinnedListContainer, false)
            itemBinding.tvPinnedName.text = channel.name
            itemBinding.tvPinnedUrl.text = channel.url
            itemBinding.tvDefaultBadge.visibility = if (channel.isDefault) View.VISIBLE else View.GONE
            itemBinding.btnSetDefault.isEnabled = !channel.isDefault

            itemBinding.btnMoveUp.isEnabled = index > 0
            itemBinding.btnMoveDown.isEnabled = index < list.lastIndex

            itemBinding.btnMoveUp.setOnClickListener {
                PinnedChannelStore.moveUp(channel.id)
                notifyOverlayAndRender()
            }
            itemBinding.btnMoveDown.setOnClickListener {
                PinnedChannelStore.moveDown(channel.id)
                notifyOverlayAndRender()
            }
            itemBinding.btnDelete.setOnClickListener {
                PinnedChannelStore.removeById(channel.id)
                notifyOverlayAndRender()
            }
            itemBinding.btnSetDefault.setOnClickListener {
                PinnedChannelStore.setDefault(channel.id)
                notifyOverlayAndRender()
                Toast.makeText(this, R.string.msg_pinned_default_set, Toast.LENGTH_SHORT).show()
            }
            itemBinding.btnRename.setOnClickListener {
                showRenameDialog(channel)
            }
            binding.pinnedListContainer.addView(itemBinding.root)
        }
    }

    private fun showRenameDialog(channel: PinnedChannel) {
        val input = EditText(this).apply {
            setText(channel.name)
            setSelection(text.length)
            setPadding(48, 32, 48, 24)
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.dialog_rename_title)
            .setView(input)
            .setPositiveButton(R.string.btn_save) { _, _ ->
                val next = input.text?.toString().orEmpty().trim()
                if (next.isNotEmpty()) {
                    PinnedChannelStore.rename(channel.id, next)
                    notifyOverlayAndRender()
                }
            }
            .setNegativeButton(R.string.btn_cancel, null)
            .show()
    }

    private fun notifyOverlayAndRender() {
        renderList()
        CordBubbleApp.instance.notifyStyleChanged()
    }
}
