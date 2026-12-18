package com.lkaesberg.mensaapp

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VisibleOnFeedTest {
    private val today = LocalDate(2026, 12, 14)

    private fun row(
        id: String,
        day: String = "2026-12-14",
        gone: Boolean = false,
        duringService: Boolean = false,
        category: String = "Vegetarisch",
    ) =
        MealDate(
            id = id, mealId = id, canteenId = "zm", servedOn = day, category = category,
            deactivatedAt = if (gone) "2026-12-14T11:40:00Z" else null,
            removedDuringService = duringService,
        )

    private fun visible(vararg rows: MealDate) = visibleOnFeed(rows.toList(), today).map { it.id }

    @Test
    fun aDishSwappedDuringServiceStaysNextToItsReplacement() {
        // The Milchschnitzel was served, then the counter switched to the paprika.
        val shown = visibleOnFeed(listOf(row("milchschnitzel", gone = true, duringService = true), row("paprika")), today)
        assertEquals(listOf("milchschnitzel", "paprika"), shown.map { it.id })
        assertTrue(shown.first().takenOff)
        assertFalse(shown.last().takenOff)
    }

    @Test
    fun aCorrectionBeforeOpeningIsHidden() {
        assertEquals(listOf("paprika"), visible(row("milchschnitzel", gone = true), row("paprika")))
    }

    @Test
    fun aClosedDayStaysAsAMemento() {
        assertEquals(listOf("a", "b"), visible(row("a", gone = true), row("b", gone = true)))
    }

    @Test
    fun takenOffDishesOfOtherDaysStayInTheirDay() {
        assertEquals(
            listOf("yesterday-sold-out", "today"),
            visible(row("yesterday-sold-out", day = "2026-12-13", gone = true, duringService = true), row("today")),
        )
        assertEquals(listOf("today"), visible(row("yesterday-fixed", day = "2026-12-13", gone = true), row("today")))
    }

    @Test
    fun sidesAndDessertsTakenOffDuringServiceJustGo() {
        // Mensa am Turm, 17 Dec: the starch side went from rosemary potatoes to
        // fork spaghetti during lunch, and the dessert changed too.
        val shown = visibleOnFeed(
            listOf(
                row("tortelloni"),
                row("rosmarin", gone = true, duringService = true, category = "Stärkebeilage"),
                row("spaghetti", gone = true, duringService = true, category = "Stärkebeilage"),
                row("rote-bete", gone = true, duringService = true, category = "Salat"),
                row("gruetze", gone = true, duringService = true, category = "Dessert"),
                row("chiapudding", category = "Dessert"),
            ),
            today,
        )
        assertEquals(listOf("tortelloni", "chiapudding"), shown.map { it.id })
        assertFalse(row("rosmarin", gone = true, duringService = true, category = "Stärkebeilage").takenOff)
    }

    @Test
    fun aMainDishStaysNextToSidesThatWent() {
        assertEquals(
            listOf("milchschnitzel", "paprika"),
            visible(
                row("milchschnitzel", gone = true, duringService = true),
                row("paprika"),
                row("senf-kartoffeln", gone = true, duringService = true, category = "Stärkebeilage"),
            ),
        )
    }

    @Test
    fun theFlagAloneDoesNotMeanGone() {
        // Re-listed by upstream: active again, the stale flag doesn't matter.
        assertFalse(row("back", duringService = true).takenOff)
    }
}
