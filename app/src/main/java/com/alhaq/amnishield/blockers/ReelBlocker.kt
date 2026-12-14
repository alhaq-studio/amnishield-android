/**
 * ============================================================================
 * AmniShield Blocker Pipeline - ReelBlocker
 * ============================================================================
 * Architecture: Interceptor Pattern (Chain of Responsibility)
 * Priority: Content Protection & Dopamine Defense
 * 
 * Description:
 * Evaluates shortform video feeds across YouTube Shorts, Instagram Reels,
 * Facebook Reels, and TikTok. Applies scroll-count limits or total blocking.
 * 
 * Execution Context:
 * Synchronous accessibility node evaluation within AmniShieldAccessibilityService.
 * 
 * Invariants & AI/Developer Guidance:
 * - Do NOT call rootNode.recycle() here (managed by AmniShieldAccessibilityService).
 * - Keep UI tree traversal lightweight and avoid allocations per frame.
 * ============================================================================
 */
package com.alhaq.amnishield.blockers

import android.view.accessibility.AccessibilityNodeInfo
import com.alhaq.amnishield.utils.ScheduleUtils
import com.alhaq.amnishield.utils.TimeTools
import com.alhaq.amnishield.utils.obtainCopyCompat
import com.alhaq.amnishield.utils.recycleCompat

class ReelBlocker : BaseBlocker() {

    companion object {
        const val MODE_BLOCK_ALL = 0
        const val MODE_BLOCK_AFTER_DAILY_COUNT = 1

        // Platform identifiers, used as viewId prefixes for cooldown keys / warning dialog.
        const val PLATFORM_YOUTUBE = "youtube"
        const val PLATFORM_INSTAGRAM = "instagram"
        const val PLATFORM_TIKTOK = "tiktok"

        val TIKTOK_PACKAGE_NAMES = hashSetOf(
            "com.ss.android.ugc.trill",
            "com.zhiliaoapp.musically",
            "com.ss.android.ugc.aweme",
            "com.zhiliao.musically.go"
        )

        val REEL_TARGET_PACKAGES = hashSetOf(
            "com.instagram.android",
            "com.myinsta.android",
            "com.instagram.lite",
            "com.google.android.youtube",
            "app.revanced.android.youtube",
            "app.morphe.android.youtube",
            "com.snapchat.android",
            "com.facebook.katana",
            "com.facebook.lite",
            "com.ss.android.ugc.trill",
            "com.zhiliaoapp.musically",
            "com.ss.android.ugc.aweme",
            "com.zhiliao.musically.go"
        )

        // Map of native (non-browser) reel surface view IDs to their platform.
        private val NATIVE_SURFACE_PLATFORM = linkedMapOf(
            "com.instagram.android:id/clips_viewer_view_pager" to PLATFORM_INSTAGRAM,
            "com.instagram.android:id/clips_video_container" to PLATFORM_INSTAGRAM,
            "com.instagram.android:id/clips_ufi_component" to PLATFORM_INSTAGRAM,
            "com.instagram.android:id/clips_captions_component" to PLATFORM_INSTAGRAM,
            "com.instagram.android:id/root_clips_layout" to PLATFORM_INSTAGRAM,
            "com.instagram.android:id/clips_item_container" to PLATFORM_INSTAGRAM,
            "com.myinsta.android:id/clips_viewer_view_pager" to PLATFORM_INSTAGRAM,
            "com.myinsta.android:id/clips_video_container" to PLATFORM_INSTAGRAM,
            "com.google.android.youtube:id/reel_recycler" to PLATFORM_YOUTUBE,
            "com.google.android.youtube:id/reel_player_page_container" to PLATFORM_YOUTUBE,
            "com.google.android.youtube:id/reel_player_page_content" to PLATFORM_YOUTUBE,
            "com.google.android.youtube:id/reel_view_pager" to PLATFORM_YOUTUBE,
            "com.google.android.youtube:id/reel_watch_fragment_root" to PLATFORM_YOUTUBE,
            "com.google.android.youtube:id/reel_watch_player" to PLATFORM_YOUTUBE,
            "com.google.android.youtube:id/shorts_container" to PLATFORM_YOUTUBE,
            "com.google.android.youtube:id/shorts_player" to PLATFORM_YOUTUBE,
            "app.revanced.android.youtube:id/reel_recycler" to PLATFORM_YOUTUBE,
            "app.revanced.android.youtube:id/reel_player_page_container" to PLATFORM_YOUTUBE,
            "app.revanced.android.youtube:id/shorts_container" to PLATFORM_YOUTUBE,
            "app.revanced.android.youtube:id/shorts_player" to PLATFORM_YOUTUBE,
            "app.morphe.android.youtube:id/reel_recycler" to PLATFORM_YOUTUBE,
            "app.morphe.android.youtube:id/shorts_container" to PLATFORM_YOUTUBE,
            "app.morphe.android.youtube:id/shorts_player" to PLATFORM_YOUTUBE,
            "desc:Tap to show video controls" to PLATFORM_INSTAGRAM,
            "desc:Shorts" to PLATFORM_YOUTUBE,
            "desc:Dislike this video" to PLATFORM_YOUTUBE
        )

        // Backwards-compat alias kept for older code paths.
        @JvmStatic
        val REEL_VIEW_ID_LIST: List<String> = NATIVE_SURFACE_PLATFORM.keys.toList()

        // Browsers whose URL bar we inspect for short-form video URLs.
        // (id_resource_name -> candidate displayed URL/text views in the toolbar)
        private val BROWSER_URL_BAR_IDS = mapOf(
            "com.android.chrome" to listOf("url_bar", "title_url"),
            "com.chrome.beta" to listOf("url_bar", "title_url"),
            "com.chrome.dev" to listOf("url_bar", "title_url"),
            "com.chrome.canary" to listOf("url_bar", "title_url"),
            "com.google.android.apps.chrome" to listOf("url_bar", "title_url"),
            "com.brave.browser" to listOf("url_bar"),
            "com.microsoft.emmx" to listOf("url_bar"),
            "com.sec.android.app.sbrowser" to listOf(
                "location_bar_edit_text",
                "url_bar",
                "url_text",
                "location_bar_text",
                "toolbar_url_bar",
                "url_edit_text"
            ),
            "com.sec.android.app.sbrowser.beta" to listOf(
                "location_bar_edit_text",
                "url_bar",
                "url_text",
                "location_bar_text",
                "toolbar_url_bar",
                "url_edit_text"
            ),
            "org.mozilla.firefox" to listOf("mozac_browser_toolbar_url_view"),
            "org.mozilla.focus" to listOf("mozac_browser_toolbar_url_view"),
            "com.opera.browser" to listOf("url_field"),
            "com.opera.mini.native" to listOf("url_field"),
            "com.duckduckgo.mobile.android" to listOf("omnibarTextInput"),
            "com.vivaldi.browser" to listOf("url_bar"),
            "com.kiwibrowser.browser" to listOf("url_bar")
        )

        // URL fragments that identify short-form video surfaces, mapped to platform.
        // Order matters - first match wins.
        private val BROWSER_URL_PATTERNS: List<Pair<Regex, String>> = listOf(
            Regex("""youtube\.com/shorts/""", RegexOption.IGNORE_CASE) to PLATFORM_YOUTUBE,
            Regex("""youtu\.be/shorts/""", RegexOption.IGNORE_CASE) to PLATFORM_YOUTUBE,
            Regex("""m\.youtube\.com/shorts/""", RegexOption.IGNORE_CASE) to PLATFORM_YOUTUBE,
            Regex("""instagram\.com/reels?(/|$|\?)""", RegexOption.IGNORE_CASE) to PLATFORM_INSTAGRAM,
            Regex("""instagram\.com/[^/?#]+/reel/""", RegexOption.IGNORE_CASE) to PLATFORM_INSTAGRAM,
            Regex("""tiktok\.com""", RegexOption.IGNORE_CASE) to PLATFORM_TIKTOK
        )

        fun isBrowserPackage(packageName: String): Boolean =
            BROWSER_URL_BAR_IDS.containsKey(packageName)
    }

