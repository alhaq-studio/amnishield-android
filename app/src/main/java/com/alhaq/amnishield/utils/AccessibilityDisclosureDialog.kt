package com.alhaq.amnishield.utils

import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.alhaq.amnishield.R
import com.alhaq.amnishield.data.datastore.AmniShieldDataStore
import com.alhaq.amnishield.databinding.DialogAccessibilityDisclosureBinding
import com.alhaq.amnishield.services.AmniShieldAccessibilityService
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Google Play Policy Compliant Prominent Disclosure Dialog for AccessibilityService API
 * and other sensitive permissions.
 *
 * Play Store Requirements strictly enforced:
 * 1. Standalone and preemptive: Shown immediately before redirecting to Settings.ACTION_ACCESSIBILITY_SETTINGS.
 * 2. Non-dismissible without explicit choice: Prevents dismissal via outside tap or back press.
 * 3. Guaranteed scrollability & zero clipping up to 200% font scale / zoomed displays / landscape:
 *    Pinned header + Scrollable body (`weight(1f, fill = false)`) + Sticky action footer.
 * 4. Explicit affirmative & negative consent ("Agree & Enable" / "Decline").
 * 5. Mandatory 4 disclosure points:
 *    - Explicitly names the AccessibilityService API ("Accessibility Service").
 *    - Identifies exact core features requiring it (App/URL blocker, Keyword filter, Reels/Shorts redirection).
 *    - States exact data accessed (window state change events, foreground package names, on-screen text/URLs).
 *    - States how data is handled (processed 100% locally on-device in real time; never stored, logged, or shared).
 */
object AccessibilityDisclosureDialog {

    /**
     * Show the prominent disclosure dialog with explicit Agree & Enable and Decline options.
     * Non-dismissible on outside tap or back press, with a scrollable body and sticky action buttons.
     */
    fun show(
        context: Context,
        onAgree: () -> Unit,
        onDecline: () -> Unit = {}
    ): AlertDialog? {
        if (context is Activity && (context.isFinishing || context.isDestroyed)) {
            return null
        }

        val inflater = LayoutInflater.from(context)
        val binding = DialogAccessibilityDisclosureBinding.inflate(inflater)

        val dialog = MaterialAlertDialogBuilder(context)
            .setView(binding.root)
            .setCancelable(false)
            .create()

        dialog.setCanceledOnTouchOutside(false)

        // Positive Button: "Agree & Enable" (Only action that proceeds to Settings)
        binding.btnAgree.setOnClickListener {
            persistConsentDecision(context, accepted = true)
            dialog.dismiss()
            onAgree()
        }

        // Negative Button: "Decline" (Dismisses dialog and stays in-app)
        binding.btnDecline.setOnClickListener {
            persistConsentDecision(context, accepted = false)
            dialog.dismiss()
            onDecline()
        }

        dialog.show()
        return dialog
    }

    /**
     * Helper to check if the accessibility service is enabled, and if not, show the prominent disclosure
     * dialog before navigating the user to Android's accessibility settings.
     */
    fun showAndRequestPermission(
        activity: Activity,
        serviceClass: Class<out AccessibilityService> = AmniShieldAccessibilityService::class.java,
        onAlreadyEnabled: () -> Unit = {},
        onDecline: () -> Unit = {}
    ) {
        if (AccessibilityUtils.isAccessibilityServiceEnabled(activity, serviceClass)) {
            onAlreadyEnabled()
            return
        }

        show(
            context = activity,
            onAgree = {
                openAccessibilitySettings(activity, serviceClass)
            },
            onDecline = onDecline
        )
    }

    /**
     * Open Android Accessibility Settings with target component highlighting where supported.
     */
    fun openAccessibilitySettings(
        context: Context,
        serviceClass: Class<out AccessibilityService> = AmniShieldAccessibilityService::class.java
    ) {
        Toast.makeText(
            context,
            context.getString(R.string.find_amnishield_and_press_enable),
            Toast.LENGTH_LONG
        ).show()

        try {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                val componentName = ComponentName(context, serviceClass)
                putExtra(":settings:fragment_args_key", componentName.flattenToString())
                val bundle = Bundle().apply {
                    putString(":settings:fragment_args_key", componentName.flattenToString())
                }
                putExtra(":settings:show_fragment_args", bundle)
                if (context !is Activity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            try {
                context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                    if (context !is Activity) {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                })
            } catch (fallbackError: Exception) {
                val appSettingsIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = android.net.Uri.parse("package:${context.packageName}")
                    if (context !is Activity) {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                }
                context.startActivity(appSettingsIntent)
            }
        }
    }

