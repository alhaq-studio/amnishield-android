package com.alhaq.amnishield.ui.activity

import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.os.Bundle
import android.os.Process
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.SearchView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.alhaq.amnishield.R
import com.alhaq.amnishield.data.blockers.PackageWand
import com.alhaq.amnishield.databinding.ActivitySelectAppsBinding
import com.alhaq.amnishield.databinding.DialogAddKeywordBinding
import com.alhaq.amnishield.security.SystemExclusionManager
import com.alhaq.amnishield.utils.ThemeUtils
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SelectAppsActivity : AppCompatActivity() {

    data class AppItem(
        val packageName: String,
        val appInfo: ApplicationInfo? = null,
        val displayName: String = packageName,
    )

    private data class CategoryOption(
        val label: String,
        val categoryKey: String,
        val packages: HashSet<String>,
    )

    private lateinit var binding: ActivitySelectAppsBinding
    private lateinit var adapter: ApplicationAdapter
    private val selectedPackages = HashSet<String>()
    private val allEntries = mutableListOf<AppItem>()
    private var currentQuery: String = ""
    private var isAllVisibleSelected: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeUtils.applyTheme(this)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivitySelectAppsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        applySystemInsets()

        intent.getStringArrayListExtra(EXTRA_PRE_SELECTED)?.let(selectedPackages::addAll)
        populateEntries()

        adapter = ApplicationAdapter(
            onToggleRequested = ::handleToggleRequest,
        )
        binding.appList.layoutManager = LinearLayoutManager(this)
        binding.appList.adapter = adapter

        configureCategoryMenu()
        configureSelectAllButton()
        configureConfirmButton()
        configureSearchBox()

        refreshDisplayedList()
    }

    private fun applySystemInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.main) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            WindowInsetsCompat.CONSUMED
        }
    }

    private fun populateEntries() {
        allEntries.clear()
        val explicitPackages = if (intent.hasExtra(EXTRA_APP_LIST)) {
            intent.getStringArrayListExtra(EXTRA_APP_LIST)
        } else {
            null
        }

        if (explicitPackages != null) {
            explicitPackages.forEach { pkg -> allEntries.add(buildItemForPackage(pkg)) }
            return
        }

        val launcher = getSystemService(LAUNCHER_APPS_SERVICE) as LauncherApps
        val discovered = mutableSetOf<String>()
        val ownHandle = Process.myUserHandle()

        for (profile in launcher.profiles) {
            val activities = launcher.getActivityList(null, profile)
            for (activityInfo in activities) {
                val info = activityInfo.applicationInfo
                if (info.packageName == packageName) continue
                discovered.add(info.packageName)
                val suffix = if (profile == ownHandle) "" else " (Work)"
                val label = info.loadLabel(packageManager).toString()
                allEntries.add(AppItem(info.packageName, info, label + suffix))
            }
        }

        for (pkg in selectedPackages) {
            if (pkg !in discovered) {
                allEntries.add(buildItemForPackage(pkg))
            }
        }
        allEntries.sortBy { it.displayName.lowercase() }
    }

    private fun buildItemForPackage(pkg: String): AppItem = runCatching {
        val info = packageManager.getApplicationInfo(pkg, 0)
        AppItem(pkg, info, info.loadLabel(packageManager).toString())
    }.getOrElse {
        AppItem(pkg)
    }

    private fun configureCategoryMenu() {
        val menuMap = mapOf(
            R.id.select_social_media to CategoryOption("Social Media", "social_media", PackageWand.SOCIAL_MEDIA_APPS),
            R.id.select_gaming_apps to CategoryOption("Gaming", "gaming", PackageWand.GAMING_APPS),
            R.id.select_entertainment_apps to CategoryOption("Entertainment", "entertainment", PackageWand.ENTERTAINMENT_APPS),
            R.id.select_dating_apps to CategoryOption("Dating", "dating", PackageWand.DATING_APPS),
            R.id.select_shopping_apps to CategoryOption("Shopping", "shopping", PackageWand.SHOPPING_APPS),
            R.id.select_news_apps to CategoryOption("News & Media", "news", PackageWand.NEWS_APPS),
            R.id.select_productive_apps to CategoryOption("Productive", "productive", PackageWand.PRODUCTIVE_APPS),
        )

        binding.selectAppsMagic.setOnClickListener {
            val menu = PopupMenu(this, binding.selectAppsMagic)
            menu.menuInflater.inflate(R.menu.app_wand, menu.menu)
            menu.setOnMenuItemClickListener { item ->
                if (item.itemId == R.id.add_a_custom_package) {
                    promptAddCustomPackage()
                    return@setOnMenuItemClickListener true
                }
                val option = menuMap[item.itemId] ?: return@setOnMenuItemClickListener false
                applyCategorySelection(option)
                true
            }
            menu.show()
        }
    }

    private fun configureSelectAllButton() {
        binding.selectAll.setOnClickListener {
            val visible = adapter.currentList
            if (isAllVisibleSelected) {
                visible.forEach { selectedPackages.remove(it.packageName) }
            } else {
                visible.forEach { entry ->
                    if (!SystemExclusionManager.isSettingsApp(entry.packageName)) {
                        selectedPackages.add(entry.packageName)
                    }
                }
            }
            refreshDisplayedList(forceRebind = true)
        }
    }

    private fun configureConfirmButton() {
        binding.confirmSelection.setOnClickListener {
            intent.putStringArrayListExtra(EXTRA_SELECTED, ArrayList(selectedPackages))
            setResult(RESULT_OK, intent)
            finish()
        }
    }

    private fun configureSearchBox() {
        binding.searchView.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(query: String?): Boolean = false

            override fun onQueryTextChange(newText: String?): Boolean {
                currentQuery = newText?.trim().orEmpty()
                refreshDisplayedList()
                return true
            }
        })
    }

    private fun handleToggleRequest(
        item: AppItem,
        shouldSelect: Boolean,
        onSettled: (Boolean) -> Unit,
    ) {
        if (shouldSelect && SystemExclusionManager.isSettingsApp(item.packageName)) {
            showSettingsWarning(
                onApprove = {
                    selectedPackages.add(item.packageName)
                    syncSelectAllLabel()
                    onSettled(true)
                },
                onDismiss = {
                    selectedPackages.remove(item.packageName)
                    syncSelectAllLabel()
                    onSettled(false)
                },
            )
            return
        }

        if (shouldSelect) {
            selectedPackages.add(item.packageName)
        } else {
            selectedPackages.remove(item.packageName)
        }
        syncSelectAllLabel()
        onSettled(shouldSelect)
    }

    private fun refreshDisplayedList(forceRebind: Boolean = false) {
        val visibleItems = if (currentQuery.isEmpty()) {
            sortSelectedItemsToTop(allEntries)
        } else {
            allEntries.filter { entry ->
                entry.displayName.contains(currentQuery, ignoreCase = true) ||
                    entry.packageName.contains(currentQuery, ignoreCase = true)
            }
        }
        adapter.submitList(visibleItems) {
            if (forceRebind) {
                adapter.notifyItemRangeChanged(0, visibleItems.size)
            }
            syncSelectAllLabel()
        }
        syncSelectAllLabel()
    }

    private fun syncSelectAllLabel() {
        val visible = adapter.currentList
        isAllVisibleSelected = visible.isNotEmpty() && visible.all { it.packageName in selectedPackages }
        binding.selectAll.text = getString(
            if (isAllVisibleSelected) R.string.clear_all else R.string.select_all,
        )
    }

    fun sortSelectedItemsToTop(appItemList: List<AppItem>): List<AppItem> =
        appItemList.sortedWith(
            compareBy<AppItem> { it.packageName !in selectedPackages }
                .thenBy { it.displayName.lowercase() },
        )

    private fun applyCategorySelection(option: CategoryOption) {
        var addedCount = 0
        for (item in allEntries) {
            val matchesExplicit = item.packageName in option.packages
            val matchesCategory = item.appInfo != null &&
                PackageWand.getCategoryForPackage(item.packageName, item.appInfo) == option.categoryKey
            if (matchesExplicit || matchesCategory) {
                selectedPackages.add(item.packageName)
                addedCount++
            }
        }
        refreshDisplayedList(forceRebind = true)
        val feedback = if (addedCount > 0) {
            "Selected $addedCount ${option.label} apps"
        } else {
            "No ${option.label} apps found installed"
        }
        Toast.makeText(this, feedback, Toast.LENGTH_SHORT).show()
    }

    private fun promptAddCustomPackage() {
        val dialogBinding = DialogAddKeywordBinding.inflate(layoutInflater)
        dialogBinding.wHint.hint = "com.real.android.app"

        MaterialAlertDialogBuilder(this)
            .setTitle("Add a custom package")
            .setView(dialogBinding.root)
            .setPositiveButton(getString(R.string.add)) { dialog, _ ->
                val pkg = dialogBinding.keywordInput.text?.toString()?.trim().orEmpty()
                if (pkg.isNotEmpty()) {
                    if (allEntries.none { it.packageName == pkg }) {
                        allEntries.add(buildItemForPackage(pkg))
                        selectedPackages.add(pkg)
                        refreshDisplayedList(forceRebind = true)
                        Toast.makeText(this, "Added Successfully", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(this, "Package already exists", Toast.LENGTH_SHORT).show()
                    }
                }
                dialog.dismiss()
            }
            .setNegativeButton(getString(R.string.cancel)) { dialog, _ -> dialog.dismiss() }
            .show()
    }

    private fun showSettingsWarning(onApprove: () -> Unit, onDismiss: () -> Unit) {
        MaterialAlertDialogBuilder(this)
            .setTitle("System Settings Warning")
            .setMessage(
                "Blocking System Settings can prevent you from configuring Wi-Fi, Bluetooth, network connections, or screen brightness.\n\n" +
                    "To prevent AmniShield from being stopped or uninstalled without locking yourself out of Settings, we recommend enabling Anti-Uninstall Protection instead.",
            )
            .setPositiveButton("Block Settings Anyway") { _, _ -> onApprove() }
            .setNegativeButton(getString(R.string.cancel)) { _, _ -> onDismiss() }
            .setOnCancelListener { onDismiss() }
            .show()
    }

    private inner class AppRowHolder(root: View) : RecyclerView.ViewHolder(root) {
        val iconView: ImageView = root.findViewById(R.id.app_icon)
        val nameView: TextView = root.findViewById(R.id.app_name)
        val checkBox: CheckBox = root.findViewById(R.id.checkbox)
        var iconLoadJob: Job? = null
        var boundPackage: String? = null
    }

    private inner class ApplicationAdapter(
        private val onToggleRequested: (AppItem, Boolean, (Boolean) -> Unit) -> Unit,
    ) : ListAdapter<AppItem, AppRowHolder>(AppItemDiffCallback) {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): AppRowHolder {
            val row = LayoutInflater.from(parent.context)
                .inflate(R.layout.select_apps_item, parent, false)
            return AppRowHolder(row)
        }

        override fun onBindViewHolder(holder: AppRowHolder, position: Int) {
            val entry = getItem(position)
            holder.boundPackage = entry.packageName
            holder.nameView.text = entry.displayName
            bindIcon(holder, entry)
            bindCheckbox(holder, entry)
        }

        override fun onViewRecycled(holder: AppRowHolder) {
            holder.iconLoadJob?.cancel()
            holder.iconLoadJob = null
            holder.boundPackage = null
            super.onViewRecycled(holder)
        }

        private fun bindIcon(holder: AppRowHolder, entry: AppItem) {
            holder.iconLoadJob?.cancel()
            val appInfo = entry.appInfo
            if (appInfo == null) {
                holder.iconView.setImageResource(android.R.drawable.sym_def_app_icon)
                return
            }
            holder.iconView.setImageDrawable(null)
            val expectedPackage = entry.packageName
            val pm = holder.itemView.context.packageManager
            holder.iconLoadJob = lifecycleScope.launch(Dispatchers.IO) {
                val drawable = runCatching { appInfo.loadIcon(pm) }.getOrNull()
                withContext(Dispatchers.Main) {
                    if (holder.boundPackage == expectedPackage && drawable != null) {
                        holder.iconView.setImageDrawable(drawable)
                    }
                }
            }
        }

        private fun bindCheckbox(holder: AppRowHolder, entry: AppItem) {
            val applyState: (Boolean) -> Unit = { checked ->
                holder.checkBox.setOnCheckedChangeListener(null)
                holder.checkBox.isChecked = checked
                holder.checkBox.setOnCheckedChangeListener { _, isChecked ->
                    onToggleRequested(entry, isChecked) { settled ->
                        if (holder.boundPackage == entry.packageName && holder.checkBox.isChecked != settled) {
                            holder.checkBox.setOnCheckedChangeListener(null)
                            holder.checkBox.isChecked = settled
                            bindCheckbox(holder, entry)
                        }
                    }
                }
            }

            applyState(entry.packageName in selectedPackages)

            holder.itemView.setOnClickListener {
                val desired = !holder.checkBox.isChecked
                onToggleRequested(entry, desired) { settled ->
                    if (holder.boundPackage == entry.packageName) {
                        applyState(settled)
                    }
                }
            }
        }
    }

    private object AppItemDiffCallback : DiffUtil.ItemCallback<AppItem>() {
        override fun areItemsTheSame(oldItem: AppItem, newItem: AppItem): Boolean =
            oldItem.packageName == newItem.packageName

        override fun areContentsTheSame(oldItem: AppItem, newItem: AppItem): Boolean =
            oldItem.packageName == newItem.packageName && oldItem.displayName == newItem.displayName
    }

    private companion object {
        private const val EXTRA_PRE_SELECTED = "PRE_SELECTED_APPS"
        private const val EXTRA_APP_LIST = "APP_LIST"
        private const val EXTRA_SELECTED = "SELECTED_APPS"
    }
}
