package com.blocker

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.blocker.data.CompiledRuleSnapshot
import com.blocker.data.RuleSnapshotHolder

object ShortFormDetector {

    private val mainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }

    data class InstaNodeSnapshot(
        val viewId: String = "",
        val className: String = "",
        val text: String = "",
        val contentDescription: String = "",
        val stateDescription: String = "",
        val isSelected: Boolean = false,
        val isVisible: Boolean = true,
        val isClickable: Boolean = false,
        val top: Int = 0,
        val bottom: Int = 0,
        val left: Int = 0,
        val right: Int = 0
    ) {
        val height: Int get() = (bottom - top).coerceAtLeast(0)
        val width: Int get() = (right - left).coerceAtLeast(0)
    }

    enum class InstaScreenAction {
        ALLOW,
        BLOCK_REELS,
        BLOCK_EXPLORE
    }

    enum class InstaEscapeAction {
        CLICK_HOME_TAB,
        NAVIGATE_BACK
    }

    data class InstaEvalResult(
        val action: InstaScreenAction,
        val escapeAction: InstaEscapeAction? = null,
        val isHomeFeedDetected: Boolean = false
    )

    internal val DEDICATED_REELS_VIEWER_IDS = setOf(
        "com.instagram.android:id/clips_viewer_view_pager",
        "com.instagram.android:id/clips_viewer_container",
        "com.instagram.android:id/clips_swipe_refresh_layout",
        "com.instagram.android:id/clips_viewer_root",
        "com.instagram.lite:id/clips_viewer_view_pager",
        "com.instagram.lite:id/clips_viewer_container",
        "com.instagram.lite:id/clips_swipe_refresh_layout",
        "com.instagram.lite:id/clips_viewer_root"
    )

    internal val HOME_FEED_CONTAINER_IDS = setOf(
        "com.instagram.android:id/main_feed_recycler_view",
        "com.instagram.android:id/refreshable_container",
        "com.instagram.android:id/sticky_header_list",
        "com.instagram.android:id/action_bar_home",
        "com.instagram.android:id/action_bar_container",
        "com.instagram.android:id/action_bar_title_chevron",
        "com.instagram.android:id/action_bar_inbox_button",
        "com.instagram.android:id/newsfeed_action_bar",
        "com.instagram.android:id/stories_tray",
        "com.instagram.android:id/reel_recycler_view",
        "com.instagram.android:id/tray_recycler_view",
        "com.instagram.android:id/tray_container",
        "com.instagram.android:id/story_tray_avatar",
        "com.instagram.android:id/feed_reel_viewer",
        "com.instagram.lite:id/main_feed_recycler_view",
        "com.instagram.lite:id/refreshable_container",
        "com.instagram.lite:id/sticky_header_list",
        "com.instagram.lite:id/stories_tray"
    )

    internal val STORY_IDS = setOf(
        "com.instagram.android:id/reel_viewer_progress_bar",
        "com.instagram.android:id/story_item_container",
        "com.instagram.android:id/toolbar_container",
        "com.instagram.android:id/reel_viewer_tall_story_container",
        "com.instagram.android:id/reel_viewer_root",
        "com.instagram.lite:id/story_item_container"
    )

    internal val EXPLORE_GRID_IDS = setOf(
        "com.instagram.android:id/explore_grid",
        "com.instagram.android:id/explore_grid_recycler_view",
        "com.instagram.lite:id/explore_grid"
    )

    internal val HOME_TAB_IDS = listOf(
        "com.instagram.android:id/feed_tab",
        "com.instagram.lite:id/feed_tab",
        "com.instagram.android:id/tab_home",
        "com.instagram.lite:id/tab_home",
        "com.instagram.android:id/action_bar_home"
    )

    private val CLIPS_TAB_IDS = setOf(
        "com.instagram.android:id/clips_tab",
        "com.instagram.lite:id/clips_tab"
    )

    private val SEARCH_TAB_IDS = setOf(
        "com.instagram.android:id/search_tab",
        "com.instagram.lite:id/search_tab"
    )

    private val PROBE_IDS = (
        DEDICATED_REELS_VIEWER_IDS +
            HOME_FEED_CONTAINER_IDS +
            STORY_IDS +
            EXPLORE_GRID_IDS +
            HOME_TAB_IDS +
            CLIPS_TAB_IDS +
            SEARCH_TAB_IDS
        ).distinct()

    private fun AccessibilityNodeInfo?.safeRecycle() {
        if (this == null) return
        runCatching {
            if (Build.VERSION.SDK_INT < 33) {
                recycle()
            }
        }
    }

    /**
     * Checks if current screen in Instagram represents Reels or Explore feed.
     * Auto-playing inline videos/Reels on Home feed are explicitly allowed.
     */
    fun checkInstagram(
        service: AccessibilityService,
        root: AccessibilityNodeInfo,
        ev: AccessibilityEvent?,
        pkg: String,
        snapshot: CompiledRuleSnapshot = RuleSnapshotHolder.snapshot
    ): Boolean {
        if (pkg != "com.instagram.android" && pkg != "com.instagram.lite") return false
        if (!snapshot.blockInstagramReels && !snapshot.blockInstagramExplore) return false

        val dm = service.resources.displayMetrics
        val screenW = dm.widthPixels.coerceAtLeast(1)
        val screenH = dm.heightPixels.coerceAtLeast(1)
        val evCls = ev?.className?.toString().orEmpty().lowercase()
        val rootCls = root.className?.toString().orEmpty().lowercase()

        val nodes = collectInstaSnapshots(root)
        val result = evaluateInstagramNodes(
            nodes = nodes,
            evCls = evCls,
            rootCls = rootCls,
            screenWidth = screenW,
            screenHeight = screenH,
            blockReels = snapshot.blockInstagramReels,
            blockExplore = snapshot.blockInstagramExplore
        )

        return when (result.action) {
            InstaScreenAction.ALLOW -> false
            InstaScreenAction.BLOCK_REELS -> {
                exitSubFeature(
                    service = service,
                    root = root,
                    pkg = pkg,
                    reason = "Blocked Feed: Instagram Reels",
                    category = BlockCategory.SHORT_FORM_VIDEO,
                    escapeAction = result.escapeAction ?: InstaEscapeAction.NAVIGATE_BACK,
                    screenHeight = screenH
                )
                true
            }
            InstaScreenAction.BLOCK_EXPLORE -> {
                exitSubFeature(
                    service = service,
                    root = root,
                    pkg = pkg,
                    reason = "Blocked Feed: Instagram Explore",
                    category = BlockCategory.SHORT_FORM_VIDEO,
                    escapeAction = result.escapeAction ?: InstaEscapeAction.CLICK_HOME_TAB,
                    screenHeight = screenH
                )
                true
            }
        }
    }

    internal fun isInstagramDedicatedReelsViewer(
        root: AccessibilityNodeInfo,
        screenWidth: Int,
        screenHeight: Int,
        evCls: String = "",
        rootCls: String = ""
    ): Boolean {
        val nodes = collectInstaSnapshots(root)
        val res = evaluateInstagramNodes(
            nodes = nodes,
            evCls = evCls.lowercase(),
            rootCls = rootCls.lowercase(),
            screenWidth = screenWidth,
            screenHeight = screenHeight,
            blockReels = true,
            blockExplore = false
        )
        return res.action == InstaScreenAction.BLOCK_REELS
    }

    internal fun isInstagramHomeFeedVisible(
        root: AccessibilityNodeInfo,
        screenWidth: Int,
        screenHeight: Int
    ): Boolean {
        val nodes = collectInstaSnapshots(root)
        val res = evaluateInstagramNodes(
            nodes = nodes,
            evCls = "",
            rootCls = "",
            screenWidth = screenWidth,
            screenHeight = screenHeight,
            blockReels = true,
            blockExplore = false
        )
        return res.isHomeFeedDetected
    }

    private fun isNodeSelected(node: InstaNodeSnapshot): Boolean {
        if (node.isSelected) return true
        val stateLower = node.stateDescription.lowercase()
        if (stateLower.isNotEmpty() &&
            !stateLower.contains("unselected") &&
            !stateLower.contains("not selected") &&
            (stateLower.contains("selected") || stateLower.contains("active"))
        ) {
            return true
        }
        val cdLower = node.contentDescription.lowercase()
        if (cdLower.isNotEmpty() &&
            !cdLower.contains("unselected") &&
            !cdLower.contains("not selected") &&
            (cdLower.contains("selected") || cdLower.contains("active"))
        ) {
            return true
        }
        return false
    }

    private fun isBottomTabCandidate(node: InstaNodeSnapshot, screenHeight: Int): Boolean {
        if (screenHeight <= 0) return true
        if (node.bottom <= 0 && node.top <= 0) return true
        return node.top >= (screenHeight * 0.72f).toInt()
    }

    private fun isHomeTabLabel(cdLower: String, textLower: String): Boolean {
        val matchesCd = cdLower == "home" || cdLower == "feed" ||
            cdLower.contains("home, tab") || cdLower.contains("home tab") ||
            cdLower.contains("feed, tab") || cdLower.contains("feed tab")
        val matchesText = textLower == "home" || textLower == "feed" || textLower == "হোম"
        return matchesCd || matchesText
    }

    private fun isReelsTabLabel(cdLower: String, textLower: String): Boolean {
        return cdLower == "reels" ||
            cdLower.contains("reels, tab") || cdLower.contains("reels tab") ||
            textLower == "reels"
    }

    private fun isExploreTabLabel(cdLower: String, textLower: String): Boolean {
        return cdLower.contains("search and explore") ||
            cdLower.contains("search & explore") ||
            cdLower.contains("explore, tab") ||
            cdLower.contains("explore tab") ||
            cdLower == "explore" ||
            textLower == "explore"
    }

    /**
     * Pure evaluator for Instagram accessibility node snapshots.
     * Shared by runtime accessibility checks and unit tests.
     */
    fun evaluateInstagramNodes(
        nodes: List<InstaNodeSnapshot>,
        evCls: String = "",
        rootCls: String = "",
        screenWidth: Int = 1080,
        screenHeight: Int = 2400,
        blockReels: Boolean = true,
        blockExplore: Boolean = true
    ): InstaEvalResult {
        if (!blockReels && !blockExplore) {
            return InstaEvalResult(InstaScreenAction.ALLOW)
        }

        val effH = screenHeight.coerceAtLeast(1)
        val effW = screenWidth.coerceAtLeast(1)

        // 0. Fast story whitelist: Instagram Stories must NEVER be blocked
        for (n in nodes) {
            if (n.viewId in STORY_IDS) {
                return InstaEvalResult(InstaScreenAction.ALLOW)
            }
            val cd = n.contentDescription.lowercase()
            val text = n.text.lowercase()
            if (cd.contains("pause story") || text.contains("pause story") ||
                cd.contains("next story") || text.contains("next story") ||
                cd.contains("send message") || text.contains("send message") ||
                cd.contains("reply to ") || text.contains("reply to ")
            ) {
                return InstaEvalResult(InstaScreenAction.ALLOW)
            }
        }

        var clipsTabSelected = false
        var searchTabSelected = false
        var feedTabSelected = false
        var hasHomeFeedContainer = false
        var hasClickableHomeTab = false
        var hasFullscreenReelsViewer = evCls.contains("clipsviewer") || rootCls.contains("clipsviewer")
        var hasExploreGrid = false
        var hasExploreTitleAtTop = false

        val minViewerHeight = (effH * 0.50f).toInt()
        val topHeaderLimit = (effH * 0.18f).toInt()

        for (n in nodes) {
            val id = n.viewId
            val cd = n.contentDescription.lowercase()
            val text = n.text.lowercase()
            val selected = isNodeSelected(n)

            if (id in CLIPS_TAB_IDS && selected) {
                clipsTabSelected = true
            } else if (selected && isBottomTabCandidate(n, effH) && isReelsTabLabel(cd, text)) {
                clipsTabSelected = true
            }

            if (id in SEARCH_TAB_IDS && selected) {
                searchTabSelected = true
            } else if (selected && isBottomTabCandidate(n, effH) && isExploreTabLabel(cd, text)) {
                searchTabSelected = true
            }

            if (id in HOME_TAB_IDS) {
                if (n.isVisible && (n.isClickable || isBottomTabCandidate(n, effH))) {
                    hasClickableHomeTab = true
                }
                if (selected) {
                    feedTabSelected = true
                }
            } else if (isBottomTabCandidate(n, effH) && isHomeTabLabel(cd, text)) {
                if (n.isVisible && n.isClickable) {
                    hasClickableHomeTab = true
                }
                if (selected) {
                    feedTabSelected = true
                }
            }

            if (id in HOME_FEED_CONTAINER_IDS) {
                hasHomeFeedContainer = true
            }

            // Full-screen dedicated Reels viewer (clips_video_container is explicitly excluded!)
            if (id in DEDICATED_REELS_VIEWER_IDS && n.isVisible) {
                val fillsHeight = n.height >= minViewerHeight
                val horizontallyOnScreen = n.width <= 0 ||
                    (n.right > (effW * 0.25f).toInt() && n.left < (effW * 0.75f).toInt())
                if (fillsHeight && horizontallyOnScreen) {
                    hasFullscreenReelsViewer = true
                }
            }

            // Explore markers
            if (id in EXPLORE_GRID_IDS ||
                id.contains("explore_grid") ||
                id.contains("media_grid") ||
                (n.className.contains("RecyclerView") && id.contains("grid"))
            ) {
                hasExploreGrid = true
            }
            if ((n.bottom > 0 || n.top > 0) && n.top < topHeaderLimit) {
                if (text == "explore" || cd == "explore" || cd == "search and explore") {
                    hasExploreTitleAtTop = true
                }
            }
        }

        // 1. Block Reels tab OR full-screen dedicated Reels viewer (takes precedence even if feed_tab stays in hierarchy)
        if (blockReels && (clipsTabSelected || hasFullscreenReelsViewer)) {
            val escape = if (clipsTabSelected && hasClickableHomeTab && !evCls.contains("clipsviewer") && !rootCls.contains("clipsviewer")) {
                InstaEscapeAction.CLICK_HOME_TAB
            } else {
                InstaEscapeAction.NAVIGATE_BACK
            }
            return InstaEvalResult(
                action = InstaScreenAction.BLOCK_REELS,
                escapeAction = escape,
                isHomeFeedDetected = false
            )
        }

        // 2. Confirmed Home Feed (works even after scrolling past Stories & top bar): NEVER block inline videos/Reels!
        val isHomeFeed = (feedTabSelected || hasHomeFeedContainer) && !clipsTabSelected && !searchTabSelected
        if (isHomeFeed) {
            return InstaEvalResult(
                action = InstaScreenAction.ALLOW,
                isHomeFeedDetected = true
            )
        }

        // 3. Block Explore / Search tab
        if (blockExplore && (searchTabSelected || hasExploreTitleAtTop || hasExploreGrid)) {
            val escape = if (searchTabSelected && hasClickableHomeTab) {
                InstaEscapeAction.CLICK_HOME_TAB
            } else {
                InstaEscapeAction.NAVIGATE_BACK
            }
            return InstaEvalResult(
                action = InstaScreenAction.BLOCK_EXPLORE,
                escapeAction = escape,
                isHomeFeedDetected = false
            )
        }

        return InstaEvalResult(InstaScreenAction.ALLOW)
    }

    private fun collectInstaSnapshots(root: AccessibilityNodeInfo): List<InstaNodeSnapshot> {
        val result = ArrayList<InstaNodeSnapshot>(96)
        val seenNodes = HashSet<Int>(128)
        val seenCriticalIds = HashSet<String>(24)
        val rect = Rect()

        fun toSnapshot(node: AccessibilityNodeInfo): InstaNodeSnapshot {
            runCatching { node.getBoundsInScreen(rect) }
            val stateDesc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                node.stateDescription?.toString().orEmpty()
            } else {
                ""
            }
            return InstaNodeSnapshot(
                viewId = node.viewIdResourceName?.toString().orEmpty(),
                className = node.className?.toString().orEmpty(),
                text = node.text?.toString().orEmpty(),
                contentDescription = node.contentDescription?.toString().orEmpty(),
                stateDescription = stateDesc,
                isSelected = runCatching { node.isSelected }.getOrDefault(false),
                isVisible = runCatching { node.isVisibleToUser }.getOrDefault(true),
                isClickable = runCatching { node.isClickable }.getOrDefault(false),
                top = rect.top,
                bottom = rect.bottom,
                left = rect.left,
                right = rect.right
            )
        }

        // Level-order BFS so top bars, viewers, and bottom nav tabs are captured before deep feed rows
        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        queue.addLast(root to 0)
        seenNodes.add(System.identityHashCode(root))
        var budget = 260

        while (queue.isNotEmpty() && budget > 0) {
            val (node, depth) = queue.removeFirst()
            val ownsNode = node !== root
            try {
                budget--
                val snap = toSnapshot(node)
                result.add(snap)
                if (snap.viewId.isNotEmpty()) {
                    seenCriticalIds.add(snap.viewId)
                }
                if (depth < 20) {
                    val count = node.childCount
                    for (i in 0 until count) {
                        val child = node.getChild(i) ?: continue
                        if (seenNodes.add(System.identityHashCode(child))) {
                            queue.addLast(child to (depth + 1))
                        } else {
                            child.safeRecycle()
                        }
                    }
                }
            } finally {
                if (ownsNode) node.safeRecycle()
            }
        }
        while (queue.isNotEmpty()) {
            val (leftover, _) = queue.removeFirst()
            if (leftover !== root) leftover.safeRecycle()
        }

        // Direct ID probe belt for deep/Litho containers not yet visited in BFS budget
        for (id in PROBE_IDS) {
            if (id in seenCriticalIds) continue
            val matches = runCatching { root.findAccessibilityNodeInfosByViewId(id) }.getOrNull() ?: continue
            for (n in matches) {
                result.add(toSnapshot(n))
                n.safeRecycle()
            }
        }

        return result
    }

    private fun clickNodeOrClickableParent(node: AccessibilityNodeInfo?): Boolean {
        if (node == null) return false
        var cur: AccessibilityNodeInfo? = node
        var hops = 0
        while (cur != null && hops++ < 6) {
            val current = cur
            if (runCatching { current.isClickable }.getOrDefault(false)) {
                val ok = runCatching { current.performAction(AccessibilityNodeInfo.ACTION_CLICK) }.getOrDefault(false)
                if (current !== node) current.safeRecycle()
                return ok
            }
            val next = runCatching { current.parent }.getOrNull()
            if (current !== node) current.safeRecycle()
            cur = next
        }
        if (cur != null && cur !== node) cur.safeRecycle()
        return false
    }

    private fun tryClickInstagramHomeTab(root: AccessibilityNodeInfo?, screenHeight: Int): Boolean {
        if (root == null) return false
        for (id in HOME_TAB_IDS) {
            val list = runCatching { root.findAccessibilityNodeInfosByViewId(id) }.getOrNull() ?: continue
            for (i in list.indices) {
                val node = list[i]
                val ok = if (runCatching { node.isVisibleToUser }.getOrDefault(true)) {
                    clickNodeOrClickableParent(node)
                } else {
                    false
                }
                node.safeRecycle()
                if (ok) {
                    for (j in i + 1 until list.size) list[j].safeRecycle()
                    return true
                }
            }
        }

        // Fallback: search visible bottom bar node labeled Home / Feed
        val rect = Rect()
        val labels = listOf("home, tab", "home tab", "home", "feed, tab", "feed tab", "feed", "হোম")
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.addLast(root)
        var budget = 140
        while (queue.isNotEmpty() && budget-- > 0) {
            val n = queue.removeFirst()
            val owns = n !== root
            var clicked = false
            try {
                runCatching { n.getBoundsInScreen(rect) }
                val inBottom = screenHeight <= 0 || rect.top >= (screenHeight * 0.72f).toInt()
                if (inBottom && runCatching { n.isVisibleToUser }.getOrDefault(true)) {
                    val cd = n.contentDescription?.toString()?.lowercase().orEmpty()
                    val t = n.text?.toString()?.lowercase().orEmpty()
                    if (labels.any { cd == it || t == it || cd.contains(it) }) {
                        if (clickNodeOrClickableParent(n)) {
                            clicked = true
                        }
                    }
                }
                if (!clicked) {
                    for (i in 0 until n.childCount) {
                        n.getChild(i)?.let { queue.addLast(it) }
                    }
                }
            } finally {
                if (owns) n.safeRecycle()
            }
            if (clicked) {
                while (queue.isNotEmpty()) {
                    val rem = queue.removeFirst()
                    if (rem !== root) rem.safeRecycle()
                }
                return true
            }
        }
        while (queue.isNotEmpty()) {
            val rem = queue.removeFirst()
            if (rem !== root) rem.safeRecycle()
        }
        return false
    }

    private fun exitSubFeature(
        service: AccessibilityService,
        root: AccessibilityNodeInfo,
        pkg: String,
        reason: String,
        category: BlockCategory,
        escapeAction: InstaEscapeAction,
        screenHeight: Int
    ) {
        var switchedViaTab = false
        if (escapeAction == InstaEscapeAction.CLICK_HOME_TAB) {
            switchedViaTab = tryClickInstagramHomeTab(root, screenHeight)
        }
        if (!switchedViaTab) {
            service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        }

        val isBn = BlockerStore.popupLanguage(service) == "bn"
        BlockedFullPageOverlay.show(
            service = service,
            heading = if (isBn) "রিলস ও এক্সপ্লোর ব্লক করা হয়েছে" else "Access Blocked",
            subtitle = if (isBn) {
                if (reason.contains("Reels")) "ইনস্টাগ্রাম রিলস ব্লক করা হয়েছে।" else "ইনস্টাগ্রাম এক্সপ্লোর ব্লক করা হয়েছে।"
            } else {
                reason
            },
            subheading = if (isBn) "সুরক্ষা সক্রিয়" else "Protection Active",
            blockReason = BlockReason(category, reason),
            isWarningAccent = true,
            isLockIcon = false,
            foregroundPackage = pkg
        )
        BlockerStore.incr(service, "blocked_apps")
        BlockerStore.incr(service, "reels_block")

        // Follow-up retry within Instagram only: stay on Instagram Home, never kick to device launcher
        mainHandler.postDelayed({
            val r = runCatching { service.rootInActiveWindow }.getOrNull() ?: return@postDelayed
            try {
                if (r.packageName?.toString() != pkg) return@postDelayed
                val snapshot = RuleSnapshotHolder.snapshot
                val dm = service.resources.displayMetrics
                val eval = evaluateInstagramNodes(
                    nodes = collectInstaSnapshots(r),
                    evCls = "",
                    rootCls = r.className?.toString().orEmpty().lowercase(),
                    screenWidth = dm.widthPixels.coerceAtLeast(1),
                    screenHeight = dm.heightPixels.coerceAtLeast(1),
                    blockReels = snapshot.blockInstagramReels,
                    blockExplore = snapshot.blockInstagramExplore
                )
                if (eval.action != InstaScreenAction.ALLOW) {
                    val retryTabOk = if (eval.escapeAction == InstaEscapeAction.CLICK_HOME_TAB) {
                        tryClickInstagramHomeTab(r, dm.heightPixels.coerceAtLeast(1))
                    } else {
                        false
                    }
                    if (!retryTabOk) {
                        service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
                    }
                }
            } finally {
                r.safeRecycle()
            }
        }, 90L)
    }
}
