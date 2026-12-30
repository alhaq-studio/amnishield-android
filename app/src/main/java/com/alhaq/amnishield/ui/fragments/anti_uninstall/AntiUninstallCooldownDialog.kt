package com.alhaq.amnishield.ui.fragments.anti_uninstall

import android.content.Context
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Single-window Material 3 cooldown picker for Anti-Uninstall fragments.
 * Avoids nesting a Compose AlertDialog inside a framework android.app.Dialog,
 * which traps focus and back dispatch on Android 15-17.
 */
internal object AntiUninstallCooldownDialog {
    private val OPTIONS = listOf(2, 5, 10, 15, 30)

    fun show(
        context: Context,
        title: String,
        subtitle: String,
        selectedMinutes: Int,
        minAllowedMinutes: Int = 2,
        lockReason: String? = null,
        onSelectMinutes: (Int) -> Unit
    ) {
        val density = context.resources.displayMetrics.density
        val padH = (24 * density).toInt()
        val padV = (8 * density).toInt()

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padH, padV, padH, 0)
        }

        val messageText = buildString {
            append(subtitle)
            if (!lockReason.isNullOrBlank()) {
                append("\n\n")
                append(lockReason)
            }
        }

        val labels = OPTIONS.map { mins ->
            buildString {
                append("$mins minutes")
                if (mins == 5) append(" (Recommended Default)")
                if (mins < minAllowedMinutes) append(" — locked")
            }
        }

        val listView = ListView(context).apply {
            choiceMode = ListView.CHOICE_MODE_SINGLE
            adapter = object : ArrayAdapter<String>(
                context,
                android.R.layout.simple_list_item_single_choice,
                labels
            ) {
                override fun isEnabled(position: Int): Boolean = OPTIONS[position] >= minAllowedMinutes

                override fun getView(position: Int, convertView: android.view.View?, parent: android.view.ViewGroup): android.view.View {
                    val view = super.getView(position, convertView, parent) as TextView
                    val enabled = isEnabled(position)
                    view.isEnabled = enabled
                    view.alpha = if (enabled) 1f else 0.4f
                    return view
                }
            }
            val selectedIndex = OPTIONS.indexOf(selectedMinutes)
            if (selectedIndex >= 0) {
                setItemChecked(selectedIndex, true)
            }
        }

        container.addView(listView)

        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle(title)
            .setMessage(messageText)
            .setView(container)
            .setNegativeButton(android.R.string.cancel, null)
            .create()

        listView.setOnItemClickListener { _, _, position, _ ->
            val mins = OPTIONS[position]
            if (mins < minAllowedMinutes) {
                Toast.makeText(
                    context,
                    "Cannot lower cooldown right now.",
                    Toast.LENGTH_SHORT
                ).show()
                return@setOnItemClickListener
            }
            dialog.dismiss()
            onSelectMinutes(mins)
        }

        dialog.show()
    }
}
