package com.lkaesberg.mensaapp

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WhatsNewTest {
    private fun highlight(title: String, available: Boolean = true) =
        Highlight(Icons.Filled.Star, title to "", title to "", available)

    private val all = listOf(
        Announcement(1, listOf(highlight("photos"), highlight("camera only", available = false))),
        Announcement(2, listOf(highlight("menu"))),
    )

    private fun titles(seen: Int, onboarded: Boolean = true) =
        WhatsNew.unseen(seen, onboarded, all).map { it.title(com.lkaesberg.mensaapp.data.Locale.De) }

    @Test
    fun anUpdateShowsWhatIsNewNewestFirst() {
        assertEquals(listOf("menu", "photos"), titles(seen = 0))
        assertEquals(listOf("menu"), titles(seen = 1))
    }

    @Test
    fun seenOrNewUsersGetNothing() {
        assertTrue(titles(seen = 2).isEmpty())
        assertTrue(titles(seen = 0, onboarded = false).isEmpty())
    }

    @Test
    fun anAnnouncementForAnotherPlatformIsSkipped() {
        val withIosOnly = all + Announcement(3, listOf(highlight("iphone")), available = false)
        assertEquals(listOf("menu"), WhatsNew.unseen(1, true, withIosOnly).map { it.title(com.lkaesberg.mensaapp.data.Locale.De) })
    }

    @Test
    fun aHighlightRepeatedByALaterAnnouncementShowsOnce() {
        val camera = highlight("camera")
        val repeated = listOf(
            Announcement(1, listOf(camera, highlight("ratings"))),
            Announcement(2, listOf(camera)),
        )
        val de = com.lkaesberg.mensaapp.data.Locale.De
        assertEquals(listOf("camera", "ratings"), WhatsNew.unseen(0, true, repeated).map { it.title(de) })
        assertEquals(listOf("camera"), WhatsNew.unseen(1, true, repeated).map { it.title(de) })
    }

    @Test
    fun theAnnouncementsHaveDistinctIds() {
        val ids = WhatsNew.announcements.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(ids.all { it > 0 })
    }
}
