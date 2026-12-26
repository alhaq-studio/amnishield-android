package com.alhaq.amnishield.ui.fragments

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.compose.ui.platform.ComposeView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.alhaq.amnishield.R
import com.alhaq.amnishield.data.blockers.AlwaysOnShieldsConfig
import com.alhaq.amnishield.data.blockers.AppBlockScheduleRule
import com.alhaq.amnishield.data.blockers.AppInterceptionLevel
import com.alhaq.amnishield.data.blockers.BlockRuleStatus
import com.alhaq.amnishield.data.blockers.BlockerType
import com.alhaq.amnishield.data.blockers.UnifiedBlockRule
import com.alhaq.amnishield.data.blockers.UniversalScheduleRule
import com.alhaq.amnishield.premium.PremiumManager
import com.alhaq.amnishield.security.AuthResolver
import com.alhaq.amnishield.security.AuthType
import com.alhaq.amnishield.services.AmniShieldAccessibilityService
import com.alhaq.amnishield.ui.screens.BlocksPrimaryTab
import com.alhaq.amnishield.ui.screens.CreateOrEditBlockScreen
import com.alhaq.amnishield.ui.screens.CustomRulesFilter
import com.alhaq.amnishield.ui.screens.SelectTargetsScreen
import com.alhaq.amnishield.ui.screens.UnifiedBlocksDashboardScreen
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.alhaq.amnishield.ui.theme.AmniShieldTheme
import com.alhaq.amnishield.ui.viewmodel.AmniShieldViewModel
import com.alhaq.amnishield.utils.SavedPreferencesLoader
import java.util.Calendar
import java.util.UUID

class BlocksManagerFragment : Fragment() {

