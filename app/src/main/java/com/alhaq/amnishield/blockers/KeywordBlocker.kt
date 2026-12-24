package com.alhaq.amnishield.blockers

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.res.Resources
import android.graphics.Path
import android.os.Build
import android.os.Bundle
import android.util.LruCache
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.alhaq.amnishield.utils.obtainCopyCompat
import com.alhaq.amnishield.utils.recycleCompat
import java.util.ArrayDeque
import java.util.Locale

/**
 * Scans accessibility text, search fields, and supported browser address bars for
 * user-configured blocked keywords. Strictly respects node ownership: callers retain
 * ownership of `rootNode`; all obtained/child nodes are recycled in `finally` blocks.
 */
class KeywordBlocker(val service: AccessibilityService) : BaseBlocker() {

    data class BrowserUrlBarInfo(
        val displayUrlBarId: String,
        val editUrlBarId: String? = null,
        val browserSugggestionBoxId: String,
        val suggestionBoxIndexOfGoBtn: Int = 0,
        val isSuggestionEqualToGo: Boolean = false,
    )

    data class KeywordBlockerResult(
        val isHomePressRequested: Boolean = false,
        val resultDetectWord: String? = null,
    )

    lateinit var blockedKeyword: HashSet<String>

    var redirectUrl: String = DEFAULT_REDIRECT_URL
    var wholeWordOnly: Boolean = true
    var isSearchAllTextFields: Boolean = false
    var isUnsupportedBrowserBlockingOn: Boolean = false
    var ignoredPackages: Set<String> = emptySet()

    private val browserGuard = UnsupportedBrowserGuard(service)
    private val verdictCache = LruCache<String, String>(CACHE_CAPACITY)
    private val nonAlnumRegex = Regex("[^a-zA-Z0-9]+")
    private val urlShapeRegex = Regex("([\\w-]+\\.)+[\\w-]+(/[^?#]*)?\\??([^#]*)?")

    override fun applyCooldown(key: String, expireTimestampMs: Long) {
        super.applyCooldown(normalizeToken(key), expireTimestampMs)
        resetDetectionCache()
    }

    override fun isUnderCooldown(key: String): Boolean =
        super.isUnderCooldown(normalizeToken(key))

    fun resetDetectionCache() {
        verdictCache.evictAll()
    }

    fun checkIfUserGettingFreaky(
        rootNode: AccessibilityNodeInfo?,
        event: AccessibilityEvent,
    ): KeywordBlockerResult {
        rootNode ?: return KeywordBlockerResult()
        if (blockedKeyword.isEmpty()) return KeywordBlockerResult()

        val eventPkg = event.packageName?.toString()
        val windowPkg = rootNode.packageName?.toString()
        if (isSelfPackage(eventPkg) || isSelfPackage(windowPkg)) {
            return KeywordBlockerResult()
        }

        val targetPkg = windowPkg?.takeIf { it.isNotBlank() } ?: eventPkg
        if (!targetPkg.isNullOrEmpty() && targetPkg in ignoredPackages) {
            return KeywordBlockerResult()
        }

        browserGuard.isEnabled = isUnsupportedBrowserBlockingOn
        if (isUnsupportedBrowserBlockingOn && browserGuard.shouldBlockEvent(event)) {
            return KeywordBlockerResult(
                isHomePressRequested = true,
                resultDetectWord = UNSUPPORTED_BROWSER_MARKER,
            )
        }

        var matchedKeyword = scanHierarchyForKeyword(rootNode, targetPkg)
            ?: scanEventText(event)

        val browserSpec = targetPkg?.let(URL_BAR_ID_LIST::get)
            ?: return matchedKeyword?.let { KeywordBlockerResult(resultDetectWord = it) } ?: KeywordBlockerResult()

        return handleBrowserMatch(rootNode, targetPkg, browserSpec, matchedKeyword)
    }

