package com.lkaesberg.mensaapp

import com.russhwolf.settings.Settings
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.minus
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * How long a download counts as current. Inside that time the app shows what
 * it has and doesn't ask the server again; pulling the menu down always does.
 *
 * The open feed looks every [check]. What should be renewed at such a look is
 * given a little less than a multiple of it: measured from when the answer
 * came in, "five minutes" would still be a second short at the next look.
 */
internal object ShelfLife {
    /** The menu outside lunch: it changes a few times a day. Renewed at every third look. */
    val plan: Duration = 14.minutes
    /**
     * The menu while lunch is served: dishes run out and others take their
     * place, and the server looks every five minutes. Short enough that
     * opening the app asks again, long enough not to ask twice in a row.
     */
    val planAtLunch: Duration = 2.minutes
    /** The menu's shelf life at [now], Göttingen time. */
    fun plan(now: LocalDateTime): Duration = if (isLunchTime(now)) planAtLunch else plan
    /** How often the open feed checks whether something has passed its shelf life. */
    val check: Duration = 5.minutes
    /** How busy it is. Renewed at every look. */
    val occupancy: Duration = 4.minutes
    /** Past servings, for a dish's page and the statistics. */
    val history: Duration = 29.minutes
    /** Canteens, opening hours and price lists change a few times a year. */
    val basics: Duration = 12.hours
}

/**
 * Whether lunch is being served or about to be, at any of the canteens
 * (Monday to Saturday; the earliest opens at 11:00, the last lunch ends 14:30).
 * The half hours around it are in, since that is when the plan gets its edits.
 */
internal fun isLunchTime(now: LocalDateTime): Boolean =
    now.dayOfWeek != DayOfWeek.SUNDAY && now.time >= LocalTime(10, 30) && now.time < LocalTime(15, 0)

/** A download and when it was made. */
internal class Saved<T>(val at: Instant, val value: T)

/** The menu of one canteen as it is kept on the device. */
@Serializable
internal class SavedPlan(
    val canteenId: String,
    val rows: List<MealDate>,
    val sidePhotos: Map<String, List<String>> = emptyMap(),
)

/**
 * What the app last downloaded, kept on the device: it opens with the menu it
 * showed last instead of an empty screen, and only goes to the server for
 * what has passed its [ShelfLife].
 *
 * One JSON document per kind with the time it was saved. Whatever doesn't
 * read back (another app version's format, a cut-off value) counts as not there.
 */
internal class OfflineCache(private val store: Settings) {

    // Reading and writing half a megabyte stays off the thread that draws.

    suspend fun <T> read(key: String, serializer: KSerializer<T>): Saved<T>? = withContext(Dispatchers.Default) {
        runCatching { store.getStringOrNull(PREFIX + key) }.getOrNull()?.let { decode(it, serializer) }
    }

    suspend fun <T> write(key: String, serializer: KSerializer<T>, value: T, at: Instant = Clock.System.now()) {
        withContext(Dispatchers.Default) {
            // A full store (the browser's quota) only means nothing is kept this time.
            runCatching { store.putString(PREFIX + key, encode(value, serializer, at)) }
        }
    }

    companion object {
        /** Bump when a stored document changes in a way the old one can't be read as. */
        private const val PREFIX = "cache_v1_"

        const val CANTEENS = "canteens"
        const val HOURS = "hours"
        const val OCCUPANCY_PROFILE = "occupancy_profile"
        const val PLAN = "plan"
        fun prices(canteenId: String) = "prices_$canteenId"

        private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

        @Serializable
        private class Envelope<T>(val at: Long, val value: T)

        fun <T> encode(value: T, serializer: KSerializer<T>, at: Instant): String =
            json.encodeToString(Envelope.serializer(serializer), Envelope(at.toEpochMilliseconds(), value))

        fun <T> decode(raw: String, serializer: KSerializer<T>): Saved<T>? =
            runCatching { json.decodeFromString(Envelope.serializer(serializer), raw) }.getOrNull()
                ?.let { Saved(Instant.fromEpochMilliseconds(it.at), it.value) }
    }
}

/**
 * A kept menu as the feed shows it on [today]: by day, without the days that
 * have meanwhile dropped out of the feed's reach, and with [visibleOnFeed]
 * applied for today (the rows were filtered for the day they were saved on).
 * The order within a day is the saved one.
 */
internal fun planFromSaved(rows: List<MealDate>, today: LocalDate, pastDays: Int = FEED_PAST_DAYS): Map<LocalDate, List<MealDate>> {
    val first = today.minus(pastDays, DateTimeUnit.DAY)
    val inReach = rows.filter { md -> runCatching { LocalDate.parse(md.servedOn) >= first }.getOrDefault(false) }
    return visibleOnFeed(inReach, today).groupBy { LocalDate.parse(it.servedOn) }
}
