package com.lkaesberg.mensaapp.data

import com.lkaesberg.mensaapp.CanteenOccupancy
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * One quarter hour of a canteen's usual day, from the
 * `canteen_occupancy_profile` view: till sales in that quarter hour on an
 * average such weekday of the last six weeks.
 */
@Serializable
data class OccupancySlot(
    @SerialName("canteen_id") val canteenId: String,
    @SerialName("day_of_week") val dayOfWeek: Int, // ISO 1=Mon..7=Sun
    @SerialName("slot_minute") val slotMinute: Int, // 720 = 12:00–12:15, Göttingen time
    @SerialName("avg_sales") val avgSales: Double,
    val days: Int,
)

/**
 * How busy a canteen usually is, and whether it is busier than that right
 * now. The single five-minute snapshots swing too much to show on their own
 * (and the upstream's "weaker / stronger than usual" says "weaker" nine times
 * out of ten), so everything here is measured against the usual day.
 */
object Occupancy {
    const val SLOT_MINUTES = 15

    /** A quarter hour counts as open when it sees at least this share of the day's busiest one. */
    private const val OPEN_SHARE = 0.08

    /** Quarter hours this close to the busiest one make up "usually busiest". */
    private const val PEAK_SHARE = 0.85

    /** After the rush, it counts as quieter below this share of the busiest quarter hour. */
    private const val QUIET_SHARE = 0.55

    /** Live against usual: below [QUIETER] is quieter, above [BUSIER] busier, in between as usual. */
    private const val QUIETER = 0.75
    private const val BUSIER = 1.25

    /** How far back the live value looks: three five-minute snapshots. */
    private val LIVE_WINDOW = 16.minutes

    /**
     * The quarter hours of [dayOfWeek] from the first to the last that sees
     * any business, in order; empty when the canteen has no such day.
     */
    fun dayCurve(slots: List<OccupancySlot>, dayOfWeek: Int): List<OccupancySlot> {
        val day = slots.filter { it.dayOfWeek == dayOfWeek }.sortedBy { it.slotMinute }
        val peak = day.maxOfOrNull { it.avgSales } ?: return emptyList()
        if (peak <= 0.0) return emptyList()
        val first = day.indexOfFirst { it.avgSales >= peak * OPEN_SHARE }
        val last = day.indexOfLast { it.avgSales >= peak * OPEN_SHARE }
        // Fill gaps (a quarter hour no snapshot fell into) so the bars stay evenly spaced.
        val byMinute = day.associateBy { it.slotMinute }
        val template = day[first]
        return (day[first].slotMinute..day[last].slotMinute step SLOT_MINUTES).map { minute ->
            byMinute[minute] ?: template.copy(slotMinute = minute, avgSales = 0.0, days = 0)
        }
    }

    /** Weekdays (ISO) the canteen has a usual day for, in order. */
    fun days(slots: List<OccupancySlot>): List<Int> =
        slots.map { it.dayOfWeek }.distinct().sorted().filter { dayCurve(slots, it).isNotEmpty() }

    /** From when to when it is usually busiest, as minutes after midnight (end exclusive). */
    fun peakWindow(curve: List<OccupancySlot>): IntRange? {
        val peakIndex = curve.indices.maxByOrNull { curve[it].avgSales } ?: return null
        val limit = curve[peakIndex].avgSales * PEAK_SHARE
        var from = peakIndex
        while (from > 0 && curve[from - 1].avgSales >= limit) from--
        var to = peakIndex
        while (to < curve.lastIndex && curve[to + 1].avgSales >= limit) to++
        return curve[from].slotMinute until curve[to].slotMinute + SLOT_MINUTES
    }

    /**
     * The first quarter hour after the rush that is clearly quieter, as
     * minutes after midnight; null when it stays busy until closing.
     */
    fun quieterFrom(curve: List<OccupancySlot>): Int? {
        val peak = peakWindow(curve) ?: return null
        val busiest = curve.maxOf { it.avgSales }
        return curve.firstOrNull { it.slotMinute > peak.last && it.avgSales < busiest * QUIET_SHARE }?.slotMinute
    }

    enum class Level { Quieter, AsUsual, Busier }

    /** Right now against the usual day: [sales] and [usual] are till sales per quarter hour. */
    data class Live(val level: Level, val sales: Double, val usual: Double)

    /**
     * How busy it is now against the usual day, from the snapshots of the last
     * quarter hour. Null without fresh snapshots (closed, or the sync is
     * down), or where the usual day is too quiet to compare with (opening and
     * closing minutes).
     */
    fun live(
        recent: List<CanteenOccupancy>,
        slots: List<OccupancySlot>,
        now: Instant,
        dayOfWeek: Int,
        minuteOfDay: Int,
    ): Live? {
        val fresh = recent.filter {
            val at = runCatching { Instant.parse(it.observedAt) }.getOrNull() ?: return@filter false
            // A little ahead is the phone's clock running behind the server's.
            now - at in (-2).minutes..LIVE_WINDOW
        }
        if (fresh.size < 2) return null
        val curve = dayCurve(slots, dayOfWeek)
        val busiest = curve.maxOfOrNull { it.avgSales } ?: return null
        val slotMinute = minuteOfDay - minuteOfDay % SLOT_MINUTES
        val usual = curve.firstOrNull { it.slotMinute == slotMinute }?.avgSales ?: return null
        if (usual < busiest * OPEN_SHARE * 2) return null
        val sales = fresh.map { it.salesCurrent ?: 0.0 }.average() * (SLOT_MINUTES / 5)
        val ratio = sales / usual
        val level = when {
            ratio < QUIETER -> Level.Quieter
            ratio > BUSIER -> Level.Busier
            else -> Level.AsUsual
        }
        return Live(level, sales, usual)
    }

    /** "12:15" for 735. */
    fun clock(minuteOfDay: Int): String =
        "${(minuteOfDay / 60).toString().padStart(2, '0')}:${(minuteOfDay % 60).toString().padStart(2, '0')}"
}