    var isEnabled = false
    var isIGInboxReelAllowed = false
    var isFirstReelInFeedAllowed = false
    var modeType = MODE_BLOCK_ALL
    var dailyReelLimit = 200
    var reelsScrolledToday = 0

    // Per-platform toggles (default false for opt-in model).
    var isYoutubeEnabled = false
    var isInstagramEnabled = false
    var isTiktokEnabled = false

    // Browser shorts detection (off by default to avoid surprising existing users).
    var isBrowserShortsEnabled = false

    private var allowanceDate = TimeTools.getCurrentDate()
    private val firstReelAllowanceConsumed = hashSetOf<String>()

    private fun isPlatformEnabled(platform: String): Boolean = when (platform) {
        PLATFORM_YOUTUBE -> isYoutubeEnabled
        PLATFORM_INSTAGRAM -> isInstagramEnabled
        PLATFORM_TIKTOK -> isTiktokEnabled
        else -> true
    }

    fun doesReelNeedToBeBlocked(
        rootNode: AccessibilityNodeInfo,
        packageName: String
    ): ReelBlockerResult? {
        if (!isEnabled) {
            return null
        }

        if (!isYoutubeEnabled && !isInstagramEnabled && !isTiktokEnabled && !isBrowserShortsEnabled) {
            return null
        }

        if (!REEL_TARGET_PACKAGES.contains(packageName) && !isBrowserPackage(packageName)) {
            return null
        }

        clearAllowanceIfNeeded()

        if (TIKTOK_PACKAGE_NAMES.contains(packageName)) {
            if (!isTiktokEnabled) return null
            if (isBlockingDeferredByCountMode()) {
                return null
            }

            if (shouldAllowFirstReel(packageName)) {
                return null
            }

            if (isCooldownActive(packageName)) {
                return ReelBlockerResult(
                    isBlocked = false,
                    isReelFoundInCooldownState = true,
                    viewId = packageName,
                    requestHomePressInstead = true
                )
            }
            return ReelBlockerResult(
                isBlocked = true,
                viewId = packageName,
                requestHomePressInstead = true
            )
        }

        if (isIGInboxReelAllowed && isViewOpened(rootNode, "com.instagram.android:id/reply_bar_container")) {
            return null
        }

        if (isInstagramHomeTabSelected(rootNode, packageName)) {
            return null
        }

        for ((viewId, platform) in NATIVE_SURFACE_PLATFORM) {
            if (!isPlatformEnabled(platform)) continue
            if (isViewOpened(rootNode, viewId)) {
                if (isBlockingDeferredByCountMode()) {
                    return null
                }

                if (shouldAllowFirstReel(packageName)) {
                    return null
                }

                if (isCooldownActive(viewId)) {
                    return ReelBlockerResult(
                        isBlocked = false,
                        isReelFoundInCooldownState = true,
                        viewId = viewId
                    )
                }
                return ReelBlockerResult(isBlocked = true, viewId = viewId)
            }
        }

        // Browser short-form URL detection (Chrome, Firefox, etc.).
        if (isBrowserShortsEnabled) {
            val browserSurface = detectBrowserShortsSurface(rootNode, packageName)
            if (browserSurface != null) {
                val (cooldownKey, platform) = browserSurface
                if (!isPlatformEnabled(platform)) return null
                if (isBlockingDeferredByCountMode()) return null
                if (shouldAllowFirstReel(cooldownKey)) return null

                if (isCooldownActive(cooldownKey)) {
                    return ReelBlockerResult(
                        isBlocked = false,
                        isReelFoundInCooldownState = true,
                        viewId = cooldownKey
                    )
                }
                return ReelBlockerResult(isBlocked = true, viewId = cooldownKey)
            }
        }

        return null
    }

