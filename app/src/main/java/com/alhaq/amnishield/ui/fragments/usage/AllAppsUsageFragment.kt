package com.alhaq.amnishield.ui.fragments.usage

import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.app.DatePickerDialog
import android.app.PendingIntent
import android.app.PendingIntent.FLAG_IMMUTABLE
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.icu.util.Calendar
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity.RESULT_OK
import androidx.appcompat.widget.PopupMenu
import androidx.core.app.ActivityOptionsCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.alhaq.amnishield.R
import com.alhaq.amnishield.ui.components.InteractiveScreenTimeDonut
import com.alhaq.amnishield.ui.screens.AppUsageItem
import com.alhaq.amnishield.ui.theme.AmniShieldTheme
import com.alhaq.amnishield.utils.ThemeUtils
import com.alhaq.amnishield.databinding.AppUsageItemBinding
import com.alhaq.amnishield.databinding.DialogPermissionInfoBinding
import com.alhaq.amnishield.databinding.FragmentAllAppUsageBinding
import com.alhaq.amnishield.ui.activity.FragmentActivity
import com.alhaq.amnishield.ui.activity.SelectAppsActivity
import com.alhaq.amnishield.ui.fragments.BlocksManagerFragment
import com.alhaq.amnishield.utils.SavedPreferencesLoader
import com.alhaq.amnishield.utils.AccessibilityUtils
import com.alhaq.amnishield.utils.DisplayTimeFormatter
import com.alhaq.amnishield.utils.UsageStatsHelper
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

class AllAppsUsageFragment : Fragment() {

    companion object {
        const val FRAGMENT_ID = "all_app_usage"
        private const val MIN_VISIBLE_USAGE_MS = 180_000L
        private const val MAX_DAILY_USAGE_MS = 24L * 60L * 60L * 1_000L
        private const val SHORTCUT_ID_USAGE = "amnishield_usage_tracker"
        private const val SHORTCUT_CALLBACK_REQUEST_CODE = 3000
    }

    private var activeTimestampMillis: Long = System.currentTimeMillis()
    private var maxSelectableMillis: Long = activeTimestampMillis
    private var minSelectableMillis: Long = activeTimestampMillis

    private var _binding: FragmentAllAppUsageBinding? = null
    private val binding get() = _binding!!

    private val excludedPackages: MutableSet<String> = mutableSetOf()
    private lateinit var savedPreferencesLoader: SavedPreferencesLoader

    private var selectedPackageForDonut: String? = null
    private var isWebsiteModeActive: Boolean = false
    private var currentLoadedStats: List<Stat> = emptyList()

