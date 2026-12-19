package com.lkaesberg.mensaapp

import com.lkaesberg.mensaapp.data.CanteenStaticData
import com.lkaesberg.mensaapp.data.MenuStructure
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import kotlin.time.Clock
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.todayIn

/**
 * The rows the feed shows. A row can be deactivated for three reasons, and
 * `deactivated_at` alone doesn't distinguish them:
 *
 *   • the canteen closed and upstream dropped the whole day — the plan should
 *     stay visible, greyed out via MealCard's deactivatedAt handling, instead
 *     of the feed going blank;
 *   • the dish was taken off while being served (sold out, swapped) — the sync
 *     flags it `removed_during_service`, and a main dish stays as "Nicht mehr
 *     da" ([MealDate.takenOff]); a side, salad or dessert just goes;
 *   • a counter was renamed, retired or corrected before opening while the
 *     rest of the day is still served (e.g. "Turm Vegan" → "Turm Vegan Kombi")
 *     — the stale row has to go, the API is the ground truth.
 *
 * A still-active row for today means upstream is publishing the day, so any
 * other deactivated sibling is a real removal. Only when the entire day is
 * deactivated do we keep the rows as a closed-canteen memento. Past and future
 * corrections stay filtered unconditionally.
 */
internal fun visibleOnFeed(rows: List<MealDate>, today: LocalDate): List<MealDate> {
    val todayStillServed = rows.any { md ->
        md.deactivatedAt == null && LocalDate.parse(md.servedOn) == today
    }
    return rows.filter { md ->
        md.deactivatedAt == null || md.takenOff ||
            (!todayStillServed && LocalDate.parse(md.servedOn) == today)
    }
}

/** How many days before today the feed can go back to. Older servings are in the dish archive. */
internal const val FEED_PAST_DAYS = 14

class MealsRepository(private val postgrest: Postgrest) {

    suspend fun getCanteens(): List<Canteen> = try {
        fetchCanteens()
    } catch (e: Throwable) {
        println("Error fetching canteens: ${e.message}")
        emptyList()
    }

    /**
     * Like [getCanteens] but throws, so the feed can tell "offline" from "nothing planned".
     * Only the Mensen the app knows ([CanteenStaticData]): the table also holds the cafés
     * that mensa-hours-sync adds, which have no menu.
     */
    suspend fun fetchCanteens(): List<Canteen> =
        postgrest["canteens"].select().decodeList<Canteen>()
            .filter { CanteenStaticData.matchFor(it.name) != null }

    suspend fun getMealsForCanteen(canteenId: String): Map<LocalDate, List<MealDate>> = try {
        fetchMealsForCanteen(canteenId)
    } catch (e: Throwable) {
        println("Error fetching meals for canteen $canteenId: ${e.message}")
        emptyMap()
    }

    /**
     * Like [getMealsForCanteen] but throws on network / server errors.
     * [pastDays] is how far back the plan starts: yesterday for everything that
     * looks ahead (reminders, other canteens), [FEED_PAST_DAYS] for the feed.
     */
    suspend fun fetchMealsForCanteen(canteenId: String, pastDays: Int = 1): Map<LocalDate, List<MealDate>> {
        val today = Clock.System.todayIn(TimeZone.currentSystemDefault())
        val since = today.minus(pastDays, DateTimeUnit.DAY)

        // Embed the meal information via a join. New schema columns
        // (clean_title, sides, allergens, additives, meal_period) decode
        // automatically thanks to nullable defaults in the data classes.
        val raw = postgrest["meal_dates"].select(columns = Columns.raw("*,meals(*)")) {
            filter {
                eq("canteen_id", canteenId)
                gte("served_on", since.toString())
            }
            order("served_on", Order.ASCENDING)
        }.decodeList<MealDate>()

        // Drop empty-title rows entirely — they're "Last Minute" placeholders
        // the API returns for unfilled category slots. The new scraper skips
        // them at parse time, but legacy rows linger in DB and surface as
        // weird greyed-out blank cards otherwise.
        val titled = raw.filter { md ->
            val title = md.meals?.cleanTitle?.ifBlank { null } ?: md.meals?.title
            // "Heute leider geschlossen" was stored as a dish before 2026-10-08.
            !title.isNullOrBlank() && !MenuStructure.isNonDish(title)
        }

        val visible = visibleOnFeed(titled, today)
        val order = MenuStructure.feedOrder(MenuStructure.staples(visible))
        return visible
            .groupBy { LocalDate.parse(it.servedOn) }
            // A dish taken off during service follows the ones still served.
            .mapValues { entry -> entry.value.sortedWith(order).sortedBy { it.takenOff } }
    }