    fun detectReelSurfaceId(rootNode: AccessibilityNodeInfo, packageName: String): String? {
        if (!isEnabled) {
            return null
        }

        if (TIKTOK_PACKAGE_NAMES.contains(packageName)) {
            return if (isTiktokEnabled) packageName else null
        }

        if (isIGInboxReelAllowed && isViewOpened(rootNode, "com.instagram.android:id/reply_bar_container")) {
            return null
        }

        if (isInstagramHomeTabSelected(rootNode, packageName)) {
            return null
        }

        for ((viewId, platform) in NATIVE_SURFACE_PLATFORM) {
            if (!isPlatformEnabled(platform)) continue
            if (isViewOpened(rootNode, viewId)) {
                return viewId
            }
        }

        if (isBrowserShortsEnabled) {
            val browserSurface = detectBrowserShortsSurface(rootNode, packageName)
            if (browserSurface != null && isPlatformEnabled(browserSurface.second)) {
                return browserSurface.first
            }
        }

        return null
    }

    /**
     * Detects whether the active browser tab is currently displaying a short-form video URL.
     * Returns Pair(cooldownKey, platform) when matched, or null otherwise.
     */
    private fun detectBrowserShortsSurface(
        rootNode: AccessibilityNodeInfo,
        packageName: String
    ): Pair<String, String>? {
        val urlBarIds = BROWSER_URL_BAR_IDS[packageName] ?: return null
        var urlText: String? = null
        for (urlBarId in urlBarIds) {
            val candidate = readNodeText(rootNode, "$packageName:id/$urlBarId")
            if (!candidate.isNullOrBlank()) {
                urlText = candidate
                break
            }
        }
        val resolvedUrl = urlText ?: return null

        for ((regex, platform) in BROWSER_URL_PATTERNS) {
            if (regex.containsMatchIn(resolvedUrl)) {
                return "browser:$packageName:$platform" to platform
            }
        }
        return null
    }

    private fun readNodeText(rootNode: AccessibilityNodeInfo, viewId: String): String? {
        val node = ViewBlocker.findElementById(rootNode, viewId) ?: return null
        return try {
            val text = node.text?.toString().orEmpty()
            if (text.isNotBlank()) return text
            val description = node.contentDescription?.toString().orEmpty()
            description.ifBlank { null }
        } finally {
            node.recycleCompat()
        }
    }

    private fun isCooldownActive(viewId: String): Boolean {
        return isUnderCooldown(viewId)
    }

