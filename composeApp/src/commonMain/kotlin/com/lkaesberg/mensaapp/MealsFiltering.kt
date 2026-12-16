package com.lkaesberg.mensaapp

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.plus

/**
 * Pasta/Teppan-Yaki style "choose your sauce" meals carry a `fleisch` icon
 * for the bolognese option even though they're served as a sauce-on-pasta
 * choice. Treat them as eligible for vegetarian filters.
 */
internal fun isSauceChoiceMeal(mealDate: MealDate): Boolean {
    val title = mealDate.meals?.title?.lowercase() ?: ""
    val fullText = mealDate.meals?.fullText?.lowercase() ?: ""
    val category = mealDate.category.lowercase()
    return title.contains("pastabuffet")
        || category.contains("teppan yaki")
        || fullText.contains("teppan yaki")
}

internal fun mealMatchesDietaryFilters(mealDate: MealDate, selectedDietaryFilters: Set<String>): Boolean {
    if (selectedDietaryFilters.isEmpty()) return true
    val mealIcons = mealDate.meals?.icons?.map { it.lowercase() } ?: emptyList()
    return selectedDietaryFilters.any { filter ->
        when {
            filter == "vegetarisch" && (mealIcons.contains("vegetarisch") || mealIcons.contains("vegan") || isSauceChoiceMeal(mealDate)) -> true
            filter == "fleisch" && (mealIcons.contains("fleisch") || mealIcons.contains("strohschwein") || mealIcons.contains("leinetalerrind")) -> true
            else -> mealIcons.contains(filter)
        }
    }
}

/** Standard German Mittagstisch cutoff that splits the day into lunch and afternoon. */
internal val LUNCH_CUTOFF = LocalTime(14, 30)

/**
 * Only Zentralmensa serves an afternoon menu, and only on days it stays open
 * past the lunch cutoff. Everywhere else closes at 14:30 or earlier, so the
 * upstream never ships "Nachmittagsangebot" rows for them anyway and we hide
 * the whole section.
 *
 * [close] is the canteen's closing time on the meals' day. It decides when
 * known: dishes served all day (`mittag == 2`) are on the plan of a day that
 * ends at 14:30 too (Friday, the lecture-free weeks), where they used to form
 * an afternoon section "14:30 – 14:30". Without it the weekday has to do:
 * Saturday is lunch-only.
 */
internal fun shouldHideAfternoonMealsForCanteenOnDate(
    canteen: Canteen?,
    meals: List<MealDate>,
    close: LocalTime? = null,
): Boolean {
    if (canteen?.name?.trim()?.lowercase() != "zentralmensa") return true
    if (close != null) return close <= LUNCH_CUTOFF
    val servedOn = meals.firstOrNull()?.servedOn ?: return false
    val dayOfWeek = runCatching { LocalDate.parse(servedOn).dayOfWeek }.getOrNull() ?: return false
    return dayOfWeek == DayOfWeek.SATURDAY
}

/**
 * Split a day's meals into lunch + afternoon buckets.
 *
 * Primary signal is the upstream `<mittag>` integer (`MealDate.mittag`):
 *  - `0` → lunch only (the default for everything at non-Zentralmensa
 *          canteens, plus the proper Menü dishes at Zentralmensa).
 *  - `1` → afternoon only (rare; e.g. an Aktion exclusive to the
 *          Nachmittag service).
 *  - `2` → served all day — surface in both buckets.
 *
 * Legacy rows scraped before the 2026-05-07 migration have `mittag == null`;
 * fall back to the `note` heuristic for those:
 *  - note contains "nachmittag" → afternoon only.
 *  - note is blank              → both buckets.
 *  - any other note             → lunch only.
 *
 * When [hideAfternoon] is set (every canteen except Zentralmensa, plus
 * Zentralmensa on Saturday) the afternoon bucket stays empty regardless.
 */
internal data class PeriodBuckets(val lunch: List<MealDate>, val afternoon: List<MealDate>)

