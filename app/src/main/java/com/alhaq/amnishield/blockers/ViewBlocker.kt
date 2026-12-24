package com.alhaq.amnishield.blockers

import android.view.accessibility.AccessibilityNodeInfo
import com.alhaq.amnishield.utils.AccessibilityUtils

/**
 * Compatibility facade kept for callers referencing [findElementById] and the
 * `view_blocker` warning namespace. Active short-form media blocking runs in [ReelBlocker].
 *
 * Node lifecycle invariant: never recycles the caller-supplied root node.
 */
class ViewBlocker : BaseBlocker() {

    @Suppress("UNUSED_PARAMETER")
    fun doesViewNeedToBeBlocked(
        node: AccessibilityNodeInfo,
        packageName: String,
    ): ViewBlockerResult? = null

    data class ViewBlockerResult(
        val isBlocked: Boolean = false,
        val requestHomePressInstead: Boolean = false,
        val isReelFoundInCooldownState: Boolean = false,
        val viewId: String = "",
    )

    companion object {
        fun findElementById(node: AccessibilityNodeInfo?, id: String?): AccessibilityNodeInfo? =
            AccessibilityUtils.findElementById(node, id)
    }
}
