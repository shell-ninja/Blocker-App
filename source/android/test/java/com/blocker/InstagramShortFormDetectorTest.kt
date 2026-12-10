package com.blocker

import com.blocker.ShortFormDetector.InstaEscapeAction
import com.blocker.ShortFormDetector.InstaNodeSnapshot
import com.blocker.ShortFormDetector.InstaScreenAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InstagramShortFormDetectorTest {

    @Test
    fun homeFeedScrolledDownWithInlineAutoPlayingVideo_isAllowed() {
        // Simulates scrolling deep past stories_tray & top action bar:
        // only feed_tab (selected), main_feed_recycler_view, and a tall auto-playing clips_video_container exist.
        val nodes = listOf(
            InstaNodeSnapshot(
                viewId = "com.instagram.android:id/main_feed_recycler_view",
                isVisible = true,
                top = 0,
                bottom = 2200,
                left = 0,
                right = 1080
            ),
            InstaNodeSnapshot(
                viewId = "com.instagram.android:id/clips_video_container",
                isVisible = true,
                top = 200,
                bottom = 1950,
                left = 0,
                right = 1080
            ),
            InstaNodeSnapshot(
                viewId = "com.instagram.android:id/feed_tab",
                contentDescription = "Home",
                stateDescription = "selected",
                isSelected = true,
                isVisible = true,
                isClickable = true,
                top = 2220,
                bottom = 2400,
                left = 0,
                right = 216
            ),
            InstaNodeSnapshot(
                viewId = "com.instagram.android:id/search_tab",
                contentDescription = "Search and explore",
                stateDescription = "not selected",
                isSelected = false,
                isVisible = true,
                isClickable = true,
                top = 2220,
                bottom = 2400,
                left = 216,
                right = 432
            ),
            InstaNodeSnapshot(
                viewId = "com.instagram.android:id/clips_tab",
                contentDescription = "Reels",
                stateDescription = "not selected",
                isSelected = false,
                isVisible = true,
                isClickable = true,
                top = 2220,
                bottom = 2400,
                left = 648,
                right = 864
            )
        )

        val result = ShortFormDetector.evaluateInstagramNodes(
            nodes = nodes,
            screenWidth = 1080,
            screenHeight = 2400,
            blockReels = true,
            blockExplore = true
        )

        assertEquals(InstaScreenAction.ALLOW, result.action)
        assertTrue(result.isHomeFeedDetected)
    }

    @Test
    fun homeFeedWithFeedTabSelectedByStateDescriptionAndInlineClipsContainerOnly_isAllowed() {
        val nodes = listOf(
            InstaNodeSnapshot(
                viewId = "com.instagram.android:id/clips_video_container",
                isVisible = true,
                top = 100,
                bottom = 2050,
                left = 0,
                right = 1080
            ),
            InstaNodeSnapshot(
                viewId = "",
                contentDescription = "Home",
                stateDescription = "selected",
                isSelected = false,
                isVisible = true,
                isClickable = true,
                top = 2220,
                bottom = 2400,
                left = 0,
                right = 216
            )
        )

        val result = ShortFormDetector.evaluateInstagramNodes(
            nodes = nodes,
            screenWidth = 1080,
            screenHeight = 2400,
            blockReels = true,
            blockExplore = true
        )

        assertEquals(InstaScreenAction.ALLOW, result.action)
        assertTrue(result.isHomeFeedDetected)
    }

    @Test
    fun homeFeedWithRefreshableOrStickyContainerAndOffscreenViewer_isAllowed() {
        val nodes = listOf(
            InstaNodeSnapshot(
                viewId = "com.instagram.android:id/refreshable_container",
                isVisible = true,
                top = 0,
                bottom = 2200,
                left = 0,
                right = 1080
            ),
            InstaNodeSnapshot(
                viewId = "com.instagram.android:id/sticky_header_list",
                isVisible = true,
                top = 0,
                bottom = 2200,
                left = 0,
                right = 1080
            ),
            // Preloaded offscreen ViewPager page must never trigger a false block
            InstaNodeSnapshot(
                viewId = "com.instagram.android:id/clips_viewer_view_pager",
                isVisible = false,
                top = 0,
                bottom = 2400,
                left = 1080,
                right = 2160
            )
        )

        val result = ShortFormDetector.evaluateInstagramNodes(
            nodes = nodes,
            screenWidth = 1080,
            screenHeight = 2400,
            blockReels = true,
            blockExplore = true
        )

        assertEquals(InstaScreenAction.ALLOW, result.action)
        assertTrue(result.isHomeFeedDetected)
    }

    @Test
    fun reelsTabSelected_isBlockedAndSwitchesToHomeTab() {
        val nodes = listOf(
            InstaNodeSnapshot(
                viewId = "com.instagram.android:id/feed_tab",
                contentDescription = "Home",
                isSelected = false,
                isVisible = true,
                isClickable = true,
                top = 2220,
                bottom = 2400,
                left = 0,
                right = 216
            ),
            InstaNodeSnapshot(
                viewId = "com.instagram.android:id/clips_tab",
                contentDescription = "Reels",
                stateDescription = "selected",
                isSelected = true,
                isVisible = true,
                isClickable = true,
                top = 2220,
                bottom = 2400,
                left = 648,
                right = 864
            )
        )

        val result = ShortFormDetector.evaluateInstagramNodes(
            nodes = nodes,
            screenWidth = 1080,
            screenHeight = 2400,
            blockReels = true,
            blockExplore = true
        )

        assertEquals(InstaScreenAction.BLOCK_REELS, result.action)
        assertEquals(InstaEscapeAction.CLICK_HOME_TAB, result.escapeAction)
        assertFalse(result.isHomeFeedDetected)
    }

    @Test
    fun tappedInlineReelOpeningFullscreenViewer_isBlockedViaBackEvenWhenFeedTabRemainsSelectedInHierarchy() {
        val viewerIds = listOf(
            "com.instagram.android:id/clips_viewer_view_pager",
            "com.instagram.android:id/clips_viewer_container",
            "com.instagram.android:id/clips_swipe_refresh_layout",
            "com.instagram.android:id/clips_viewer_root"
        )

        for (viewerId in viewerIds) {
            val nodes = listOf(
                InstaNodeSnapshot(
                    viewId = "com.instagram.android:id/feed_tab",
                    contentDescription = "Home",
                    isSelected = true,
                    isVisible = true,
                    isClickable = true,
                    top = 2220,
                    bottom = 2400,
                    left = 0,
                    right = 216
                ),
                InstaNodeSnapshot(
                    viewId = viewerId,
                    isVisible = true,
                    top = 0,
                    bottom = 2300,
                    left = 0,
                    right = 1080
                )
            )

            val result = ShortFormDetector.evaluateInstagramNodes(
                nodes = nodes,
                screenWidth = 1080,
                screenHeight = 2400,
                blockReels = true,
                blockExplore = true
            )

            assertEquals("Expected $viewerId to be blocked", InstaScreenAction.BLOCK_REELS, result.action)
            assertEquals("Expected Back navigation inside Instagram for $viewerId", InstaEscapeAction.NAVIGATE_BACK, result.escapeAction)
        }
    }

    @Test
    fun exploreTabSelected_isBlockedAndSwitchesToHomeTab() {
        val nodes = listOf(
            InstaNodeSnapshot(
                viewId = "com.instagram.android:id/feed_tab",
                contentDescription = "Home",
                isSelected = false,
                isVisible = true,
                isClickable = true,
                top = 2220,
                bottom = 2400,
                left = 0,
                right = 216
            ),
            InstaNodeSnapshot(
                viewId = "com.instagram.android:id/search_tab",
                contentDescription = "Search and explore",
                stateDescription = "selected",
                isSelected = true,
                isVisible = true,
                isClickable = true,
                top = 2220,
                bottom = 2400,
                left = 216,
                right = 432
            )
        )

        val result = ShortFormDetector.evaluateInstagramNodes(
            nodes = nodes,
            screenWidth = 1080,
            screenHeight = 2400,
            blockReels = true,
            blockExplore = true
        )

        assertEquals(InstaScreenAction.BLOCK_EXPLORE, result.action)
        assertEquals(InstaEscapeAction.CLICK_HOME_TAB, result.escapeAction)
        assertFalse(result.isHomeFeedDetected)
    }

    @Test
    fun storiesScreen_isAlwaysAllowed() {
        val nodes = listOf(
            InstaNodeSnapshot(
                viewId = "com.instagram.android:id/story_item_container",
                isVisible = true,
                top = 0,
                bottom = 2400,
                left = 0,
                right = 1080
            ),
            InstaNodeSnapshot(
                viewId = "com.instagram.android:id/clips_viewer_view_pager",
                isVisible = true,
                top = 0,
                bottom = 2400,
                left = 0,
                right = 1080
            )
        )

        val result = ShortFormDetector.evaluateInstagramNodes(
            nodes = nodes,
            screenWidth = 1080,
            screenHeight = 2400,
            blockReels = true,
            blockExplore = true
        )

        assertEquals(InstaScreenAction.ALLOW, result.action)
    }
}
