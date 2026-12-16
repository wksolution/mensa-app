package com.lkaesberg.mensaapp

import com.lkaesberg.mensaapp.ui.components.HeaderFold
import com.lkaesberg.mensaapp.ui.components.shareWidth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime

class OfflineCacheTest {
    private val today = LocalDate(2026, 12, 16)

    private fun row(id: String, day: String, gone: Boolean = false, duringService: Boolean = false) = MealDate(
        id = id, mealId = "meal-$id", canteenId = "zm", servedOn = day, category = "Vegetarisch",
        deactivatedAt = if (gone) "${day}T11:40:00Z" else null,
        removedDuringService = duringService,
        priceStudentsCents = 250,
        meals = Meal(id = "meal-$id", title = "Gericht $id", fullText = "Gericht $id (a,g)", sides = listOf("Reis", "Salat")),
    )

    // ─── what is kept on the device reads back as it was ───

    @Test
    fun aSavedPlanReadsBackAsItWas() {
        val plan = SavedPlan(
            canteenId = "zm",
            rows = listOf(row("a", "2026-12-16"), row("b", "2026-12-16", gone = true, duringService = true), row("c", "2026-12-17")),
            sidePhotos = mapOf("reis" to listOf("sides/reis/1.jpg")),
        )
        val at = Instant.fromEpochMilliseconds(1_797_420_000_000)
        val back = OfflineCache.decode(OfflineCache.encode(plan, SavedPlan.serializer(), at), SavedPlan.serializer())!!
        assertEquals(at, back.at)
        assertEquals("zm", back.value.canteenId)
        assertEquals(plan.rows, back.value.rows)
        assertEquals(plan.sidePhotos, back.value.sidePhotos)
        assertTrue(back.value.rows[1].takenOff)
    }

    @Test
    fun whatDoesNotReadBackCountsAsNotThere() {
        assertNull(OfflineCache.decode("", SavedPlan.serializer()))
        assertNull(OfflineCache.decode("not json", SavedPlan.serializer()))
        // Another version's document: the fields this one needs are missing.
        assertNull(OfflineCache.decode("""{"at":1,"value":{"rows":[]}}""", SavedPlan.serializer()))
        // A value cut off half way (a store that ran full).
        val whole = OfflineCache.encode(SavedPlan("zm", listOf(row("a", "2026-12-16"))), SavedPlan.serializer(), Instant.fromEpochMilliseconds(0))
        assertNull(OfflineCache.decode(whole.dropLast(20), SavedPlan.serializer()))
    }

    @Test
    fun aNewerVersionsExtraFieldsAreIgnored() {
        val raw = """{"at":5,"later":true,"value":{"canteenId":"zm","rows":[],"alsoLater":1}}"""
        assertEquals("zm", OfflineCache.decode(raw, SavedPlan.serializer())?.value?.canteenId)
    }

    // ─── a kept menu, shown on a later day ───

    @Test
    fun aSavedPlanIsShownByDayInItsSavedOrder() {
        val plan = planFromSaved(
            listOf(row("b", "2026-12-16"), row("a", "2026-12-16"), row("c", "2026-12-17")),
            today,
        )
        assertEquals(listOf(LocalDate(2026, 12, 16), LocalDate(2026, 12, 17)), plan.keys.toList())
        assertEquals(listOf("b", "a"), plan.getValue(today).map { it.id })
    }

    @Test
    fun daysThatHaveDroppedOutOfTheFeedsReachAreLeftOut() {
        // Saved two weeks ago: its oldest days are further back than the feed goes.
        val plan = planFromSaved(
            listOf(row("old", "2026-12-01"), row("edge", "2026-12-02"), row("now", "2026-12-16"), row("odd", "not a date")),
            today,
            pastDays = 14,
        )
        assertEquals(listOf("edge", "now"), plan.values.flatten().map { it.id })
    }