    internal fun persistConsentDecision(context: Context, accepted: Boolean) {
        val appContext = context.applicationContext
        runCatching {
            SavedPreferencesLoader(appContext).setAccessibilityDisclosureAccepted(accepted)
        }
        runCatching {
            val dataStore = AmniShieldDataStore.getInstance(appContext)
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                runCatching { dataStore.setAccessibilityDisclosureAccepted(accepted) }
            }
        }
    }
}

/**
 * Jetpack Compose Google Play Compliant Prominent Disclosure Dialog for the AccessibilityService API.
 * Uses a 3-zone layout (Pinned Header + Scrollable Body + Sticky Action Buttons) and prevents
 * outside tap or back press dismissal so it never clips even at 200% font scaling.
 */
@Composable
fun AccessibilityDisclosureComposableDialog(
    onAgree: () -> Unit,
    onDecline: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    ProminentPermissionDisclosureDialog(
        icon = Icons.Outlined.Shield,
        title = stringResource(id = R.string.accessibility_disclosure_title),
        introText = stringResource(id = R.string.accessibility_disclosure_intro),
        sectionTitle = stringResource(id = R.string.accessibility_disclosure_usage_title),
        bulletPoints = listOf(
            stringResource(id = R.string.accessibility_disclosure_point_apps).removePrefix("• ").trim(),
            stringResource(id = R.string.accessibility_disclosure_point_keywords).removePrefix("• ").trim(),
            stringResource(id = R.string.accessibility_disclosure_point_gestures).removePrefix("• ").trim()
        ),
        privacyGuaranteeText = stringResource(id = R.string.accessibility_disclosure_privacy_desc),
        confirmButtonText = stringResource(id = R.string.accessibility_disclosure_agree),
        declineButtonText = stringResource(id = R.string.accessibility_disclosure_decline),
        isNonDismissible = true,
        onConfirm = {
            AccessibilityDisclosureDialog.persistConsentDecision(context, accepted = true)
            onAgree()
        },
        onDecline = {
            AccessibilityDisclosureDialog.persistConsentDecision(context, accepted = false)
            onDecline()
        }
    )
}

/**
 * Unified, zoom-resilient 3-zone Prominent Permission Disclosure Dialog used across all permission requests
 * (Accessibility Service, Display Over Other Apps, App Usage Access, Unrestricted Background).
 */
@Composable
fun ProminentPermissionDisclosureDialog(
    icon: ImageVector,
    title: String,
    introText: String,
    sectionTitle: String = "How AmniShield uses this permission:",
    bulletPoints: List<String>,
    privacyGuaranteeText: String,
    confirmButtonText: String = "Agree & Enable",
    declineButtonText: String = "Decline",
    isNonDismissible: Boolean = true,
    onConfirm: () -> Unit,
    onDecline: () -> Unit
) {
    Dialog(
        onDismissRequest = {
            if (!isNonDismissible) {
                onDecline()
            }
        },
        properties = DialogProperties(
            dismissOnBackPress = !isNonDismissible,
            dismissOnClickOutside = !isNonDismissible,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Surface(
            modifier = Modifier
                .safeDrawingPadding()
                .fillMaxWidth(0.92f)
                .widthIn(max = 480.dp)
                .heightIn(max = 680.dp)
                .padding(vertical = 16.dp)
                .testTag("prominent_disclosure_dialog"),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // 1. Pinned Header (M3 AlertDialog style: icon -> title -> intro)
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.secondaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = introText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 20.sp
                    )
                }

                // 2. Scrollable Body (weight(1f, fill = false) guarantees sticky footer never clips at 200% zoom)
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Core Features & Data Accessed Card (Tonal Surface Container)
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = sectionTitle,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            bulletPoints.forEach { point ->
                                Row(
                                    verticalAlignment = Alignment.Top,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.CheckCircle,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier
                                            .padding(top = 2.dp)
                                            .size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        text = point,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        lineHeight = 18.sp,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }

                    // Mandatory Privacy & Data Handling Card
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier
                                    .padding(top = 2.dp)
                                    .size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = privacyGuaranteeText,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                lineHeight = 18.sp,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                // 3. Sticky Action Buttons Footer (Right-aligned M3 pills; FlowRow prevents clipping at 200% font scale)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TextButton(
                        onClick = onDecline,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("disclosure_decline_button"),
                        shape = CircleShape
                    ) {
                        Text(
                            text = declineButtonText,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center
                        )
                    }

                    Button(
                        onClick = onConfirm,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("disclosure_agree_button"),
                        shape = CircleShape
                    ) {
                        Text(
                            text = confirmButtonText,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}
