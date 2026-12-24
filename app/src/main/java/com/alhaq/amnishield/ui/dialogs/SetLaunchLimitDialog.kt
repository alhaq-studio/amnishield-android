package com.alhaq.amnishield.ui.dialogs

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.SeekBar
import androidx.fragment.app.DialogFragment
import com.alhaq.amnishield.data.blockers.AppLaunchLimitRule
import com.alhaq.amnishield.databinding.DialogSetLaunchLimitBinding
import com.alhaq.amnishield.utils.SavedPreferencesLoader
import java.util.UUID

/**
 * Dialog fragment allowing configuration or removal of a per-app launch count limit.
 */
class SetLaunchLimitDialog(
    private val packageName: String,
    private val appName: String,
    private val onSave: (rule: AppLaunchLimitRule?) -> Unit
) : DialogFragment() {

    private var viewBinding: DialogSetLaunchLimitBinding? = null
    private val binding get() = viewBinding!!

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        viewBinding = DialogSetLaunchLimitBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val loader = SavedPreferencesLoader(requireContext())
        val existingRule = loader.getAppLaunchLimitRule(packageName)

        binding.dialogTitle.text = "Set Launch Limit: $appName"
        configureSlider(existingRule?.maxLaunches ?: DEFAULT_MAX_LAUNCHES)
        applyPeriodSelection(existingRule?.timePeriod ?: AppLaunchLimitRule.TimePeriod.DAILY)

        binding.btnCancel.setOnClickListener { dismiss() }
        binding.btnSave.setOnClickListener {
            onSave(buildRule(existingRule))
            dismiss()
        }

        binding.btnDelete.visibility = if (existingRule != null) View.VISIBLE else View.GONE
        binding.btnDelete.setOnClickListener {
            loader.removeAppLaunchLimitRule(packageName)
            onSave(null)
            dismiss()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        viewBinding = null
    }

    private fun configureSlider(initialValue: Int) {
        binding.maxLaunchesSlider.apply {
            min = MIN_LAUNCHES
            max = MAX_LAUNCHES
            progress = initialValue.coerceIn(MIN_LAUNCHES, MAX_LAUNCHES)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    binding.launchCountDisplay.text = formatLaunchLabel(progress)
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        }
        binding.launchCountDisplay.text = formatLaunchLabel(binding.maxLaunchesSlider.progress)
    }

    private fun applyPeriodSelection(period: AppLaunchLimitRule.TimePeriod) {
        val radioId = when (period) {
            AppLaunchLimitRule.TimePeriod.HOURLY -> binding.radioPeriodHourly.id
            AppLaunchLimitRule.TimePeriod.DAILY -> binding.radioPeriodDaily.id
            AppLaunchLimitRule.TimePeriod.WEEKLY -> binding.radioPeriodWeekly.id
        }
        binding.periodGroup.check(radioId)
    }

    private fun resolveSelectedPeriod(): AppLaunchLimitRule.TimePeriod {
        return when (binding.periodGroup.checkedRadioButtonId) {
            binding.radioPeriodHourly.id -> AppLaunchLimitRule.TimePeriod.HOURLY
            binding.radioPeriodWeekly.id -> AppLaunchLimitRule.TimePeriod.WEEKLY
            else -> AppLaunchLimitRule.TimePeriod.DAILY
        }
    }

    private fun buildRule(existingRule: AppLaunchLimitRule?): AppLaunchLimitRule {
        return AppLaunchLimitRule(
            id = existingRule?.id ?: UUID.randomUUID().toString(),
            packageName = packageName,
            maxLaunches = binding.maxLaunchesSlider.progress,
            timePeriod = resolveSelectedPeriod(),
            createdAt = existingRule?.createdAt ?: System.currentTimeMillis()
        )
    }

    private fun formatLaunchLabel(count: Int): String {
        return if (count == 1) "1 launch" else "$count launches"
    }

    companion object {
        private const val MIN_LAUNCHES = 1
        private const val MAX_LAUNCHES = 50
        private const val DEFAULT_MAX_LAUNCHES = 10
    }
}
