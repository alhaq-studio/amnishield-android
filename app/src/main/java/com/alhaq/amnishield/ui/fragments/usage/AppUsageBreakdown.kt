package com.alhaq.amnishield.ui.fragments.usage

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.alhaq.amnishield.R
import com.alhaq.amnishield.data.blockers.AppBlockScheduleRule
import com.alhaq.amnishield.databinding.FragmentAppUsageBreakdownBinding
import com.alhaq.amnishield.services.AmniShieldAccessibilityService
import com.alhaq.amnishield.ui.activity.FragmentActivity
import com.alhaq.amnishield.ui.dialogs.SetLaunchLimitDialog
import com.alhaq.amnishield.ui.fragments.BlocksManagerFragment
import com.alhaq.amnishield.utils.DisplayTimeFormatter
import com.alhaq.amnishield.utils.SavedPreferencesLoader
import com.github.mikephil.charting.animation.Easing
import com.github.mikephil.charting.charts.LineChart
import com.github.mikephil.charting.components.XAxis
import com.github.mikephil.charting.data.Entry
import com.github.mikephil.charting.data.LineData
import com.github.mikephil.charting.data.LineDataSet
import com.github.mikephil.charting.formatter.ValueFormatter
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.time.Duration
import java.util.Locale
import java.util.UUID

/**
 * Displays per-app daily usage breakdown, hourly activity curve, launch limit controls,
 * and quick actions for creating or toggling block rules.
 */
class AppUsageBreakdown(private val stat: AllAppsUsageFragment.Stat) : Fragment() {

    private var viewBinding: FragmentAppUsageBreakdownBinding? = null
    private val binding get() = viewBinding!!

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        viewBinding = FragmentAppUsageBreakdownBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.btnBack.setOnClickListener {
            activity?.onBackPressedDispatcher?.onBackPressed()
        }