    private fun isInstagramHomeTabSelected(rootNode: AccessibilityNodeInfo, packageName: String): Boolean {
        if (packageName != "com.instagram.android" &&
            packageName != "com.myinsta.android" &&
            packageName != "com.instagram.lite"
        ) {
            return false
        }
        val homeTabIds = listOf(
            "$packageName:id/feed_tab",
            "$packageName:id/tab_home",
            "$packageName:id/tab_bar_home",
            "$packageName:id/ig_nav_tab_home"
        )
        for (tabId in homeTabIds) {
            val matches = try {
                rootNode.findAccessibilityNodeInfosByViewId(tabId)
            } catch (_: Exception) {
                null
            } ?: continue
            var foundSelected = false
            try {
                for (node in matches) {
                    if (isNodeVisibleOnScreen(node) && node.isSelected) {
                        foundSelected = true
                        break
                    }
                }
            } finally {
                for (node in matches) {
                    try {
                        @Suppress("DEPRECATION")
                        node.recycle()
                    } catch (_: Exception) {}
                }
            }
            if (foundSelected) return true
        }
        return false
    }

    private fun isNodeVisibleOnScreen(node: AccessibilityNodeInfo): Boolean {
        if (!node.isVisibleToUser) return false
        val rect = android.graphics.Rect()
        node.getBoundsInScreen(rect)
        return rect.width() > 0 && rect.height() > 0
    }

    private fun isViewOpened(rootNode: AccessibilityNodeInfo, viewId: String): Boolean {
        if (viewId.startsWith("desc:")) {
            val desc = viewId.substring(5)
            val node = findElementByDescription(rootNode, desc) ?: return false
            return try {
                isNodeVisibleOnScreen(node)
            } finally {
                try {
                    @Suppress("DEPRECATION")
                    node.recycle()
                } catch (_: Exception) {}
            }
        }
        val matches = try {
            rootNode.findAccessibilityNodeInfosByViewId(viewId)
        } catch (_: Exception) {
            null
        } ?: return false
        return try {
            matches.any { isNodeVisibleOnScreen(it) }
        } finally {
            for (node in matches) {
                try {
                    @Suppress("DEPRECATION")
                    node.recycle()
                } catch (_: Exception) {}
            }
        }
    }

    private fun findElementByDescription(node: AccessibilityNodeInfo?, desc: String): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.contentDescription?.toString() == desc) {
            return node.obtainCopyCompat()
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = try {
                findElementByDescription(child, desc)
            } finally {
                child.recycleCompat()
            }
            if (found != null) return found
        }
        return null
    }

    private fun isBlockingDeferredByCountMode(): Boolean {
        if (modeType != MODE_BLOCK_AFTER_DAILY_COUNT) return false
        if (dailyReelLimit <= 0) return false
        return reelsScrolledToday < dailyReelLimit
    }

    private fun shouldAllowFirstReel(packageName: String): Boolean {
        if (!isFirstReelInFeedAllowed) return false
        if (firstReelAllowanceConsumed.contains(packageName)) return false
        firstReelAllowanceConsumed.add(packageName)
        return true
    }

    private fun clearAllowanceIfNeeded() {
        val today = TimeTools.getCurrentDate()
        if (allowanceDate != today) {
            allowanceDate = today
            firstReelAllowanceConsumed.clear()
        }
    }



    /**
     * How the service should respond when a reel surface is detected.
     *
     * - [HARD_BLOCK]        Show the AmniShield warning overlay (existing behaviour).
     * - [ANDROID_HOME]      Fire GLOBAL_ACTION_HOME — exit to the Android launcher.
     * - [HOME_FEED_REDIRECT] Stay inside the app and navigate to the platform's home/news-feed tab.
     *                        Falls back to GLOBAL_ACTION_BACK when the home tab cannot be located.
     * - [MINDFUL_PAUSE]     AmniSpace 5-second guided breathing pause & intentional reflection before exit.
     */
    enum class BlockResponseMode(val value: Int) {
        HARD_BLOCK(0),
        ANDROID_HOME(1),
        HOME_FEED_REDIRECT(2),
        MINDFUL_PAUSE(3);

        companion object {
            fun fromInt(value: Int): BlockResponseMode =
                entries.firstOrNull { it.value == value } ?: HOME_FEED_REDIRECT
        }
    }

    data class ReelBlockerResult(
        val isBlocked: Boolean = false,
        /** Legacy field kept for backwards compatibility. True when ANDROID_HOME mode is active. */
        val requestHomePressInstead: Boolean = false,
        val isReelFoundInCooldownState: Boolean = false,
        val viewId: String = "",
        val blockResponseMode: BlockResponseMode = BlockResponseMode.HOME_FEED_REDIRECT
    )
}

