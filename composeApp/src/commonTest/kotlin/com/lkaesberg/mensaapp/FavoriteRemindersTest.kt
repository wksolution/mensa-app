package com.lkaesberg.mensaapp

import com.lkaesberg.mensaapp.i18n.StringsDe
import com.lkaesberg.mensaapp.notifications.FavoriteReminder
import com.lkaesberg.mensaapp.notifications.favoriteNotification
import com.lkaesberg.mensaapp.notifications.planFavoriteDays
import com.lkaesberg.mensaapp.notifications.reminderKey
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FavoriteRemindersTest {
    private fun on(day: Int, hour: Int, minute: Int = 0) = LocalDateTime(LocalDate(2027, 1, day), LocalTime(hour, minute))
    private fun dish(day: Int, name: String = "Pommes", price: String? = "2,50 €", vararg canteens: String = arrayOf("Zentralmensa")) =
        FavoriteReminder(name, LocalDate(2027, 1, day), canteens.toMutableSet(), price)

    @Test
    fun eachDayGetsOneReminderAtTheChosenHour() {
        val plan = planFavoriteDays(listOf(dish(11), dish(11, "Tofu"), dish(14)), on(11, 8), hour = 9, sent = emptySet())
        assertEquals(listOf(on(11, 9), on(14, 9)), plan.map { it.at })
        assertEquals(2, plan.first().reminders.size)
    }

    @Test
    fun todayAfterTheHourGoesOutRightAwayOnce() {
        val plan = planFavoriteDays(listOf(dish(11), dish(12)), on(11, 14), hour = 9, sent = emptySet())
        assertNull(plan.first().at)
        assertEquals(on(12, 9), plan.last().at)
        val again = planFavoriteDays(listOf(dish(11), dish(12)), on(11, 15), hour = 9, sent = setOf(reminderKey(dish(11))))
        assertEquals(listOf(on(12, 9)), again.map { it.at })
    }

    @Test
    fun checkingNowSendsTodayButNotLaterDays() {
        val plan = planFavoriteDays(listOf(dish(11), dish(12)), on(11, 7), hour = 9, sent = emptySet(), sendNow = true)
        assertEquals(listOf(null, on(12, 9)), plan.map { it.at })
    }

    @Test
    fun pastDaysAreLeftOut() {
        assertTrue(planFavoriteDays(listOf(dish(8)), on(11, 8), hour = 9, sent = emptySet()).isEmpty())
    }

    @Test
    fun oneFavoriteShowsDishCanteenAndPrice() {
        val n = favoriteNotification(StringsDe, listOf(dish(11, "Pommes", "2,50 €", "Zentralmensa", "Mensa am Turm")))
        assertEquals("Dein Favorit heute", n.title)
        assertEquals("Pommes", n.text)
        assertEquals("Pommes\nZentralmensa, Mensa am Turm · 2,50 €", n.body)
    }

    @Test
    fun severalFavoritesAreListed() {
        val many = (1..7).map { dish(11, "Gericht $it", null) }
        val n = favoriteNotification(StringsDe, many)
        assertEquals("7 Favoriten heute", n.title)
        assertEquals("Gericht 1 · Zentralmensa", n.lines.first())
        assertEquals("+ 2 weitere", n.lines.last())
        assertEquals(6, n.lines.size)
    }
}