        bindAppMetadata()
        bindUsageMetrics()
        renderHourlySeries(binding.lineChart)
        bindActions()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        viewBinding = null
    }

    private fun bindAppMetadata() {
        val pm = requireContext().packageManager
        runCatching {
            val info = pm.getApplicationInfo(stat.packageName, 0)
            binding.appName.text = info.loadLabel(pm)
            binding.appIcon.setImageDrawable(info.loadIcon(pm))
        }
    }

    private fun bindUsageMetrics() {
        binding.screentime.text = DisplayTimeFormatter.formatDurationWords(stat.totalTime, false)
        binding.sessions.text = stat.sessions.size.toString()
        binding.recommendationBody.text = classifyUsageGuidance(
            totalMillis = stat.totalTime,
            sessionCount = stat.sessions.size
        )
    }

    private fun bindActions() {
        binding.appOpensCard.setOnClickListener { openLaunchLimitEditor() }
        binding.btnBlockThisApp.setOnClickListener { openBlockActionsSheet() }
        binding.btnConfigureSchedule.setOnClickListener { navigateToNewRuleEditor() }
        binding.btnManageSchedules.setOnClickListener { navigateToScheduleList() }
    }

    private fun classifyUsageGuidance(totalMillis: Long, sessionCount: Int): String {
        val totalMinutes = totalMillis / MILLIS_PER_MINUTE
        return when {
            totalMinutes >= 240L || sessionCount >= 35 ->
                "High uncontrolled usage detected. Consider enabling Always Block or a strict weekly block schedule."
            totalMinutes >= 120L || sessionCount >= 20 ->
                "Moderate risk usage pattern. A daily block window with limited cheat hours is recommended."
            totalMinutes >= 60L || sessionCount >= 12 ->
                "Usage is rising. Set soft time windows now to prevent escalation."
            else ->
                "Usage looks controlled. You can still pre-configure schedules for consistency."
        }
    }

    private fun renderHourlySeries(chart: LineChart) {
        val buckets = bucketHourlyMillis(stat.sessions)
        val points = ArrayList<Entry>(HOURS_PER_DAY)
        for (hour in 0 until HOURS_PER_DAY) {
            points.add(Entry(hour.toFloat(), buckets[hour] / MILLIS_PER_MINUTE_FLOAT))
        }

        val accentColor = MaterialColors.getColor(
            requireContext(),
            android.R.attr.colorPrimary,
            ContextCompat.getColor(requireContext(), R.color.text_color)
        )

        val series = LineDataSet(points, SERIES_LABEL).apply {
            color = accentColor
            valueTextColor = accentColor
            lineWidth = 3f
            setDrawCircles(false)
            setDrawValues(false)
            mode = LineDataSet.Mode.CUBIC_BEZIER
            cubicIntensity = 0.2f
        }

        chart.xAxis.apply {
            position = XAxis.XAxisPosition.BOTTOM
            granularity = 1f
            labelCount = 5
            labelRotationAngle = 45f
            setDrawGridLines(false)
            textColor = accentColor
            valueFormatter = HourLabelFormatter()
        }

        chart.axisLeft.apply {
            isEnabled = false
            axisMinimum = 0f
            setDrawGridLines(false)
            textColor = accentColor
            valueFormatter = MinuteLabelFormatter()
        }

        chart.apply {
            description.isEnabled = false
            legend.isEnabled = false
            axisRight.isEnabled = false
            setTouchEnabled(true)
            isDragEnabled = true
            setScaleEnabled(true)
            setPinchZoom(false)
            data = LineData(series)
            animateX(1000)
            animateY(800, Easing.EaseInCubic)
            invalidate()
        }
    }

    private fun bucketHourlyMillis(sessions: List<AllAppsUsageFragment.UsageSession>): LongArray {
        val totals = LongArray(HOURS_PER_DAY)
        for (session in sessions) {
            var cursor = session.startTime
            var remaining = session.durationMillis.coerceAtLeast(0L)
            while (remaining > 0L) {
                val boundary = cursor.withMinute(0).withSecond(0).withNano(0).plusHours(1)
                val spanToBoundary = Duration.between(cursor, boundary).toMillis().coerceAtLeast(1L)
                val slice = minOf(remaining, spanToBoundary)
                totals[cursor.hour] += slice
                cursor = cursor.plusNanos(slice * NANOS_PER_MILLI)
                remaining -= slice
            }
        }
        return totals
    }

    private fun openBlockActionsSheet() {
        val options = arrayOf(
            "Instant Quick-Block / Unblock",
            "Add to Existing Block Schedule",
            "Create New Schedule Rule for App"
        )
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Block options for ${resolveAppLabel()}")
            .setItems(options) { _, choice ->
                when (choice) {
                    0 -> toggleDirectBlock()
                    1 -> attachToExistingRuleGroup()
                    2 -> navigateToNewRuleEditor()
                }
            }
            .show()
    }

    private fun toggleDirectBlock() {
        val loader = SavedPreferencesLoader(requireContext())
        val blockedSet = loader.loadBlockedApps().toMutableSet()
        val label = resolveAppLabel()

        if (blockedSet.remove(stat.packageName)) {
            loader.saveBlockedApps(blockedSet)
            val remainingRules = loader.loadAppBlockerScheduleRules()
                .filterNot { it.packageName == stat.packageName }
                .toMutableList()
            loader.saveAppBlockerScheduleRules(remainingRules)
            loader.removeAppLaunchLimitRule(stat.packageName)
            notifyAppBlockerChanged()
            showToast("$label removed from blocked apps")
            return
        }

        blockedSet.add(stat.packageName)
        loader.saveBlockedApps(blockedSet)
        val groupKey = UUID.randomUUID().toString()
        loader.upsertAppBlockerScheduleRule(
            AppBlockScheduleRule(
                id = UUID.randomUUID().toString(),
                title = "Block Always \u2022 $label",
                packageName = stat.packageName,
                type = AppBlockScheduleRule.RuleType.BLOCK,
                recurrence = AppBlockScheduleRule.Recurrence.ALWAYS,
                startMinute = 0,
                endMinute = 0,
                selectedDays = emptySet(),
                createdAt = System.currentTimeMillis(),
                groupId = groupKey,
                groupTitle = "Quick Block \u2022 $label",
                isEnabled = true
            )
        )
        notifyAppBlockerChanged()
        showToast("$label added to blocked apps")
    }

    private fun attachToExistingRuleGroup() {
        val loader = SavedPreferencesLoader(requireContext())
        val appRules = loader.loadAppBlockerScheduleRules()
            .filterNot { it.packageName in RESERVED_RULE_TARGETS }

        if (appRules.isEmpty()) {
            showToast("No existing rules found. Create a new rule below.")
            navigateToNewRuleEditor()
            return
        }

        val grouped = appRules.groupBy { it.groupId ?: it.id }
        val entries = grouped.values.toList()
        val titles = Array(entries.size) { index ->
            val template = entries[index].firstOrNull()
            template?.groupTitle ?: template?.title ?: DEFAULT_RULE_LABEL
        }

        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Select schedule rule")
            .setItems(titles) { _, index ->
                val template = entries[index].firstOrNull() ?: return@setItems
                val copy = template.copy(
                    id = UUID.randomUUID().toString(),
                    packageName = stat.packageName
                )
                loader.upsertAppBlockerScheduleRule(copy)

                val blockedSet = loader.loadBlockedApps().toMutableSet()
                blockedSet.add(stat.packageName)
                loader.saveBlockedApps(blockedSet)

                notifyAppBlockerChanged()
                showToast("Added ${resolveAppLabel()} to ${titles[index]}")
            }
            .show()
    }

    private fun navigateToNewRuleEditor() {
        openBlocksManager(
            "action" to "create",
            "prefill_target" to "APP_BLOCKER",
            "prefill_app" to stat.packageName
        )
    }

    private fun navigateToScheduleList() {
        openBlocksManager("filter_type" to "App Blocker")
    }

    private fun openBlocksManager(vararg extras: Pair<String, String>) {
        val intent = Intent(requireContext(), FragmentActivity::class.java).apply {
            putExtra("fragment", BlocksManagerFragment.FRAGMENT_ID)
            for ((key, value) in extras) {
                putExtra(key, value)
            }
        }
        startActivity(intent)
    }

    private fun openLaunchLimitEditor() {
        runCatching {
            val editor = SetLaunchLimitDialog(
                packageName = stat.packageName,
                appName = resolveAppLabel(),
                onSave = { rule ->
                    val loader = SavedPreferencesLoader(requireContext())
                    if (rule != null) {
                        loader.addAppLaunchLimitRule(rule)
                        notifyAppBlockerChanged()
                        showToast("Launch limit set: ${rule.getDescription()}")
                    } else {
                        loader.removeAppLaunchLimitRule(stat.packageName)
                        notifyAppBlockerChanged()
                        showToast("Launch limit removed")
                    }
                }
            )
            editor.show(childFragmentManager, "set_launch_limit_${stat.packageName}")
        }.onFailure {
            showToast("Error opening launch limit dialog")
        }
    }

    private fun resolveAppLabel(): String {
        val pm = requireContext().packageManager
        return runCatching {
            pm.getApplicationInfo(stat.packageName, 0).loadLabel(pm).toString()
        }.getOrDefault(stat.packageName)
    }

    private fun notifyAppBlockerChanged() {
        val host = requireContext()
        val refresh = Intent(AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_APP_BLOCKER)
            .setPackage(host.packageName)
        host.sendBroadcast(refresh)
    }

    private fun showToast(message: String) {
        Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show()
    }

    private class HourLabelFormatter : ValueFormatter() {
        override fun getFormattedValue(value: Float): String {
            return String.format(Locale.US, "%02d:00", value.toInt())
        }
    }

    private class MinuteLabelFormatter : ValueFormatter() {
        override fun getFormattedValue(value: Float): String = "${value.toInt()} min"
    }

    companion object {
        private const val HOURS_PER_DAY = 24
        private const val MILLIS_PER_MINUTE = 60_000L
        private const val MILLIS_PER_MINUTE_FLOAT = 60_000f
        private const val NANOS_PER_MILLI = 1_000_000L
        private const val SERIES_LABEL = "Usage (minutes)"
        private const val DEFAULT_RULE_LABEL = "Schedule Rule"
        private val RESERVED_RULE_TARGETS = setOf(
            "keyword_blocker",
            "website_blocker",
            "reel_blocker",
            "FOCUS_MODE"
        )
    }
}
