package com.alhaq.amnishield.blockers

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.alhaq.amnishield.Constants
import com.alhaq.amnishield.data.blockers.AppBlockScheduleRule
import com.alhaq.amnishield.data.blockers.BlockerType
import com.alhaq.amnishield.utils.SavedPreferencesLoader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class FocusModeWebsiteTest {

    private lateinit var context: Context
    private lateinit var loader: SavedPreferencesLoader
    private lateinit var blocker: FocusModeBlocker

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("focus_mode", Context.MODE_PRIVATE).edit().clear().commit()
        loader = SavedPreferencesLoader(context)
        blocker = FocusModeBlocker()
    }

    @Test
    fun normalizeDomain_stripsSchemeWwwPathPortAndQuery() {
        assertEquals("youtube.com", FocusModeBlocker.normalizeDomain("https://www.YouTube.com/shorts/abc?x=1"))
        assertEquals("news.ycombinator.com", FocusModeBlocker.normalizeDomain("http://news.ycombinator.com:8080/item"))
        assertEquals("reddit.com", FocusModeBlocker.normalizeDomain("  www.reddit.com. "))
    }

    @Test
    fun savedPreferences_roundTripsFocusWebsites() {
        loader.saveFocusModeSelectedWebsites(listOf("https://www.youtube.com/feed", "reddit.com", "youtube.com"))
        val loaded = loader.getFocusModeSelectedWebsites()
        assertEquals(listOf("youtube.com", "reddit.com"), loaded)

        val data = loader.getFocusModeData()
        assertEquals(setOf("youtube.com", "reddit.com"), data.selectedWebsites)
    }

    @Test
    fun manualQuickFocus_blockSelected_blocksDomainAndSubdomain() {
        blocker.update(
            FocusModeBlocker.FocusModeData(
                isTurnedOn = true,
                endTime = System.currentTimeMillis() + 60_000L,
                modeType = Constants.FOCUS_MODE_BLOCK_SELECTED,
                selectedWebsites = hashSetOf("youtube.com")
            )
        )

        assertTrue(blocker.doesWebsiteNeedToBeBlocked("youtube.com", loader).isBlocked)
        assertTrue(blocker.doesWebsiteNeedToBeBlocked("m.youtube.com", loader).isBlocked)
        assertFalse(blocker.doesWebsiteNeedToBeBlocked("wikipedia.org", loader).isBlocked)
    }

    @Test
    fun manualQuickFocus_strictWhitelist_allowsOnlySelectedWebsites() {
        blocker.update(
            FocusModeBlocker.FocusModeData(
                isTurnedOn = true,
                endTime = System.currentTimeMillis() + 60_000L,
                modeType = Constants.FOCUS_MODE_BLOCK_ALL_EX_SELECTED,
                selectedWebsites = hashSetOf("wikipedia.org")
            )
        )

        assertFalse(blocker.doesWebsiteNeedToBeBlocked("wikipedia.org", loader).isBlocked)
        assertFalse(blocker.doesWebsiteNeedToBeBlocked("en.wikipedia.org", loader).isBlocked)
        assertTrue(blocker.doesWebsiteNeedToBeBlocked("youtube.com", loader).isBlocked)
    }

    @Test
    fun manualQuickFocus_strictWhitelistWithEmptyWebsites_doesNotBlockBrowsing() {
        blocker.update(
            FocusModeBlocker.FocusModeData(
                isTurnedOn = true,
                endTime = System.currentTimeMillis() + 60_000L,
                modeType = Constants.FOCUS_MODE_BLOCK_ALL_EX_SELECTED,
                selectedWebsites = hashSetOf()
            )
        )

        assertFalse(blocker.doesWebsiteNeedToBeBlocked("wikipedia.org", loader).isBlocked)
    }

    @Test
    fun autoFocusSchedule_enforcesTargetWebsites() {
        val schedule = AppBlockScheduleRule(
            id = "sched_focus_1",
            title = "Study Focus",
            packageName = "FOCUS_MODE",
            blockerType = BlockerType.FOCUS_MODE,
            focusProtectionMode = Constants.FOCUS_MODE_BLOCK_ALL_EX_SELECTED,
            targetWebsites = listOf("scholar.google.com")
        )

        assertFalse(
            blocker.doesWebsiteNeedToBeBlocked(
                host = "scholar.google.com",
                savedPreferencesLoader = loader,
                isScheduleActive = true,
                activeScheduleRule = schedule
            ).isBlocked
        )
        assertTrue(
            blocker.doesWebsiteNeedToBeBlocked(
                host = "reddit.com",
                savedPreferencesLoader = loader,
                isScheduleActive = true,
                activeScheduleRule = schedule
            ).isBlocked
        )
    }
}