internal fun separateMealsByPeriod(meals: List<MealDate>, hideAfternoon: Boolean): PeriodBuckets {
    val lunch = mutableListOf<MealDate>()
    val afternoon = mutableListOf<MealDate>()
    meals.forEach { meal ->
        val (toLunch, toAfternoon) = when (meal.mittag) {
            0 -> true to false
            1 -> false to true
            2 -> true to true
            else -> {
                // Legacy fallback — pre-2026-05-07 rows with no mittag value.
                val note = meal.note?.lowercase().orEmpty()
                when {
                    "nachmittag" in note -> false to true
                    note.isBlank() -> true to true
                    else -> true to false
                }
            }
        }
        if (toLunch) lunch.add(meal)
        if (toAfternoon && !hideAfternoon) afternoon.add(meal)
    }
    return PeriodBuckets(lunch.toList(), afternoon.toList())
}

/** The two services of a day the feed can show. */
internal enum class MealPeriod { Lunch, Afternoon }

/**
 * When a service runs on a day that opens at [open] and closes at [close]:
 * lunch up to the cutoff, the afternoon from it. A day without an afternoon
 * service is one long lunch (Bistro HAWK runs 07:45–14:45; capping it at 14:30
 * would mislead). Null when the service has no time that day, so nothing ever
 * reads "14:30 – 14:30".
 */
internal fun periodHours(
    period: MealPeriod,
    open: LocalTime,
    close: LocalTime,
    hasAfternoon: Boolean,
): Pair<LocalTime, LocalTime>? {
    val (start, end) = when (period) {
        MealPeriod.Lunch -> open to (if (hasAfternoon && close > LUNCH_CUTOFF) LUNCH_CUTOFF else close)
        MealPeriod.Afternoon -> maxOf(open, LUNCH_CUTOFF) to close
    }
    return if (end > start) start to end else null
}

/** The service a day opens on: the afternoon once today's lunch is over, lunch on any other day. */
internal fun defaultPeriod(isToday: Boolean, now: LocalTime): MealPeriod =
    if (isToday && now >= LUNCH_CUTOFF) MealPeriod.Afternoon else MealPeriod.Lunch

/**
 * The days the feed walks through: every day with a plan from [first] on, and
 * today, which stays as the anchor even when nothing is served. Days without
 * a plan (Sundays, holidays, the Christmas break) are left out, so neither the
 * date strip nor a swipe stops on them. Until a plan is there, today and the
 * days after it stand in ([placeholderDays] in all).
 */
internal fun feedDays(
    today: LocalDate,
    daysWithPlan: Set<LocalDate>,
    first: LocalDate,
    placeholderDays: Int = 6,
): List<LocalDate> {
    if (daysWithPlan.isEmpty()) return List(placeholderDays) { today.plus(it, DateTimeUnit.DAY) }
    return (daysWithPlan.filter { it >= first } + today).distinct().sorted()
}

/**
 * Where [day] sits in [days]; for a day that isn't one of them the next one
 * after it, and the last one when there is none. Keeps the day in view when
 * the list changes under it (the plan arriving, a day dropping out).
 */
/**
 * Whether [day]'s chip in the date strip has to name its month: the strip
 * jumped a closed stretch (longer than a weekend) from [previous] into another
 * month, as from the Saturday before Christmas to a Monday in January. Without
 * it "19" followed by "11" reads as going backwards.
 */
internal fun monthNeedsSaying(previous: LocalDate?, day: LocalDate): Boolean {
    if (previous == null) return false
    val jumped = day.toEpochDays() - previous.toEpochDays() > 3
    return jumped && (day.month != previous.month || day.year != previous.year)
}

internal fun indexAtOrAfter(days: List<LocalDate>, day: LocalDate): Int {
    val i = days.indexOfFirst { it >= day }
    return if (i >= 0) i else (days.size - 1).coerceAtLeast(0)
}