    fun performSmallUpwardScroll() {
        val metrics = Resources.getSystem().displayMetrics
        val xMid = metrics.widthPixels / 2f
        val yStart = metrics.heightPixels * 0.75f
        val yEnd = yStart - metrics.heightPixels * 0.10f
        val strokePath = Path().apply {
            moveTo(xMid, yStart)
            lineTo(xMid, yEnd)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(strokePath, 0L, SCROLL_DURATION_MS))
            .build()
        service.dispatchGesture(gesture, null, null)
    }

    fun clearOffendingText(rootNode: AccessibilityNodeInfo?, event: AccessibilityEvent?): Boolean {
        if (tryClearEventSource(event)) return true
        rootNode ?: return false
        if (tryClearFocusedInput(rootNode)) return true
        return tryClearEditableDescendants(rootNode)
    }

    private fun scanHierarchyForKeyword(
        rootNode: AccessibilityNodeInfo,
        targetPkg: String?,
    ): String? {
        if (isSearchAllTextFields) {
            val candidates = collectNodesByClasses(rootNode, GENERAL_TEXT_CLASSES)
            return inspectAndRecycle(candidates) { node ->
                matchKeyword(node.text) ?: matchKeyword(node.contentDescription)
            }
        }
        if (targetPkg.isNullOrEmpty()) return null

        val searchCandidates = collectNodesByClasses(rootNode, SEARCH_INPUT_CLASSES)
        return inspectAndRecycle(searchCandidates) { node ->
            if (!matchesSearchFieldHeuristics(node, targetPkg)) return@inspectAndRecycle null
            matchKeyword(node.text)
                ?: matchKeyword(node.contentDescription)
                ?: if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) matchKeyword(node.hintText) else null
        }
    }

    private fun scanEventText(event: AccessibilityEvent): String? {
        for (chunk in event.text) {
            matchKeyword(chunk)?.let { return it }
        }
        return null
    }

    private fun handleBrowserMatch(
        rootNode: AccessibilityNodeInfo,
        pkg: String,
        spec: BrowserUrlBarInfo,
        existingMatch: String?,
    ): KeywordBlockerResult {
        val idPrefix = "$pkg:id/"
        val urlNode = ViewBlocker.findElementById(rootNode, idPrefix + spec.displayUrlBarId)
        try {
            val hit = existingMatch
                ?: readWebViewTitleMatch(rootNode)
                ?: matchKeyword(urlNode?.text)
                ?: return KeywordBlockerResult()

            navigateAwayFromMatch(rootNode, idPrefix, spec, urlNode)
            return KeywordBlockerResult(resultDetectWord = hit)
        } finally {
            urlNode?.recycleCompat()
        }
    }

    private fun navigateAwayFromMatch(
        rootNode: AccessibilityNodeInfo,
        idPrefix: String,
        spec: BrowserUrlBarInfo,
        displayNode: AccessibilityNodeInfo?,
    ) {
        performSmallUpwardScroll()
        Thread.sleep(UI_SETTLE_SHORT_MS)
        displayNode?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        Thread.sleep(UI_SETTLE_SHORT_MS)

        val editorId = spec.editUrlBarId ?: spec.displayUrlBarId
        val editorNode = ViewBlocker.findElementById(rootNode, idPrefix + editorId)
            ?: findEditableNodeByPackage(rootNode, idPrefix.substringBefore(':'))
            ?: return

        try {
            val applied = setNodeText(editorNode, redirectUrl)
            if (!applied) return
            Thread.sleep(UI_SETTLE_LONG_MS)
            clickSuggestionOrGo(rootNode, idPrefix, spec)
        } finally {
            editorNode.recycleCompat()
        }
    }

    private fun clickSuggestionOrGo(
        rootNode: AccessibilityNodeInfo,
        idPrefix: String,
        spec: BrowserUrlBarInfo,
    ) {
        val suggestionContainer = ViewBlocker.findElementById(rootNode, idPrefix + spec.browserSugggestionBoxId)
            ?: return
        try {
            if (spec.isSuggestionEqualToGo) {
                suggestionContainer.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                return
            }
            val goChild = suggestionContainer.getChild(spec.suggestionBoxIndexOfGoBtn) ?: return
            try {
                goChild.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            } finally {
                goChild.recycleCompat()
            }
        } finally {
            suggestionContainer.recycleCompat()
        }
    }

    private fun readWebViewTitleMatch(rootNode: AccessibilityNodeInfo): String? {
        val webViews = collectNodesByClasses(rootNode, WEBVIEW_CLASS_ONLY, stopAfterFirst = true)
        return inspectAndRecycle(webViews) { matchKeyword(it.text) }
    }

    private fun matchKeyword(source: CharSequence?): String? {
        if (source.isNullOrBlank() || blockedKeyword.isEmpty()) return null
        val text = source.toString()
        verdictCache.get(text)?.let { cached ->
            return if (cached == CACHE_CLEAN_SENTINEL) null else cached
        }

        val lowerText = text.lowercase(Locale.ROOT)
        val spacedText = lowerText.replace(nonAlnumRegex, " ").trim()
        val tokenSet = tokenizeWithQueryParams(text)

        for (rawEntry in blockedKeyword) {
            val needle = normalizeToken(rawEntry)
            if (needle.isEmpty()) continue
            val isHit = when {
                !wholeWordOnly -> lowerText.contains(needle)
                ' ' in needle -> " $spacedText ".contains(" $needle ")
                else -> needle in tokenSet
            }
            if (isHit && !isUnderCooldown(needle)) {
                verdictCache.put(text, needle)
                return needle
            }
        }

        verdictCache.put(text, CACHE_CLEAN_SENTINEL)
        return null
    }

    private fun tokenizeWithQueryParams(input: String): Set<String> {
        val tokens = mutableSetOf<String>()
        collectWords(input, tokens)
        val queryString = urlShapeRegex.find(input)?.groups?.get(3)?.value ?: return tokens
        for (pair in queryString.split('&')) {
            val sep = pair.indexOf('=')
            if (sep >= 0) {
                collectWords(pair.substring(0, sep), tokens)
                collectWords(pair.substring(sep + 1), tokens)
            }
        }
        return tokens
    }

    private fun collectWords(segment: String, sink: MutableSet<String>) {
        for (piece in segment.split(nonAlnumRegex)) {
            if (piece.isNotEmpty()) {
                sink.add(piece.lowercase(Locale.ROOT))
            }
        }
    }

    private fun isSelfPackage(pkg: String?): Boolean {
        if (pkg.isNullOrBlank()) return false
        return pkg.equals(SELF_PKG_PRIMARY, ignoreCase = true) ||
            pkg.equals(SELF_PKG_LEGACY, ignoreCase = true) ||
            pkg.startsWith("$SELF_PKG_LEGACY.", ignoreCase = true)
    }

    private fun matchesSearchFieldHeuristics(node: AccessibilityNodeInfo, pkg: String): Boolean {
        val cls = node.className?.toString()
        if (!node.isEditable && (cls == null || cls !in SEARCH_INPUT_CLASSES)) return false

        val resId = node.viewIdResourceName?.lowercase(Locale.ROOT)?.removePrefix("$pkg:")
        if (containsSearchHint(resId)) return true
        if (containsSearchHint(node.contentDescription?.toString()?.lowercase(Locale.ROOT))) return true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            containsSearchHint(node.hintText?.toString()?.lowercase(Locale.ROOT))
        ) {
            return true
        }

        val parent = node.parent ?: return false
        val parentResId = try {
            parent.viewIdResourceName?.lowercase(Locale.ROOT)
        } finally {
            parent.recycleCompat()
        }
        return containsSearchHint(parentResId)
    }

    private fun containsSearchHint(candidate: String?): Boolean =
        !candidate.isNullOrEmpty() && SEARCH_HINTS.any(candidate::contains)

    private fun collectNodesByClasses(
        rootNode: AccessibilityNodeInfo,
        targetClasses: Set<String>,
        stopAfterFirst: Boolean = false,
    ): List<AccessibilityNodeInfo> {
        val matches = mutableListOf<AccessibilityNodeInfo>()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        try {
            queue.addLast(rootNode.obtainCopyCompat())
            while (queue.isNotEmpty()) {
                val current = queue.removeFirst()
                try {
                    val cls = current.className?.toString()
                    if (cls != null && cls in targetClasses) {
                        matches.add(current.obtainCopyCompat())
                        if (stopAfterFirst) return matches
                    }
                    val count = current.childCount
                    for (i in 0 until count) {
                        current.getChild(i)?.let(queue::addLast)
                    }
                } finally {
                    current.recycleCompat()
                }
            }
        } catch (_: Exception) {
        } finally {
            while (queue.isNotEmpty()) {
                queue.removeFirst().recycleCompat()
            }
        }
        return matches
    }

    private fun findEditableNodeByPackage(
        rootNode: AccessibilityNodeInfo,
        expectedPkg: String,
    ): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        try {
            queue.addLast(rootNode.obtainCopyCompat())
            while (queue.isNotEmpty()) {
                val current = queue.removeFirst()
                try {
                    if (current.packageName?.toString() == expectedPkg &&
                        current.className?.toString() == EDIT_TEXT_CLASS
                    ) {
                        return current.obtainCopyCompat()
                    }
                    for (i in 0 until current.childCount) {
                        current.getChild(i)?.let(queue::addLast)
                    }
                } finally {
                    current.recycleCompat()
                }
            }
        } finally {
            while (queue.isNotEmpty()) {
                queue.removeFirst().recycleCompat()
            }
        }
        return null
    }

    private fun inspectAndRecycle(
        nodes: List<AccessibilityNodeInfo>,
        predicate: (AccessibilityNodeInfo) -> String?,
    ): String? {
        return try {
            for (node in nodes) {
                predicate(node)?.let { return it }
            }
            null
        } catch (_: Exception) {
            null
        } finally {
            for (node in nodes) {
                node.recycleCompat()
            }
        }
    }

    private fun tryClearEventSource(event: AccessibilityEvent?): Boolean {
        val source = runCatching { event?.source }.getOrNull() ?: return false
        return try {
            isEditableField(source) && setNodeText(source, "")
        } catch (_: Exception) {
            false
        } finally {
            source.recycleCompat()
        }
    }

    private fun tryClearFocusedInput(rootNode: AccessibilityNodeInfo): Boolean {
        val focused = runCatching { rootNode.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }.getOrNull()
            ?: return false
        return try {
            isEditableField(focused) && setNodeText(focused, "")
        } catch (_: Exception) {
            false
        } finally {
            focused.recycleCompat()
        }
    }

    private fun tryClearEditableDescendants(rootNode: AccessibilityNodeInfo): Boolean {
        val editables = collectEditableNodes(rootNode, maxCount = MAX_EDITABLE_CANDIDATES)
        return try {
            val matchedHit = editables.any { node ->
                val text = node.text?.toString()
                !text.isNullOrBlank() && matchKeyword(text) != null && setNodeText(node, "")
            }
            if (matchedHit) return true
            editables.any { node ->
                !node.text.isNullOrBlank() && setNodeText(node, "")
            }
        } finally {
            for (node in editables) {
                node.recycleCompat()
            }
        }
    }

    private fun collectEditableNodes(
        rootNode: AccessibilityNodeInfo,
        maxCount: Int,
    ): List<AccessibilityNodeInfo> {
        val found = mutableListOf<AccessibilityNodeInfo>()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        try {
            queue.addLast(rootNode.obtainCopyCompat())
            while (queue.isNotEmpty() && found.size < maxCount) {
                val current = queue.removeFirst()
                try {
                    if (isEditableField(current)) {
                        found.add(current.obtainCopyCompat())
                    }
                    for (i in 0 until current.childCount) {
                        current.getChild(i)?.let(queue::addLast)
                    }
                } finally {
                    current.recycleCompat()
                }
            }
        } catch (_: Exception) {
        } finally {
            while (queue.isNotEmpty()) {
                queue.removeFirst().recycleCompat()
            }
        }
        return found
    }

    private fun isEditableField(node: AccessibilityNodeInfo): Boolean {
        val cls = node.className?.toString().orEmpty()
        return node.isEditable ||
            cls in SEARCH_INPUT_CLASSES ||
            cls.contains("EditText", ignoreCase = true)
    }

    private fun setNodeText(node: AccessibilityNodeInfo, value: String): Boolean {
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    private fun normalizeToken(raw: String): String = raw.trim().lowercase(Locale.ROOT)

    companion object {
        const val DEFAULT_REDIRECT_URL = "https://www.youtube.com/watch?v=x31tDT-4fQw&t=1s"

        private const val CACHE_CAPACITY = 200
        private const val CACHE_CLEAN_SENTINEL = "||SAFE||"
        private const val MAX_EDITABLE_CANDIDATES = 10
        private const val SCROLL_DURATION_MS = 200L
        private const val UI_SETTLE_SHORT_MS = 200L
        private const val UI_SETTLE_LONG_MS = 300L
        private const val UNSUPPORTED_BROWSER_MARKER = "/ unsupported browser"
        private const val SELF_PKG_PRIMARY = "com.alhaq.amnishield"
        private const val SELF_PKG_LEGACY = "com.alhaq.deenshield"
        private const val EDIT_TEXT_CLASS = "android.widget.EditText"

        private val WEBVIEW_CLASS_ONLY = setOf("android.webkit.WebView")
        private val GENERAL_TEXT_CLASSES = setOf(
            "android.widget.TextView",
            EDIT_TEXT_CLASS,
            "android.widget.Button",
        )
        private val SEARCH_INPUT_CLASSES = setOf(
            EDIT_TEXT_CLASS,
            "android.widget.AutoCompleteTextView",
            "android.widget.SearchView",
        )
        private val SEARCH_HINTS = listOf(
            "search", "find", "discover", "query", "omnibox",
            "url", "address", "browser", "look", "explore",
        )

        private val CHROMIUM_SPEC = BrowserUrlBarInfo(
            displayUrlBarId = "url_bar",
            browserSugggestionBoxId = "omnibox_suggestions_dropdown",
        )
        private val SAMSUNG_SPEC = BrowserUrlBarInfo(
            displayUrlBarId = "location_bar_edit_text",
            browserSugggestionBoxId = "url_bar_suggestions_list",
        )

        val URL_BAR_ID_LIST: Map<String, BrowserUrlBarInfo> = mapOf(
            "com.android.chrome" to CHROMIUM_SPEC,
            "com.google.android.apps.chrome" to CHROMIUM_SPEC,
            "com.chrome.beta" to CHROMIUM_SPEC,
            "com.brave.browser" to CHROMIUM_SPEC,
            "com.microsoft.emmx" to CHROMIUM_SPEC,
            "com.vivaldi.browser" to CHROMIUM_SPEC,
            "com.kiwibrowser.browser" to CHROMIUM_SPEC,
            "com.sec.android.app.sbrowser" to SAMSUNG_SPEC,
            "com.sec.android.app.sbrowser.beta" to SAMSUNG_SPEC,
            "com.duckduckgo.mobile.android" to BrowserUrlBarInfo(
                displayUrlBarId = "omnibarTextInput",
                browserSugggestionBoxId = "autoCompleteSuggestionsList",
            ),
            "org.mozilla.firefox" to BrowserUrlBarInfo(
                displayUrlBarId = "mozac_browser_toolbar_url_view",
                browserSugggestionBoxId = "sfcnt",
            ),
            "com.opera.browser" to BrowserUrlBarInfo(
                displayUrlBarId = "url_field",
                browserSugggestionBoxId = "right_state_button",
                isSuggestionEqualToGo = true,
            ),
        )
    }
}
