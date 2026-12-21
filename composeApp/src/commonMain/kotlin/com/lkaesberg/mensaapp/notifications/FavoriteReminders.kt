package com.lkaesberg.mensaapp.notifications

import com.lkaesberg.mensaapp.Canteen
import com.lkaesberg.mensaapp.MealsRepository
import com.lkaesberg.mensaapp.containsFavorite
import com.lkaesberg.mensaapp.data.CanteenStaticData
import com.lkaesberg.mensaapp.data.MealEnrichment
import com.lkaesberg.mensaapp.data.PriceResolver
import com.lkaesberg.mensaapp.data.UserRole
import com.lkaesberg.mensaapp.i18n.Strings
import com.lkaesberg.mensaapp.normalizeFavoriteKey
import com.russhwolf.settings.Settings
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.plus

/** A starred dish on the plan: which day, in which canteens, and its price for the user's group. */
data class FavoriteReminder(
    val dish: String,
    val date: LocalDate,
    val canteens: MutableSet<String>,
    var price: String? = null,
)

/** Settings key of the reminders already posted ("date|dish|today" per line). */
const val SENT_REMINDERS_KEY = "notif_sent_reminders"

/**
 * The starred dishes on the plan from [from] to [from] + [lastDay] days, one
 * per dish and day, in the canteens the app shows (minus hidden ones, or only
 * the home canteen when "Nur Stamm-Mensa" is on). Throws when the menu can't
 * be fetched, so callers can tell "offline" from "none".
 */
suspend fun findFavoriteReminders(
    repo: MealsRepository,
    settings: Settings,
    favorites: Set<String>,
    from: LocalDate,
    lastDay: Int = 0,
): List<FavoriteReminder> {
    val onlyHomeCanteen = settings.getBoolean("notif_only_home", false)
    val activeSlug = settings.stringOrNull("selected_canteen_slug")
    val disabledCanteenIds = settings.stringOrNull("disabled_canteens")
        ?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet().orEmpty()
    val role = UserRole.fromKey(settings.stringOrNull(UserRole.SETTINGS_KEY))

    // Same canteen set the app shows (no cafés), minus the ones the user hid.
    val canteens = repo.fetchCanteens()
        .filter { it.id !in disabledCanteenIds }
        .filter { c -> CanteenStaticData.matchFor(c.name)?.let { !onlyHomeCanteen || it.slug == activeSlug } ?: false }

    val window = (0..lastDay).map { from.plus(it, DateTimeUnit.DAY) }.toSet()
    val byDishAndDay = linkedMapOf<String, FavoriteReminder>()
    for (canteen: Canteen in canteens) {
        val info = CanteenStaticData.matchFor(canteen.name)
        val mealsByDate = repo.fetchMealsForCanteen(canteen.id)
        for ((date, meals) in mealsByDate) {
            if (date !in window) continue
            for (md in meals) {
                // Rows kept only as a closed-day memento aren't being served.
                if (md.deactivatedAt != null) continue
                // Same key the star in the app stores (allergen codes stripped).
                val dish = MealEnrichment.enrich(md).cleanTitle.ifBlank { md.meals?.title.orEmpty() }
                if (dish.isBlank()) continue
                if (!favorites.containsFavorite(dish) && !favorites.containsFavorite(md.meals?.title.orEmpty())) continue
                val reminder = byDishAndDay.getOrPut("$date|${normalizeFavoriteKey(dish)}") { FavoriteReminder(dish, date, linkedSetOf()) }
                reminder.canteens += canteen.name
                if (reminder.price == null) {
                    reminder.price = PriceResolver.forMealDate(md, info)?.textFor(role)?.takeIf { it.isNotBlank() }
                }
            }
        }
    }
    return byDishAndDay.values.sortedBy { it.date }
}

/** The key a reminder is remembered under once posted. */
fun reminderKey(r: FavoriteReminder): String = "${r.date}|${normalizeFavoriteKey(r.dish)}|today"

/**
 * What a day's reminder says. [text] is the one line shown collapsed,
 * [lines] the expanded body, one entry per line.
 */
data class FavoriteNotification(val title: String, val text: String, val lines: List<String>) {
    val body: String get() = lines.joinToString("\n")
}

/**
 * One notification for the day. The title says what it is ("Dein Favorit
 * heute", "3 Favoriten heute"); the dish names go in the body, where long
 * German names aren't cut off: the dish, then "Zentralmensa · 3,85 €", or
 * one line per dish when there are several.
 */
fun favoriteNotification(s: Strings, reminders: List<FavoriteReminder>): FavoriteNotification {
    fun details(r: FavoriteReminder) = listOfNotNull(r.canteens.joinToString(", "), r.price).joinToString(" · ")
    val n = s.notification
    if (reminders.size == 1) {
        val r = reminders.single()
        return FavoriteNotification(n.oneTitle, r.dish, listOf(r.dish, details(r)))
    }
    val shown = reminders.take(MAX_LINES)
    val lines = shown.map { "${it.dish} · ${details(it)}" } +
        listOfNotNull((reminders.size - shown.size).takeIf { it > 0 }?.let(n.andMore))
    return FavoriteNotification(n.manyTitle(reminders.size), reminders.joinToString(", ") { it.dish }, lines)
}

/** A made-up reminder showing what a real one looks like. */
fun sampleFavoriteNotification(s: Strings, today: LocalDate): FavoriteNotification =
    favoriteNotification(s, listOf(FavoriteReminder(s.notification.sampleDish, today, mutableSetOf("Zentralmensa"), s.notification.samplePrice)))

private const val MAX_LINES = 5

/** One day's reminder to hand to the system: [at] null means right away. */
data class PlannedDay(val date: LocalDate, val reminders: List<FavoriteReminder>, val at: LocalDateTime?)

/**
 * For systems that schedule reminders ahead (iOS): one notification per day
 * with favourites, at [hour] on that day. Today's goes out right away when the
 * hour has passed (or [sendNow]), unless every dish in it was already sent.
 */
fun planFavoriteDays(
    reminders: List<FavoriteReminder>,
    now: LocalDateTime,
    hour: Int,
    sent: Set<String>,
    sendNow: Boolean = false,
): List<PlannedDay> = reminders
    .filter { it.date >= now.date }
    .groupBy { it.date }
    .entries
    .sortedBy { it.key }
    .mapNotNull { (date, onDay) ->
        if (onDay.all { reminderKey(it) in sent }) return@mapNotNull null
        val at = LocalDateTime(date, LocalTime(hour, 0))
        val later = date > now.date || (at > now && !sendNow)
        PlannedDay(date, onDay, if (later) at else null)
    }

private fun Settings.stringOrNull(key: String): String? = if (hasKey(key)) getString(key, "") else null