    @Test
    fun aSavedPlanFollowsTodaysRulesNotTheSavingDays() {
        // Saved on the evening of the 15th, when "dropped" was still on show as
        // part of a day that had just closed. A day later the same rules apply
        // as to a fresh download: what was sold out stays, a dropped row goes,
        // and today's correction from before opening stays hidden.
        val plan = planFromSaved(
            listOf(
                row("served", "2026-12-15"),
                row("soldOut", "2026-12-15", gone = true, duringService = true),
                row("dropped", "2026-12-15", gone = true),
                row("corrected", "2026-12-16", gone = true),
                row("planned", "2026-12-16"),
            ),
            today,
        )
        assertEquals(listOf("served", "soldOut"), plan.getValue(LocalDate(2026, 12, 15)).map { it.id })
        assertEquals(listOf("planned"), plan.getValue(today).map { it.id })
    }

    // ─── how long a menu counts as current ───

    @Test
    fun atLunchTheMenuIsAskedForAgainWithinMinutes() {
        val wednesdayNoon = LocalDateTime(2026, 12, 16, 12, 0)
        val wednesdayEvening = LocalDateTime(2026, 12, 16, 19, 0)
        assertTrue(ShelfLife.plan(wednesdayNoon) < 5.minutes)
        assertEquals(ShelfLife.plan, ShelfLife.plan(wednesdayEvening))
        assertTrue(ShelfLife.plan(wednesdayNoon) < ShelfLife.plan(wednesdayEvening))
    }

    @Test
    fun lunchTimeIsMondayToSaturdayAroundNoon() {
        assertFalse(isLunchTime(LocalDateTime(2026, 12, 16, 10, 29)))
        assertTrue(isLunchTime(LocalDateTime(2026, 12, 16, 10, 30)))
        assertTrue(isLunchTime(LocalDateTime(2026, 12, 16, 14, 59)))
        assertFalse(isLunchTime(LocalDateTime(2026, 12, 16, 15, 0)))
        // Saturday: Zentralmensa serves lunch. Sunday: nobody does.
        assertTrue(isLunchTime(LocalDateTime(2026, 12, 19, 12, 0)))
        assertFalse(isLunchTime(LocalDateTime(2026, 12, 20, 12, 0)))
    }

    // ─── the filter chips fill the row ───

    @Test
    fun chipsShareWhatIsLeftEqually() {
        // 300 px of room, 240 needed: 15 more for each.
        assertEquals(listOf(65, 105, 75, 55), shareWidth(listOf(50, 90, 60, 40), 300))
        // What doesn't divide goes to the last, so the row ends flush.
        assertEquals(listOf(65, 105, 75, 58), shareWidth(listOf(50, 90, 60, 40), 303))
        assertEquals(303, shareWidth(listOf(50, 90, 60, 40), 303).sum())
    }

    @Test
    fun chipsGiveUpTheSameShareWhenItIsTooNarrow() {
        val widths = shareWidth(listOf(50, 100, 50), 100)
        assertEquals(listOf(25, 50, 25), widths)
        assertEquals(emptyList(), shareWidth(emptyList(), 100))
    }

    // ─── the header that folds away while scrolling ───

    private fun fold() = HeaderFold().apply { topHeight = 100; pageHeight = 60 }

    @Test
    fun scrollingDownFoldsTheBarFirstThenThePagesControls() {
        val fold = fold()
        assertEquals(-70f, fold.scrollBy(-70f))
        assertEquals(70f, fold.topFolded)
        assertEquals(0f, fold.pageFolded)
        // Only what is left to fold is taken; the rest scrolls the list.
        assertEquals(-90f, fold.scrollBy(-200f))
        assertEquals(100f, fold.topFolded)
        assertEquals(60f, fold.pageFolded)
        assertEquals(0f, fold.scrollBy(-50f))
    }

    @Test
    fun scrollingBackUpBringsItOutAgainBeforeTheListMoves() {
        val fold = fold().apply { scrollBy(-160f) }
        assertEquals(40f, fold.scrollBy(40f))
        assertEquals(100f, fold.topFolded)
        assertEquals(20f, fold.pageFolded)
        assertEquals(120f, fold.scrollBy(500f))
        assertFalse(fold.isFolded)
        assertEquals(0f, fold.scrollBy(30f))
    }

    @Test
    fun aPageWithFewerControlsCannotBeFoldedFurtherThanItIs() {
        val fold = fold().apply { scrollBy(-160f) }
        // Swiped to a day without the service switch.
        fold.pageHeight = 30
        assertEquals(30f, fold.pageFolded)
        assertEquals(10f, fold.scrollBy(10f))
        assertEquals(20f, fold.pageFolded)
    }
}