    /**
     * Full history fetch — used by the dish-stats and all-meals-archive screens.
     * Bounded by [sinceDays] so we don't pull the entire DB; the design defaults
     * to a 90-day window for stats.
     */
    suspend fun getMealsHistory(canteenId: String, sinceDays: Int = 90): List<MealDate> = try {
        fetchMealsHistory(canteenId, sinceDays)
    } catch (e: Throwable) {
        println("Error fetching meal history for canteen $canteenId: ${e.message}")
        emptyList()
    }

    /** Like [getMealsHistory] but throws, so the caller can tell "no answer" from "never served". */
    suspend fun fetchMealsHistory(canteenId: String, sinceDays: Int = 90): List<MealDate> {
        val today = Clock.System.todayIn(TimeZone.currentSystemDefault())
        val since = today.minus(sinceDays, DateTimeUnit.DAY)

        // History == *strictly past* offerings. We exclude today and the
        // future for two reasons: future-scheduled rows (the long-mode
        // scraper pulls 30+ days ahead) would surface as the most-recent
        // occurrence; and today's own offerings shouldn't read as "zuletzt:
        // heute" everywhere — that's not history, it's now. The user is
        // looking at the archive for historical context, and "zuletzt vor
        // 2 Wochen" is the useful signal even if the dish happens to also
        // be on today's plan.
        val raw = postgrest["meal_dates"].select(columns = Columns.raw("*,meals(*)")) {
            filter {
                eq("canteen_id", canteenId)
                gte("served_on", since.toString())
                lt("served_on", today.toString())
            }
            order("served_on", Order.DESCENDING)
        }.decodeList<MealDate>()

        // Anything taken off during service was still served that day, sides too.
        return raw.filter {
            (it.deactivatedAt == null || it.removedDuringService) && !MenuStructure.isNonDish(it.meals?.title.orEmpty())
        }
    }

    /**
     * Per-canteen prices from the `canteen_prices` table introduced by the
     * 2026-05-03 migration. Returns an empty list if the table is not present
     * (older DB) or no prices have been scraped.
     */
    /** Throws when there is no answer; an empty list is an answer (the dishes carry their own prices). */
    suspend fun fetchCanteenPrices(canteenId: String): List<CanteenPrice> =
        postgrest["canteen_prices"].select {
            filter { eq("canteen_id", canteenId) }
        }.decodeList<CanteenPrice>()

    suspend fun getCanteenPrices(canteenId: String): List<CanteenPrice> = try {
        fetchCanteenPrices(canteenId)
    } catch (e: Throwable) {
        println("Error fetching prices for canteen $canteenId: ${e.message}")
        emptyList()
    }

    /**
     * Weekly opening-hours pattern, populated by the 2026-05-05 API
     * migration. One row per (canteen, ISO weekday). Open/close times are
     * null on closed days. Empty list when the migration hasn't run.
     */
    suspend fun getCanteenHours(): List<CanteenHours> = try {
        fetchCanteenHours()
    } catch (e: Throwable) {
        println("Error fetching canteen hours: ${e.message}")
        emptyList()
    }

    /** Like [getCanteenHours] but throws when there is no answer. */
    suspend fun fetchCanteenHours(): List<CanteenHours> =
        postgrest["canteen_hours"].select().decodeList<CanteenHours>()

    /** Like [getOccupancyLatest] but throws when there is no answer. */
    suspend fun fetchOccupancyLatest(): List<CanteenOccupancy> =
        postgrest["canteen_occupancy_latest"].select().decodeList<CanteenOccupancy>()

    /**
     * Latest occupancy snapshot per canteen from the `canteen_occupancy_latest`
     * view. Empty list outside opening hours or before the first sync.
     */
    suspend fun getOccupancyLatest(): List<CanteenOccupancy> = try {
        fetchOccupancyLatest()
    } catch (e: Throwable) {
        println("Error fetching occupancy: ${e.message}")
        emptyList()
    }

    /**
     * Time-series of occupancy snapshots for a single canteen on a single day.
     * Pulls every row the 30-minute cron has logged for that day, ordered
     * chronologically. Empty list before the first sync or on closed days.
     */
    suspend fun getOccupancyForDay(canteenId: String, day: LocalDate): List<CanteenOccupancy> = try {
        val tz = TimeZone.currentSystemDefault()
        val start = day.atStartOfDayIn(tz).toString()
        val end = day.plus(DatePeriod(days = 1)).atStartOfDayIn(tz).toString()
        postgrest["canteen_occupancy"].select {
            filter {
                eq("canteen_id", canteenId)
                gte("observed_at", start)
                lt("observed_at", end)
            }
            order("observed_at", Order.ASCENDING)
        }.decodeList<CanteenOccupancy>()
    } catch (e: Throwable) {
        println("Error fetching occupancy history for canteen $canteenId: ${e.message}")
        emptyList()
    }
}