    val selectIgnoredAppsLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode != RESULT_OK) return@registerForActivityResult
            val chosen = result.data?.getStringArrayListExtra("SELECTED_APPS") ?: return@registerForActivityResult
            savedPreferencesLoader.saveIgnoredAppUsageTracker(chosen.toSet())
            refreshExcludedPackages()
            launchStatsRefresh(activeTimestampMillis)
        }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = FragmentAllAppUsageBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        savedPreferencesLoader = SavedPreferencesLoader(requireContext())
        if (!hasUsageStatsPermission(requireContext())) {
            showUsageStatsPermissionDialog()
        }

        binding.appUsageRecyclerView.layoutManager = LinearLayoutManager(requireContext())
        binding.appUsageRecyclerView.adapter = AppUsageAdapter(emptyList())

        lifecycleScope.launch(Dispatchers.IO) {
            refreshExcludedPackages()
            setUsageStats()
            findDataAvailabilityRange()
        }

        binding.btnBack.setOnClickListener {
            activity?.onBackPressedDispatcher?.onBackPressed()
        }
        binding.openMenu.setOnClickListener { presentOptionsMenu() }
        binding.selectDate.setOnClickListener {
            showDatePickerDialog(activeTimestampMillis, minSelectableMillis, maxSelectableMillis) { picked ->
                activeTimestampMillis = picked
                binding.selectDate.text = DisplayTimeFormatter.formatTimestampDate(picked)
                launchStatsRefresh(picked)
            }
        }
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    private fun launchStatsRefresh(timestampMillis: Long) {
        lifecycleScope.launch(Dispatchers.IO) {
            setUsageStats(toLocalDate(timestampMillis))
        }
    }

    private fun toLocalDate(timestampMillis: Long): LocalDate =
        Instant.ofEpochMilli(timestampMillis).atZone(ZoneId.systemDefault()).toLocalDate()

    private fun presentOptionsMenu() {
        val ctx = requireContext()
        val menu = PopupMenu(ctx, binding.openMenu)
        menu.menuInflater.inflate(R.menu.usage_tracker_options, menu.menu)
        menu.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.select_ignored -> {
                    val launch = Intent(ctx, SelectAppsActivity::class.java).apply {
                        putStringArrayListExtra(
                            "PRE_SELECTED_APPS",
                            ArrayList(savedPreferencesLoader.loadIgnoredAppUsageTracker()),
                        )
                    }
                    selectIgnoredAppsLauncher.launch(
                        launch,
                        ActivityOptionsCompat.makeCustomAnimation(ctx, R.anim.fade_in, R.anim.fade_out),
                    )
                    true
                }
                R.id.view_recommendations -> {
                    binding.main.smoothScrollTo(0, binding.recommendationCard.top)
                    true
                }
                R.id.add_shortcut_usage_tracker -> pinUsageTrackerShortcut(ctx)
                else -> false
            }
        }
        menu.show()
    }

    private fun pinUsageTrackerShortcut(context: Context): Boolean {
        val targetIntent = Intent(context, FragmentActivity::class.java).apply {
            action = Intent.ACTION_CREATE_SHORTCUT
            putExtra("fragment", FRAGMENT_ID)
        }
        val shortcut = ShortcutInfoCompat.Builder(context, SHORTCUT_ID_USAGE)
            .setShortLabel("Usage Stats")
            .setLongLabel("Usage Stats")
            .setIntent(targetIntent)
            .setIcon(IconCompat.createWithResource(context, R.drawable.baseline_query_stats_24))
            .build()

        val canPin = ShortcutManagerCompat.isRequestPinShortcutSupported(context)
        if (canPin && ShortcutManagerCompat.getDynamicShortcuts(context).any { it.id == SHORTCUT_ID_USAGE }) {
            return false
        }

        val callbackAction = "${context.packageName}.action.USAGE_SHORTCUT_CREATED"
        val callbackIntent = Intent(callbackAction).setPackage(context.packageName)
        val callbackPending = PendingIntent.getBroadcast(
            context,
            SHORTCUT_CALLBACK_REQUEST_CODE,
            callbackIntent,
            FLAG_IMMUTABLE,
        )
        ShortcutManagerCompat.requestPinShortcut(context, shortcut, callbackPending.intentSender)
        return true
    }

    fun findDataAvailabilityRange() {
        val ctx = context ?: return
        val statsManager = ctx.getSystemService(UsageStatsManager::class.java)
        val now = System.currentTimeMillis()
        val entries = statsManager.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, 0L, now)
        minSelectableMillis = entries.minByOrNull { it.firstTimeStamp }?.firstTimeStamp ?: now
        maxSelectableMillis = now
        activeTimestampMillis = now.coerceAtLeast(minSelectableMillis)
    }

    private fun refreshExcludedPackages() {
        val ctx = context ?: return
        excludedPackages.clear()
        excludedPackages.addAll(UsageStatsHelper.getExcludedPackages(ctx, savedPreferencesLoader))
    }

    override fun onResume() {
        super.onResume()
        lifecycleScope.launch(Dispatchers.IO) {
            refreshExcludedPackages()
            setUsageStats(toLocalDate(activeTimestampMillis))
            findDataAvailabilityRange()
        }
    }

    private fun showUsageStatsPermissionDialog() {
        val ctx = requireContext()
        val dialogBinding = DialogPermissionInfoBinding.inflate(layoutInflater)
        dialogBinding.title.text = getString(R.string.enable_2, "Device Usage Access")
        dialogBinding.desc.text =
            "AmniShield requires device usage access to monitor apps, helping you manage screen time effectively and stay focused on your goals. All statistics remain strictly on your device and are never uploaded or shared."
        dialogBinding.point1.text = "View daily screen time by app"
        dialogBinding.point2.visibility = View.GONE

        val dialog = MaterialAlertDialogBuilder(ctx)
            .setView(dialogBinding.root)
            .setCancelable(false)
            .show()

        dialogBinding.btnReject.setOnClickListener {
            dialog.dismiss()
            activity?.finish()
        }
        dialogBinding.btnAccept.setOnClickListener {
            Toast.makeText(ctx, "Find 'AmniShield' and press enable", Toast.LENGTH_LONG).show()
            requestUsageStatsPermission(ctx)
            dialog.dismiss()
        }
    }

    private suspend fun setUsageStats(date: LocalDate = LocalDate.now()) {
        val ctx = context ?: return
        refreshExcludedPackages()
        val helper = UsageStatsHelper(ctx)
        val filtered = helper.getForegroundStatsByDay(date).filter { stat ->
            stat.totalTime >= MIN_VISIBLE_USAGE_MS &&
                UsageStatsHelper.isTrackableApp(ctx, stat.packageName, excludedPackages)
        }

        withContext(Dispatchers.Main) {
            if (_binding == null || !isAdded) return@withContext
            runCatching {
                currentLoadedStats = filtered
                if (filtered.isEmpty()) {
                    Toast.makeText(requireContext(), "No data available", Toast.LENGTH_SHORT).show()
                }
                updateDonutChart(filtered)
                updateRecommendations(filtered, isWebsiteModeActive, selectedPackageForDonut)
                updateUsageList(isWebsiteModeActive, filtered)
                openDeepLinkedPackageIfRequested(helper, date, filtered)
            }.onFailure { err ->
                Log.e("AppUsageFragment", "Failed refreshing usage screen UI", err)
            }
        }
    }

    private fun openDeepLinkedPackageIfRequested(
        helper: UsageStatsHelper,
        date: LocalDate,
        loadedStats: List<Stat>,
    ) {
        val hostActivity = activity ?: return
        val requestedPackage = hostActivity.intent?.getStringExtra("target_package_name")
        if (requestedPackage.isNullOrEmpty()) return
        hostActivity.intent?.removeExtra("target_package_name")

        val matched = loadedStats.firstOrNull { it.packageName == requestedPackage }
            ?: helper.getForegroundStatsByDay(date).firstOrNull { it.packageName == requestedPackage }
            ?: return

        hostActivity.supportFragmentManager.beginTransaction()
            .setCustomAnimations(R.anim.fade_in, R.anim.fade_out)
            .replace(R.id.fragment_holder, AppUsageBreakdown(matched))
            .addToBackStack(null)
            .commit()
    }

    private fun updateUsageList(isWebMode: Boolean, appStats: List<Stat> = currentLoadedStats) {
        val adapter = binding.appUsageRecyclerView.adapter as? AppUsageAdapter ?: return
        if (!isWebMode) {
            val appItems = appStats.map { stat ->
                val pm = requireContext().packageManager
                val appLabel = try {
                    val appInfo = pm.getApplicationInfo(stat.packageName, 0)
                    appInfo.loadLabel(pm).toString()
                } catch (e: Exception) {
                    stat.packageName.substringAfterLast('.')
                }
                DisplayUsageItem(
                    id = stat.packageName,
                    title = appLabel,
                    durationMillis = stat.totalTime,
                    isWebsite = false,
                    originalStat = stat
                )
            }
            adapter.updateData(appItems)
        } else {
            val domainStatsMap = savedPreferencesLoader.loadWebsiteUsageStats()
            val ignoredDomains = savedPreferencesLoader.loadIgnoredWebDomains()
            val webItems = domainStatsMap.entries
                .filter { it.key !in ignoredDomains }
                .sortedByDescending { it.value }
                .map { entry ->
                    DisplayUsageItem(
                        id = entry.key,
                        title = entry.key,
                        durationMillis = entry.value,
                        isWebsite = true,
                        originalStat = null
                    )
                }
            adapter.updateData(webItems)
        }
    }

    private fun calculateTotalScreenTimeInHours(stats: List<Stat>): Long {
        val ctx = context ?: return stats.sumOf { it.totalTime }.coerceAtMost(MAX_DAILY_USAGE_MS)
        val selectedDate = toLocalDate(activeTimestampMillis)
        val zone = ZoneId.systemDefault()
        val dayStart = selectedDate.atStartOfDay(zone).toInstant().toEpochMilli()
        val dayEnd = minOf(
            selectedDate.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(),
            System.currentTimeMillis()
        )
        val maxWindow = (dayEnd - dayStart).coerceAtLeast(0L)
        val mergedMs = stats
            .flatMap { stat -> stat.sessions.map { s -> s.startTime.toInstant().toEpochMilli() to (s.startTime.toInstant().toEpochMilli() + s.durationMillis) } }
            .let { UsageStatsHelper.mergeIntervals(it) }
            .sumOf { (s, e) -> (e - s).coerceAtLeast(0L) }
        return if (mergedMs > 0L) {
            mergedMs.coerceAtMost(maxWindow)
        } else {
            stats.sumOf { it.totalTime }.coerceAtMost(maxWindow)
        }
    }

    private fun updateRecommendations(
        statsList: List<Stat>,
        isWebMode: Boolean = isWebsiteModeActive,
        selectedItem: String? = null
    ) {
        if (!isWebMode) {
            val ctx = context
            val distractingOnly = if (ctx != null) {
                statsList.filter { stat ->
                    val cat = com.alhaq.amnishield.utils.FocusHabitAdvisor.classifyApp(
                        ctx,
                        stat.packageName,
                        excludedPackages
                    )
                    cat != com.alhaq.amnishield.utils.AppDistractionCategory.EXEMPT
                }.sortedWith(
                    compareBy<Stat> { stat ->
                        val cat = com.alhaq.amnishield.utils.FocusHabitAdvisor.classifyApp(
                            ctx,
                            stat.packageName,
                            excludedPackages
                        )
                        if (cat == com.alhaq.amnishield.utils.AppDistractionCategory.OTHER) 1 else 0
                    }.thenByDescending { it.totalTime }
                )
            } else {
                statsList.sortedByDescending { it.totalTime }
            }
            val topApps = if (selectedItem != null && selectedItem != "other_apps") {
                val selectedStat = distractingOnly.find { it.packageName == selectedItem }
                if (selectedStat != null) {
                    listOf(selectedStat) + distractingOnly.filter { it.packageName != selectedItem }.take(2)
                } else {
                    distractingOnly.take(3)
                }
            } else {
                distractingOnly.take(3)
            }

            binding.recommendationTitle.text = "Recommended apps to control"
            if (topApps.isEmpty()) {
                binding.recommendationSubtitle.text = "No usage data available for recommendations on this date."
                setRecommendationRow(0, null)
                setRecommendationRow(1, null)
                setRecommendationRow(2, null)
                return
            }

            binding.recommendationSubtitle.text = if (selectedItem != null && selectedItem != "other_apps") {
                "Selected app highlighted from screen time chart"
            } else {
                "Based on your highest usage apps for this day"
            }

            setRecommendationRow(0, topApps.getOrNull(0))
            setRecommendationRow(1, topApps.getOrNull(1))
            setRecommendationRow(2, topApps.getOrNull(2))
        } else {
            val domainStatsMap = savedPreferencesLoader.loadWebsiteUsageStats()
            val sortedWebsites = domainStatsMap.entries.sortedByDescending { it.value }
            val topWebsites = if (selectedItem != null && selectedItem != "other_sites") {
                val matched = sortedWebsites.find { it.key == selectedItem }
                if (matched != null) {
                    listOf(matched) + sortedWebsites.filter { it.key != selectedItem }.take(2)
                } else {
                    sortedWebsites.take(3)
                }
            } else {
                sortedWebsites.take(3)
            }

            binding.recommendationTitle.text = "Recommended websites to control"
            if (topWebsites.isEmpty()) {
                binding.recommendationSubtitle.text = "No website usage recorded yet on this date."
                setRecommendationWebRow(0, null)
                setRecommendationWebRow(1, null)
                setRecommendationWebRow(2, null)
                return
            }

            binding.recommendationSubtitle.text = if (selectedItem != null && selectedItem != "other_sites") {
                "Selected web domain highlighted from browsing chart"
            } else {
                "Based on your highest visited web domains"
            }

            setRecommendationWebRow(0, topWebsites.getOrNull(0))
            setRecommendationWebRow(1, topWebsites.getOrNull(1))
            setRecommendationWebRow(2, topWebsites.getOrNull(2))
        }
    }

    private fun setRecommendationRow(index: Int, stat: Stat?) {
        val row = when (index) {
            0 -> binding.recommendationItem1
            1 -> binding.recommendationItem2
            else -> binding.recommendationItem3
        }
        val iconView: ImageView = when (index) {
            0 -> binding.recommendationIcon1
            1 -> binding.recommendationIcon2
            else -> binding.recommendationIcon3
        }
        val textView: TextView = when (index) {
            0 -> binding.recommendationText1
            1 -> binding.recommendationText2
            else -> binding.recommendationText3
        }

        if (stat == null) {
            row.visibility = View.GONE
            return
        }

        val pm = requireContext().packageManager
        val appName = try {
            val appInfo = pm.getApplicationInfo(stat.packageName, 0)
            iconView.setImageDrawable(pm.getApplicationIcon(appInfo))
            pm.getApplicationLabel(appInfo).toString()
        } catch (_: Exception) {
            iconView.setImageResource(R.drawable.baseline_android_24)
            stat.packageName.substringAfterLast('.')
        }

        val minutes = (stat.totalTime / 60000L).toInt()
        val riskText = when {
            minutes >= 240 || stat.sessions.size >= 35 -> "High"
            minutes >= 120 || stat.sessions.size >= 20 -> "Moderate"
            else -> "Elevated"
        }

        textView.text = "$appName • ${DisplayTimeFormatter.formatDurationWords(stat.totalTime, false)} • $riskText risk"
        row.visibility = View.VISIBLE
        row.setOnClickListener {
            activity?.supportFragmentManager?.beginTransaction()
                ?.setCustomAnimations(R.anim.fade_in, R.anim.fade_out)
                ?.replace(R.id.fragment_holder, AppUsageBreakdown(stat))
                ?.addToBackStack(null)
                ?.commit()
        }
    }

    private fun setRecommendationWebRow(index: Int, entry: Map.Entry<String, Long>?) {
        val row = when (index) {
            0 -> binding.recommendationItem1
            1 -> binding.recommendationItem2
            else -> binding.recommendationItem3
        }
        val iconView: ImageView = when (index) {
            0 -> binding.recommendationIcon1
            1 -> binding.recommendationIcon2
            else -> binding.recommendationIcon3
        }
        val textView: TextView = when (index) {
            0 -> binding.recommendationText1
            1 -> binding.recommendationText2
            else -> binding.recommendationText3
        }

        if (entry == null) {
            row.visibility = View.GONE
            return
        }

        iconView.setImageResource(R.drawable.baseline_language_24)
        val domain = entry.key
        val minutes = (entry.value / 60000L).toInt()
        val riskText = when {
            minutes >= 120 -> "High"
            minutes >= 45 -> "Moderate"
            else -> "Standard"
        }

        textView.text = "$domain • ${DisplayTimeFormatter.formatDurationWords(entry.value, false)} • $riskText risk"
        row.visibility = View.VISIBLE
        row.setOnClickListener {
            showWebsiteControlDialog(domain, entry.value)
        }
    }

    private fun showWebsiteControlDialog(domain: String, durationMillis: Long = 0L) {
        val blockedWebsites = savedPreferencesLoader.loadBlockedWebsites()
        val isAlreadyBlocked = blockedWebsites.contains(domain)
        val hasExistingWebsiteRules = blockedWebsites.isNotEmpty() ||
                savedPreferencesLoader.loadAppBlockerScheduleRules().any { it.packageName == "website_blocker" }

        val timeSnippet = if (durationMillis > 0) {
            "Browsing time today: ${DisplayTimeFormatter.formatDurationWords(durationMillis, false)}\n\n"
        } else ""

        val dialogBuilder = MaterialAlertDialogBuilder(requireContext())
            .setTitle("Control Website: $domain")

        if (hasExistingWebsiteRules) {
            if (isAlreadyBlocked) {
                dialogBuilder.setMessage("${timeSnippet}This domain is currently in your active website blocklist.\n\nChoose an action:")
                    .setPositiveButton("Create New Rule") { _, _ ->
                        openCreateWebsiteRule(domain)
                    }
                    .setNeutralButton("Remove from Blocklist") { _, _ ->
                        val updated = blockedWebsites.toMutableSet()
                        updated.remove(domain)
                        savedPreferencesLoader.saveBlockedWebsites(updated)
                        Toast.makeText(requireContext(), "Removed $domain from website blocklist", Toast.LENGTH_SHORT).show()
                    }
                    .setNegativeButton("Cancel", null)
            } else {
                dialogBuilder.setMessage("${timeSnippet}Choose how you would like to restrict $domain:")
                    .setPositiveButton("Add to Existing Rule") { _, _ ->
                        val updated = blockedWebsites.toMutableSet()
                        updated.add(domain)
                        savedPreferencesLoader.saveBlockedWebsites(updated)
                        Toast.makeText(requireContext(), "Added $domain to active website blocklist", Toast.LENGTH_LONG).show()
                    }
                    .setNeutralButton("Create New Rule") { _, _ ->
                        openCreateWebsiteRule(domain)
                    }
                    .setNegativeButton("Cancel", null)
            }
        } else {
            dialogBuilder.setMessage("${timeSnippet}No website blocking rules are currently active.\n\nCreate a new schedule or always-block rule with $domain in the blocklist:")
                .setPositiveButton("Create New Rule") { _, _ ->
                    openCreateWebsiteRule(domain)
                }
                .setNegativeButton("Cancel", null)
        }

        dialogBuilder.show()
    }

    private fun openCreateWebsiteRule(domain: String) {
        val intent = Intent(requireContext(), FragmentActivity::class.java).apply {
            putExtra("fragment", BlocksManagerFragment.FRAGMENT_ID)
            putExtra("action", "create")
            putExtra("prefill_target", "WEBSITE_BLOCKER")
            putExtra("prefill_website", domain)
        }
        val options = ActivityOptionsCompat.makeCustomAnimation(
            requireContext(),
            R.anim.fade_in,
            R.anim.fade_out
        )
        startActivity(intent, options.toBundle())
    }

    private fun showDatePickerDialog(
        initialDateMillis: Long,
        minDateMillis: Long,
        maxDateMillis: Long,
        onDateSelected: (Long) -> Unit,
    ) {
        val current = Calendar.getInstance().apply { timeInMillis = initialDateMillis }
        DatePickerDialog(
            requireContext(),
            { _, year, month, day ->
                val chosen = Calendar.getInstance().apply { set(year, month, day) }
                onDateSelected(chosen.timeInMillis)
            },
            current.get(Calendar.YEAR),
            current.get(Calendar.MONTH),
            current.get(Calendar.DAY_OF_MONTH),
        ).apply {
            datePicker.minDate = minDateMillis
            datePicker.maxDate = maxDateMillis
            show()
        }
    }

    private fun updateDonutChart(statsList: List<Stat>) {
        val totalMillis = calculateTotalScreenTimeInHours(statsList)
        val totalFormatted = DisplayTimeFormatter.formatDurationWords(totalMillis, false)
        val sortedStats = statsList.sortedByDescending { it.totalTime }
        val pm = requireContext().packageManager

        val topApps = sortedStats.map { stat ->
            val label = try {
                val appInfo = pm.getApplicationInfo(stat.packageName, 0)
                appInfo.loadLabel(pm).toString()
            } catch (e: Exception) {
                stat.packageName.substringAfterLast('.')
            }
            val progressRatio = if (totalMillis > 0) stat.totalTime.toFloat() / totalMillis.toFloat() else 0f
            AppUsageItem(
                name = label,
                packageName = stat.packageName,
                timeFormatted = DisplayTimeFormatter.formatDurationWords(stat.totalTime, false),
                progress = progressRatio
            )
        }

        val domainStatsMap = savedPreferencesLoader.loadWebsiteUsageStats()
        val totalWebMillis = domainStatsMap.values.sum().coerceAtLeast(1L)
        val topWebsites = domainStatsMap.entries.sortedByDescending { it.value }.map { entry ->
            AppUsageItem(
                name = entry.key,
                packageName = entry.key,
                timeFormatted = DisplayTimeFormatter.formatDurationWords(entry.value, false),
                progress = (entry.value.toFloat() / totalWebMillis.toFloat())
            )
        }
        val totalWebFormatted = DisplayTimeFormatter.formatDurationWords(totalWebMillis, false)

        binding.composeDonutChart.setContent {
            val activeTheme = ThemeUtils.resolveAppTheme(requireContext())
            var currentMode by remember { mutableStateOf(if (isWebsiteModeActive) "websites" else "apps") }
            val isAppTrackingOn = savedPreferencesLoader.isAppUsageTrackingEnabled()
            val isWebTrackingOn = savedPreferencesLoader.isWebsiteUsageTrackingEnabled()

            AmniShieldTheme(appTheme = activeTheme) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // Category Selector Pills: Apps vs Websites
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterChip(
                            selected = currentMode == "apps",
                            onClick = {
                                currentMode = "apps"
                                isWebsiteModeActive = false
                                selectedPackageForDonut = null
                                updateRecommendations(statsList, false, null)
                                updateUsageList(false, statsList)
                            },
                            label = { Text("Apps", fontSize = 13.sp) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.padding(end = 8.dp)
                        )
                        FilterChip(
                            selected = currentMode == "websites",
                            onClick = {
                                currentMode = "websites"
                                isWebsiteModeActive = true
                                selectedPackageForDonut = null
                                updateRecommendations(statsList, true, null)
                                updateUsageList(true, statsList)
                            },
                            label = { Text("Websites", fontSize = 13.sp) },
                            shape = RoundedCornerShape(12.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    if (currentMode == "apps") {
                        if (!isAppTrackingOn) {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp)
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        text = "App Usage Tracking Paused",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "Enable App Tracking in Settings to log screen time.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        } else {
                            InteractiveScreenTimeDonut(
                                totalDurationFormatted = if (totalMillis > 0) totalFormatted else "0m",
                                apps = topApps,
                                selectedAppPackage = selectedPackageForDonut,
                                onAppSelected = { pkg ->
                                    selectedPackageForDonut = if (selectedPackageForDonut == pkg) null else pkg
                                    updateRecommendations(statsList, false, selectedPackageForDonut)
                                }
                            )
                        }
                    } else {
                        if (!isWebTrackingOn) {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp)
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        text = "Website Usage Tracking Paused",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "Enable Website Tracking in Settings to record domain durations on-device.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        } else {
                            InteractiveScreenTimeDonut(
                                totalDurationFormatted = if (totalWebMillis > 0) totalWebFormatted else "0m",
                                apps = topWebsites,
                                selectedAppPackage = selectedPackageForDonut,
                                onAppSelected = { domain ->
                                    selectedPackageForDonut = if (selectedPackageForDonut == domain) null else domain
                                    updateRecommendations(statsList, true, selectedPackageForDonut)
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    data class DisplayUsageItem(
        val id: String,
        val title: String,
        val durationMillis: Long,
        val isWebsite: Boolean = false,
        val originalStat: Stat? = null
    )

    inner class AppUsageViewHolder(private val rowBinding: AppUsageItemBinding) :
        RecyclerView.ViewHolder(rowBinding.root) {

        fun bind(entry: DisplayUsageItem, pm: PackageManager) {
            rowBinding.appName.text = entry.title
            rowBinding.appUsage.text = DisplayTimeFormatter.formatDurationWords(entry.durationMillis)

            val appStat = entry.originalStat
            if (!entry.isWebsite && appStat != null) {
                bindAppEntry(entry, appStat, pm)
            } else {
                bindWebsiteEntry(entry)
            }
        }

        private fun bindAppEntry(entry: DisplayUsageItem, stat: Stat, pm: PackageManager) {
            val icon = runCatching { pm.getApplicationInfo(stat.packageName, 0).loadIcon(pm) }.getOrNull()
            rowBinding.appIcon.setImageDrawable(icon)
            rowBinding.root.setOnClickListener {
                activity?.supportFragmentManager?.beginTransaction()
                    ?.setCustomAnimations(R.anim.fade_in, R.anim.fade_out)
                    ?.replace(R.id.fragment_holder, AppUsageBreakdown(stat))
                    ?.addToBackStack(null)
                    ?.commit()
            }
            rowBinding.root.setOnLongClickListener {
                promptIgnoreApp(stat.packageName)
                true
            }
        }

        private fun bindWebsiteEntry(entry: DisplayUsageItem) {
            rowBinding.appIcon.setImageResource(R.drawable.baseline_language_24)
            rowBinding.root.setOnClickListener {
                showWebsiteControlDialog(entry.title, entry.durationMillis)
            }
            rowBinding.root.setOnLongClickListener {
                promptIgnoreDomain(entry.title)
                true
            }
        }

        private fun promptIgnoreApp(targetPackage: String) {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Add to ignored packages?")
                .setMessage("This action will cause the tracker to not display any stats from this app.")
                .setCancelable(true)
                .setPositiveButton("Okay") { _, _ ->
                    val updated = savedPreferencesLoader.loadIgnoredAppUsageTracker().toMutableSet().apply {
                        add(targetPackage)
                    }
                    excludedPackages.addAll(updated)
                    savedPreferencesLoader.saveIgnoredAppUsageTracker(updated)
                    launchStatsRefresh(activeTimestampMillis)
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        private fun promptIgnoreDomain(domain: String) {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Ignore Website Domain?")
                .setMessage("Hide statistics for $domain from web browsing tracking.")
                .setPositiveButton("Ignore Domain") { _, _ ->
                    val updated = savedPreferencesLoader.loadIgnoredWebDomains().toMutableSet().apply {
                        add(domain)
                    }
                    savedPreferencesLoader.saveIgnoredWebDomains(updated)
                    updateUsageList(isWebMode = true)
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
    }

    inner class AppUsageAdapter(
        private var entries: List<DisplayUsageItem>,
    ) : RecyclerView.Adapter<AppUsageViewHolder>() {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): AppUsageViewHolder {
            val rowBinding = AppUsageItemBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return AppUsageViewHolder(rowBinding)
        }

        override fun onBindViewHolder(holder: AppUsageViewHolder, position: Int) {
            holder.bind(entries[position], holder.itemView.context.packageManager)
        }

        @SuppressLint("NotifyDataSetChanged")
        fun updateData(newItems: List<DisplayUsageItem>) {
            entries = newItems
            notifyDataSetChanged()
        }

        override fun getItemCount(): Int = entries.size
    }

    @Suppress("DEPRECATION")
    fun hasUsageStatsPermission(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val uid = android.os.Process.myUid()
        val result = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, uid, context.packageName)
        } else {
            appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, uid, context.packageName)
        }
        return result == AppOpsManager.MODE_ALLOWED
    }

    fun requestUsageStatsPermission(context: Context) {
        val settingsIntent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        context.startActivity(settingsIntent)
    }

    data class UsageSession(
        val startTime: ZonedDateTime,
        val durationMillis: Long
    )

    class Stat(
        val packageName: String,
        val totalTime: Long,
        val sessions: List<UsageSession>
    ) {
        val startTimes: List<ZonedDateTime>
            get() = sessions.map { it.startTime }
    }

}