    private lateinit var viewModel: AmniShieldViewModel
    private val savedPreferencesLoader by lazy { SavedPreferencesLoader(requireContext().applicationContext) }
    private val resumeRefreshTick = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        viewModel = ViewModelProvider(requireActivity())[AmniShieldViewModel::class.java]
    }

    override fun onDestroyView() {
        super.onDestroyView()
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        return ComposeView(requireContext()).apply {
            setContent {
                val action = remember { arguments?.getString("action") }
                val prefillTarget = remember { arguments?.getString("prefill_target") }
                val prefillType = remember { arguments?.getString("prefill_type") }
                val prefillApp = remember { arguments?.getString("prefill_app") }
                val prefillWebsite = remember { arguments?.getString("prefill_website") }
                val presetKeyword = remember { arguments?.getString("preset_keyword") }
                val filterType = remember { arguments?.getString("filter_type") }
                val initialTabArg = remember { arguments?.getString("initial_tab") }

                val initialPrimaryTab = remember(initialTabArg, filterType) {
                    val tabRaw = initialTabArg?.lowercase().orEmpty()
                    val filterRaw = filterType?.lowercase().orEmpty()
                    if (tabRaw.contains("always") || tabRaw.contains("shield") ||
                        filterRaw.contains("always") || filterRaw.contains("shield")
                    ) {
                        BlocksPrimaryTab.ALWAYS_ON_SHIELDS
                    } else {
                        BlocksPrimaryTab.CUSTOM_RULES
                    }
                }

                val initialCustomFilter = remember(filterType) {
                    val f = filterType?.lowercase().orEmpty()
                    when {
                        f.contains("limit") -> CustomRulesFilter.LIMITS
                        f.contains("schedule") || f.contains("app") || f.contains("focus") -> CustomRulesFilter.SCHEDULES
                        f.contains("archive") -> CustomRulesFilter.ARCHIVE
                        else -> CustomRulesFilter.ALL
                    }
                }

                val defaultScreen = remember(action) {
                    if (action == "create") "create_unified" else "manage"
                }

                val activeTheme = com.alhaq.amnishield.utils.ThemeUtils.resolveAppTheme(requireContext())
                viewModel.updateTheme(activeTheme)
                val state by viewModel.state.collectAsState()

                var currentScreen by remember(defaultScreen) { mutableStateOf(defaultScreen) }
                var editingRule by remember { mutableStateOf<com.alhaq.amnishield.ui.state.ScheduleRule?>(null) }
                var pendingPinProtectedAction by remember { mutableStateOf<(() -> Unit)?>(null) }

                var unifiedRules by remember {
                    mutableStateOf(savedPreferencesLoader.loadUnifiedBlockRules().toList())
                }
                var alwaysOnShieldsConfig by remember {
                    mutableStateOf(savedPreferencesLoader.loadAlwaysOnShieldsConfig())
                }
                var reelsScrolledToday by remember {
                    mutableIntStateOf(savedPreferencesLoader.getReelsScrolledToday())
                }
                var isPremiumUser by remember {
                    mutableStateOf(PremiumManager.getInstance(requireContext().applicationContext).isPremium())
                }
                var hasGlobalPin by remember {
                    mutableStateOf(AuthResolver.getInstance(requireContext().applicationContext).hasGlobalPin())
                }
                val initialPrefilledUnifiedRule = remember(action, prefillTarget, prefillApp, prefillWebsite, presetKeyword) {
                    if (action == "create") {
                        val preApps = when {
                            !prefillApp.isNullOrBlank() -> mapOf(prefillApp to AppInterceptionLevel.BLOCK_ENTIRE_APP)
                            prefillTarget == "REEL_BLOCKER" -> mapOf(
                                "com.instagram.android" to AppInterceptionLevel.BLOCK_SHORTFORM_ONLY,
                                "com.google.android.youtube" to AppInterceptionLevel.BLOCK_SHORTFORM_ONLY
                            )
                            else -> emptyMap()
                        }
                        val preDomains = if (!prefillWebsite.isNullOrBlank()) listOf(prefillWebsite.trim().lowercase()) else emptyList()
                        val preKeywords = if (!presetKeyword.isNullOrBlank() && prefillWebsite.isNullOrBlank()) {
                            listOf(presetKeyword.trim().lowercase())
                        } else {
                            emptyList()
                        }
                        val defaultName = when {
                            !prefillWebsite.isNullOrBlank() -> "Block ${prefillWebsite.trim()}"
                            !presetKeyword.isNullOrBlank() -> "Block ${presetKeyword.trim()}"
                            prefillTarget == "REEL_BLOCKER" -> "Short Videos Block"
                            else -> "Block"
                        }
                        UnifiedBlockRule(
                            name = defaultName,
                            status = BlockRuleStatus.ACTIVE,
                            appTargets = preApps,
                            blockedDomains = preDomains,
                            blockedKeywords = preKeywords
                        )
                    } else null
                }
                var editingUnifiedRule by remember { mutableStateOf<UnifiedBlockRule?>(initialPrefilledUnifiedRule) }
                var pickerApps by remember { mutableStateOf<Map<String, AppInterceptionLevel>>(emptyMap()) }
                var pickerDomains by remember { mutableStateOf<List<String>>(emptyList()) }
                var pickerKeywords by remember { mutableStateOf<List<String>>(emptyList()) }
                var pickerBlockNewlyInstalled by remember { mutableStateOf(false) }
                var pickerIncludeInBrowserShortform by remember { mutableStateOf(false) }

                val refreshUnifiedRulesState: () -> Unit = {
                    unifiedRules = savedPreferencesLoader.loadUnifiedBlockRules().toList()
                    alwaysOnShieldsConfig = savedPreferencesLoader.loadAlwaysOnShieldsConfig()
                    reelsScrolledToday = savedPreferencesLoader.getReelsScrolledToday()
                    isPremiumUser = PremiumManager.getInstance(requireContext().applicationContext).isPremium()
                    hasGlobalPin = AuthResolver.getInstance(requireContext().applicationContext).hasGlobalPin()
                }

                val checkPinAndProceedForRule: (UnifiedBlockRule?, () -> Unit) -> Unit = { targetRule, block ->
                    // Per-rule PIN challenges are already verified inside UnifiedBlocksDashboardScreen's gateIfEnforcing
                    if (targetRule?.authType == AuthType.RULE_PIN) {
                        block()
                    } else {
                        val pinEnabled = savedPreferencesLoader.isPinSecurityEnabled()
                        val pinCode = savedPreferencesLoader.getPinCode()
                        val needsPin = pinEnabled && pinCode.isNotEmpty() && !com.alhaq.amnishield.AmniShield.isBypassSessionActive()
                        if (needsPin) {
                            pendingPinProtectedAction = block
                        } else {
                            block()
                        }
                    }
                }

                val refreshTick by resumeRefreshTick
                LaunchedEffect(currentScreen, refreshTick) {
                    if (currentScreen == "manage") {
                        refreshUnifiedRulesState()
                    }
                }

                androidx.activity.compose.BackHandler(enabled = currentScreen != "manage") {
                    if (currentScreen == "select_targets") {
                        currentScreen = "create_unified"
                    } else {
                        editingRule = null
                        editingUnifiedRule = null
                        if (action == "create") {
                            safeOnBack()
                        } else {
                            currentScreen = "manage"
                        }
                    }
                }

                AmniShieldTheme(appTheme = activeTheme) {
                    if (pendingPinProtectedAction != null) {
                        val pinCode = remember { savedPreferencesLoader.getPinCode() }
                        com.alhaq.amnishield.ui.components.PinPromptDialog(
                            correctPin = pinCode,
                            title = getString(R.string.pin_verification_required_title),
                            subtitle = getString(R.string.pin_verification_required_desc),
                            allowForgotPin = true,
                            onDismiss = { pendingPinProtectedAction = null },
                            onPinSuccess = {
                                com.alhaq.amnishield.AmniShield.unlockBypassSession()
                                val actionToRun = pendingPinProtectedAction
                                pendingPinProtectedAction = null
                                actionToRun?.invoke()
                            },
                            onPinResetCompleted = {
                                com.alhaq.amnishield.AmniShield.unlockBypassSession()
                                val actionToRun = pendingPinProtectedAction
                                pendingPinProtectedAction = null
                                actionToRun?.invoke()
                            }
                        )
                    }

                    when (currentScreen) {
                        "manage" -> {
                            UnifiedBlocksDashboardScreen(
                                rules = unifiedRules,
                                alwaysOnShieldsConfig = alwaysOnShieldsConfig,
                                reelsScrolledToday = reelsScrolledToday,
                                isPremiumUser = isPremiumUser,
                                initialPrimaryTab = initialPrimaryTab,
                                initialCustomFilter = initialCustomFilter,
                                hasGlobalPinOverride = hasGlobalPin,
                                onUpdateAlwaysOnShieldsConfig = { updated ->
                                    savedPreferencesLoader.saveAlwaysOnShieldsConfig(updated)
                                    alwaysOnShieldsConfig = savedPreferencesLoader.loadAlwaysOnShieldsConfig()
                                    reelsScrolledToday = savedPreferencesLoader.getReelsScrolledToday()
                                    hasGlobalPin = AuthResolver.getInstance(requireContext().applicationContext).hasGlobalPin()
                                    sendRefreshRequest()
                                },
                                onNavigateToPremium = { openPremiumScreen() },
                                onCreateNewBlock = {
                                    editingUnifiedRule = null
                                    currentScreen = "create_unified"
                                },
                                onEditBlock = { rule ->
                                    editingUnifiedRule = rule
                                    currentScreen = "create_unified"
                                },
                                onActivateBlockNow = { rule ->
                                    savedPreferencesLoader.setUnifiedBlockRuleStatus(
                                        rule.id,
                                        BlockRuleStatus.ACTIVE
                                    )
                                    refreshUnifiedRulesState()
                                    sendRefreshRequest()
                                },
                                onDeactivateManualBlock = { rule ->
                                    savedPreferencesLoader.setUnifiedBlockRuleStatus(
                                        rule.id,
                                        BlockRuleStatus.INACTIVE_MANUAL
                                    )
                                    refreshUnifiedRulesState()
                                    sendRefreshRequest()
                                },
                                onPauseBlockForMinutes = { rule, mins ->
                                    savedPreferencesLoader.pauseUnifiedBlockRule(rule.id, mins)
                                    refreshUnifiedRulesState()
                                    sendRefreshRequest()
                                    Toast.makeText(
                                        requireContext(),
                                        "Paused \"${rule.name}\" for $mins min",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                },
                                onArchiveBlock = { rule ->
                                    savedPreferencesLoader.setUnifiedBlockRuleStatus(
                                        rule.id,
                                        BlockRuleStatus.ARCHIVED
                                    )
                                    refreshUnifiedRulesState()
                                    sendRefreshRequest()
                                },
                                onRestoreArchivedBlock = { rule ->
                                    savedPreferencesLoader.setUnifiedBlockRuleStatus(
                                        rule.id,
                                        BlockRuleStatus.ACTIVE
                                    )
                                    refreshUnifiedRulesState()
                                    sendRefreshRequest()
                                },
                                onDuplicateBlock = { rule ->
                                    val copyRule = rule.copy(
                                        id = UUID.randomUUID().toString(),
                                        name = "${rule.name} (Copy)",
                                        status = BlockRuleStatus.INACTIVE_MANUAL,
                                        pausedUntilElapsedRealtime = 0L,
                                        pausedUntilWallClockMillis = 0L,
                                        createdAt = System.currentTimeMillis()
                                    )
                                    savedPreferencesLoader.upsertUnifiedBlockRule(copyRule)
                                    refreshUnifiedRulesState()
                                    sendRefreshRequest()
                                },
                                onDeleteBlock = { rule ->
                                    savedPreferencesLoader.deleteUnifiedBlockRule(rule.id)
                                    refreshUnifiedRulesState()
                                    sendRefreshRequest()
                                }
                            )
                        }
                        "create_unified" -> {
                            CreateOrEditBlockScreen(
                                initialRule = editingUnifiedRule,
                                existingRulesForCopy = unifiedRules,
                                onDraftUpdated = { draft ->
                                    editingUnifiedRule = draft
                                },
                                onOpenTargetPicker = { apps, domains, keywords, blockNew, browserShortform, _ ->
                                    pickerApps = apps
                                    pickerDomains = domains
                                    pickerKeywords = keywords
                                    pickerBlockNewlyInstalled = blockNew
                                    pickerIncludeInBrowserShortform = browserShortform
                                    currentScreen = "select_targets"
                                },
                                onSave = { updatedRule ->
                                    savedPreferencesLoader.upsertUnifiedBlockRule(updatedRule)
                                    refreshUnifiedRulesState()
                                    sendRefreshRequest()
                                    editingUnifiedRule = null
                                    if (action == "create") {
                                        safeOnBack()
                                    } else {
                                        currentScreen = "manage"
                                    }
                                },
                                onClose = {
                                    editingUnifiedRule = null
                                    if (action == "create") {
                                        safeOnBack()
                                    } else {
                                        currentScreen = "manage"
                                    }
                                }
                            )
                        }
                        "select_targets" -> {
                            SelectTargetsScreen(
                                initialAppTargets = pickerApps,
                                initialBlockedDomains = pickerDomains,
                                initialBlockedKeywords = pickerKeywords,
                                initialBlockNewlyInstalled = pickerBlockNewlyInstalled,
                                initialIncludeInBrowserShortform = pickerIncludeInBrowserShortform,
                                onConfirm = { newApps, newDomains, newKeywords, newBlockNew, newBrowserShortform ->
                                    val base = editingUnifiedRule ?: UnifiedBlockRule(name = "")
                                    editingUnifiedRule = base.copy(
                                        appTargets = newApps,
                                        blockedDomains = newDomains,
                                        blockedKeywords = newKeywords,
                                        blockNewlyInstalledApps = newBlockNew,
                                        includeInBrowserShortform = newBrowserShortform
                                    )
                                    currentScreen = "create_unified"
                                },
                                onBack = {
                                    currentScreen = "create_unified"
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    private fun openPremiumScreen() {
        try {
            val intent = Intent(requireContext(), com.alhaq.amnishield.ui.activity.FragmentActivity::class.java).apply {
                putExtra("feature_type", "premium_features")
            }
            startActivity(intent)
        } catch (e: Throwable) {
            android.util.Log.e("BlocksManagerFragment", "Failed to open premium screen", e)
        }
    }

    private fun safeOnBack() {
        if (!parentFragmentManager.popBackStackImmediate()) {
            if (activity is com.alhaq.amnishield.ui.activity.FragmentActivity) {
                requireActivity().finish()
            }
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        try {
            loadSchedulesAndLimits()
        } catch (e: Throwable) {
            android.util.Log.e("BlocksManagerFragment", "Failed to load schedules in onViewCreated", e)
        }
    }

    override fun onResume() {
        super.onResume()
        resumeRefreshTick.intValue += 1
        try {
            loadSchedulesAndLimits()
        } catch (e: Throwable) {
            android.util.Log.e("BlocksManagerFragment", "Failed to load schedules in onResume", e)
        }
    }

    private fun loadSchedulesAndLimits() {
        val appSchedules = try {
            savedPreferencesLoader.loadAppBlockerScheduleRules()
        } catch (e: Throwable) {
            emptyList()
        }
        val launchLimits = try {
            savedPreferencesLoader.loadAppLaunchLimitRules()
        } catch (e: Throwable) {
            emptyList()
        }

        val rulesList = mutableListOf<com.alhaq.amnishield.ui.state.ScheduleRule>()

        try {
            val allGroupIds = appSchedules.mapNotNull { item ->
                val idStr = item.groupId ?: item.id
                idStr.takeIf { it.isNotBlank() }
            }.distinct()

            allGroupIds.forEach { groupId ->
                val associatedApps = appSchedules.filter { item ->
                    item.groupId == groupId || item.id == groupId
                }

                if (associatedApps.isNotEmpty()) {
                    val firstApp = associatedApps.first()

                    val name = firstApp.groupTitle ?: firstApp.title
                    val isEnabled = firstApp.isRuleEnabled

                    val blockerType = associatedApps.firstOrNull { it.blockerType != BlockerType.APP }?.blockerType
                        ?: if (associatedApps.any { it.packageName == "keyword_blocker" }) BlockerType.KEYWORD
                        else if (associatedApps.any { it.packageName == "website_blocker" }) BlockerType.WEBSITE
                        else if (associatedApps.any { it.packageName == "reel_blocker" }) BlockerType.REELS
                        else if (associatedApps.any { it.packageName.equals("FOCUS_MODE", ignoreCase = true) || it.packageName.equals("focus_mode", ignoreCase = true) }) BlockerType.FOCUS_MODE
                        else BlockerType.APP

                    val targetBlocker = when (blockerType) {
                        BlockerType.KEYWORD -> "Keyword Blocker"
                        BlockerType.WEBSITE -> "Website Blocker"
                        BlockerType.REELS -> "Reels Blocker"
                        BlockerType.FOCUS_MODE -> "Focus Mode"
                        BlockerType.APP -> "App Blocker"
                    }

                    val apps = when (blockerType) {
                        BlockerType.FOCUS_MODE -> {
                            val targets = associatedApps.flatMap { it.targets }.filter {
                                it != "FOCUS_MODE" && it != "focus_mode"
                            }.distinct()
                            if (targets.isNotEmpty()) targets else savedPreferencesLoader.getFocusModeSelectedApps().distinct()
                        }
                        else -> {
                            associatedApps.mapNotNull { it.packageName }.filter {
                                it != "keyword_blocker" && it != "website_blocker" && it != "reel_blocker" && it != "FOCUS_MODE" && it != "focus_mode"
                            }.distinct()
                        }
                    }

                    val appOrCategory = when (blockerType) {
                        BlockerType.KEYWORD -> {
                            val ruleKeywords = associatedApps.flatMap { it.targets.ifEmpty { it.targetKeywords } }.distinct()
                            val kwCount = if (ruleKeywords.isNotEmpty()) ruleKeywords.size else savedPreferencesLoader.loadBlockedKeywords().size
                            if (kwCount > 0) "$kwCount Keywords" else "Keywords Blocker"
                        }
                        BlockerType.WEBSITE -> {
                            val ruleWebsites = associatedApps.flatMap { it.targets.ifEmpty { it.targetWebsites } }.distinct()
                            val siteCount = if (ruleWebsites.isNotEmpty()) ruleWebsites.size else savedPreferencesLoader.loadBlockedWebsites().size
                            if (siteCount > 0) "$siteCount Websites" else "Website Blocker"
                        }
                        BlockerType.REELS -> "Reels Blocker"
                        BlockerType.FOCUS_MODE -> {
                            if (apps.size == 1) {
                                try {
                                    requireContext().packageManager.getApplicationLabel(
                                        requireContext().packageManager.getApplicationInfo(apps.first(), 0)
                                    ).toString()
                                } catch (_: Throwable) {
                                    apps.first()
                                }
                            } else if (apps.size > 1) {
                                "${apps.size} Focus Apps"
                            } else {
                                "Focus Mode Schedules"
                            }
                        }
                        else -> {
                            if (apps.size == 1) {
                                try {
                                    requireContext().packageManager.getApplicationLabel(
                                        requireContext().packageManager.getApplicationInfo(apps.first(), 0)
                                    ).toString()
                                } catch (_: Throwable) {
                                    apps.first()
                                }
                            } else if (apps.size > 1) {
                                "${apps.size} Apps"
                            } else {
                                "App Blocker"
                            }
                        }
                    }

                    // 1. Standard Schedule & Always Block
                    val blockRules = associatedApps.filter { (it.type == AppBlockScheduleRule.RuleType.BLOCK) && it.durationHours <= 0 }
                    val isAlwaysBlockEnabled = blockRules.any { it.recurrence == AppBlockScheduleRule.Recurrence.ALWAYS }
                    val isScheduleEnabled = blockRules.isNotEmpty() && !isAlwaysBlockEnabled
                    val firstBlock = blockRules.firstOrNull()

                    val startMin = (firstBlock?.startMinute ?: 540).coerceAtLeast(0)
                    val endMin = (firstBlock?.endMinute ?: 1020).coerceAtLeast(0)
                    val scheduleStartTime = String.format("%02d:%02d", startMin / 60, startMin % 60)
                    val scheduleEndTime = String.format("%02d:%02d", endMin / 60, endMin % 60)

                    val scheduleDays = if (firstBlock != null && firstBlock.selectedDays.isNotEmpty()) {
                        firstBlock.selectedDays.map { calendarIntToDay(it) }
                    } else {
                        listOf("Mon", "Tue", "Wed", "Thu", "Fri")
                    }

                    // 2. Cheat Window
                    val cheatRules = associatedApps.filter { it.type == AppBlockScheduleRule.RuleType.CHEAT }
                    val isCheatEnabled = cheatRules.isNotEmpty()
                    val firstCheat = cheatRules.firstOrNull()
                    val cheatStartMin = (firstCheat?.startMinute ?: 720).coerceAtLeast(0)
                    val cheatEndMin = (firstCheat?.endMinute ?: 780).coerceAtLeast(0)
                    val cheatStartTime = String.format("%02d:%02d", cheatStartMin / 60, cheatStartMin % 60)
                    val cheatEndTime = String.format("%02d:%02d", cheatEndMin / 60, cheatEndMin % 60)
                    val cheatDays = if (firstCheat != null && firstCheat.selectedDays.isNotEmpty()) {
                        firstCheat.selectedDays.map { calendarIntToDay(it) }
                    } else {
                        listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
                    }

                    // 3. Usage Limit
                    val usageRules = associatedApps.filter { (it.type == AppBlockScheduleRule.RuleType.BLOCK) && it.durationHours > 0 }
                    val isUsageLimitEnabled = usageRules.isNotEmpty()
                    val usageLimitHours = if (isUsageLimitEnabled) usageRules.first().durationHours else 0

                    // 4. Launch Limit
                    val associatedLaunchLimit = launchLimits.firstOrNull { apps.contains(it.packageName) }
                    val isLaunchLimitEnabled = associatedLaunchLimit != null
                    val launchLimitCount = associatedLaunchLimit?.maxLaunches ?: 0

                    val isFocusLengthEnabled = targetBlocker == "Focus Mode" && isUsageLimitEnabled
                    val focusProtectionMode = if (targetBlocker == "Focus Mode") {
                        associatedApps.firstOrNull()?.focusProtectionMode ?: savedPreferencesLoader.getFocusModeData().modeType
                    } else com.alhaq.amnishield.Constants.FOCUS_MODE_BLOCK_SELECTED

                    val restrictionTypeStr = when {
                        targetBlocker == "Focus Mode" && isFocusLengthEnabled -> "Focus Length (${usageLimitHours}h/day)"
                        targetBlocker == "Focus Mode" -> "Auto Focus Schedule"
                        isAlwaysBlockEnabled -> "Always Block (24/7)"
                        isScheduleEnabled -> "Block Schedule"
                        isUsageLimitEnabled -> "Usage Limit"
                        isLaunchLimitEnabled -> "Launch Limit"
                        isCheatEnabled -> "Cheat Window"
                        else -> "Block Schedule"
                    }

                    val periods = mutableListOf<com.alhaq.amnishield.ui.state.SchedulePeriod>()
                    associatedApps.forEach { item ->
                        val sMin = item.startMinute.coerceAtLeast(0)
                        val eMin = item.endMinute.coerceAtLeast(0)
                        val start = String.format("%02d:%02d", sMin / 60, sMin % 60)
                        val end = String.format("%02d:%02d", eMin / 60, eMin % 60)
                        val daysList = item.selectedDays.map { calendarIntToDay(it) }
                        periods.add(com.alhaq.amnishield.ui.state.SchedulePeriod(start, end, daysList))
                    }
                    val distinctPeriods = periods.distinctBy { Triple(it.startTime, it.endTime, it.days.sorted()) }

                    val primaryAppRule = associatedApps.firstOrNull()
                    val ruleAuthType = primaryAppRule?.authType ?: associatedLaunchLimit?.authType ?: com.alhaq.amnishield.security.AuthType.NONE
                    val rulePasswordHash = primaryAppRule?.rulePasswordHash ?: associatedLaunchLimit?.rulePasswordHash
                    val rulePasswordSalt = primaryAppRule?.rulePasswordSalt ?: associatedLaunchLimit?.rulePasswordSalt

                    rulesList.add(
                        com.alhaq.amnishield.ui.state.ScheduleRule(
                            id = groupId,
                            name = name,
                            appOrCategory = appOrCategory,
                            restrictionType = restrictionTypeStr,
                            startTime = scheduleStartTime,
                            endTime = scheduleEndTime,
                            days = scheduleDays,
                            limitValue = if (isFocusLengthEnabled) usageLimitHours else if (isUsageLimitEnabled) usageLimitHours else launchLimitCount,
                            isActive = isEnabled,
                            periods = distinctPeriods,
                            targetBlockerType = targetBlocker,
                            selectedApps = apps,
                            selectedBlockers = listOf(targetBlocker),
                            selectedKeywords = if (targetBlocker == "Keyword Blocker") {
                                val ruleKeywords = associatedApps.flatMap { it.targets.ifEmpty { it.targetKeywords } }.distinct()
                                if (ruleKeywords.isNotEmpty()) ruleKeywords else savedPreferencesLoader.loadBlockedKeywords().toList()
                            } else emptyList(),
                            selectedWebsites = if (targetBlocker == "Website Blocker") {
                                val ruleWebsites = associatedApps.flatMap { it.targets.ifEmpty { it.targetWebsites } }.distinct()
                                if (ruleWebsites.isNotEmpty()) ruleWebsites else savedPreferencesLoader.loadBlockedWebsites().toList()
                            } else emptyList(),
                            
                            isAlwaysBlockEnabled = isAlwaysBlockEnabled,
                            isScheduleEnabled = isScheduleEnabled,
                            isCheatEnabled = isCheatEnabled,
                            cheatStartTime = cheatStartTime,
                            cheatEndTime = cheatEndTime,
                            cheatDays = cheatDays,
                            isUsageLimitEnabled = isUsageLimitEnabled,
                            usageLimitHours = usageLimitHours,
                            isLaunchLimitEnabled = isLaunchLimitEnabled,
                            launchLimitCount = launchLimitCount,

                            focusProtectionMode = focusProtectionMode,
                            isFocusLengthEnabled = isFocusLengthEnabled,
                            focusLengthHours = usageLimitHours,

                            authType = ruleAuthType,
                            rulePasswordHash = rulePasswordHash,
                            rulePasswordSalt = rulePasswordSalt
                        )
                    )
                }
            }
        } catch (e: Throwable) {
            android.util.Log.e("BlocksManagerFragment", "Error processing schedule rules", e)
        }



        try {
            val groupAppPkgs = rulesList.flatMap { it.selectedApps }.toSet()
            launchLimits.filter { !groupAppPkgs.contains(it.packageName) }.forEach { limit ->
                if (limit.packageName.isBlank()) return@forEach
                val appName = try {
                    requireContext().packageManager.getApplicationLabel(
                        requireContext().packageManager.getApplicationInfo(limit.packageName, 0)
                    ).toString()
                } catch (_: Throwable) {
                    limit.packageName
                }
                rulesList.add(
                    com.alhaq.amnishield.ui.state.ScheduleRule(
                        id = "limit::${limit.packageName}",
                        name = "Limit: $appName",
                        appOrCategory = appName,
                        restrictionType = "Launch Limit",
                        startTime = "00:00",
                        endTime = "23:59",
                        days = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"),
                        limitValue = limit.maxLaunches,
                        isActive = limit.isEnabled,
                        targetBlockerType = "App Blocker",
                        selectedApps = listOf(limit.packageName),
                        selectedBlockers = listOf("App Blocker"),
                        
                        isLaunchLimitEnabled = true,
                        launchLimitCount = limit.maxLaunches,

                        authType = limit.authType,
                        rulePasswordHash = limit.rulePasswordHash,
                        rulePasswordSalt = limit.rulePasswordSalt
                    )
                )
            }
        } catch (e: Throwable) {
            android.util.Log.e("BlocksManagerFragment", "Error processing launch limits", e)
        }

        val isAdvanced = true
        val isPremium = try {
            com.alhaq.amnishield.premium.PremiumManager.getInstance(requireContext().applicationContext).isPremium()
        } catch (e: Throwable) {
            false
        }

        viewModel.loadState(
            viewModel.state.value.copy(
                scheduleRules = rulesList,
                isAdvancedMode = isAdvanced,
                isPremiumUser = isPremium
            )
        )
    }

    private fun sendRefreshRequest() {
        val context = context ?: return
        val appIntent = Intent(AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_APP_BLOCKER)
        context.sendBroadcast(appIntent.setPackage(context.packageName))

        val unifiedIntent = Intent(AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_UNIFIED_FEATURE_SCHEDULES)
        context.sendBroadcast(unifiedIntent.setPackage(context.packageName))

        val focusIntent = Intent(AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_FOCUS_MODE)
        context.sendBroadcast(focusIntent.setPackage(context.packageName))

        val reelIntent = Intent(AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_REEL_BLOCKER)
        context.sendBroadcast(reelIntent.setPackage(context.packageName))

        val keywordIntent = Intent(AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_BLOCKED_KEYWORD_LIST)
        context.sendBroadcast(keywordIntent.setPackage(context.packageName))

        val alwaysOnIntent = Intent(AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_ALWAYS_ON_SHIELDS)
        context.sendBroadcast(alwaysOnIntent.setPackage(context.packageName))

        val websiteIntent = Intent(AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_WEBSITE_BLOCKER)
        context.sendBroadcast(websiteIntent.setPackage(context.packageName))

        val viewIntent = Intent(AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_VIEW_BLOCKER)
        context.sendBroadcast(viewIntent.setPackage(context.packageName))
    }

    private fun calendarIntToDay(dayInt: Int): String {
        return when (dayInt) {
            Calendar.SUNDAY -> "Sun"
            Calendar.MONDAY -> "Mon"
            Calendar.TUESDAY -> "Tue"
            Calendar.WEDNESDAY -> "Wed"
            Calendar.THURSDAY -> "Thu"
            Calendar.FRIDAY -> "Fri"
            Calendar.SATURDAY -> "Sat"
            else -> "Mon"
        }
    }

    companion object {
        private const val FEATURE_RULE_PREFIX = "ufs::"
        private const val APP_GROUP_RULE_PREFIX = "app_group::"
        private const val FEATURE_GROUP_RULE_PREFIX = "feature_group::"
        const val FRAGMENT_ID = "blocks_manager_fragment"
    }
}
