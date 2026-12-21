package com.lkaesberg.mensaapp

import com.lkaesberg.mensaapp.data.Occupancy
import com.lkaesberg.mensaapp.data.OccupancySlot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant

class OccupancyTest {
    private val canteen = "zentral"

    /** A Monday shaped like the Zentralmensa's in November 2026 (sales per quarter hour from 11:00). */
    private val monday = listOf(
        11 * 60 to 4.0, 11 * 60 + 15 to 2.0, 11 * 60 + 30 to 5.0,
        11 * 60 + 45 to 102.0, 12 * 60 to 99.0, 12 * 60 + 15 to 128.0, 12 * 60 + 30 to 140.0,
        12 * 60 + 45 to 128.0, 13 * 60 to 96.0, 13 * 60 + 15 to 106.0, 13 * 60 + 30 to 81.0,
        13 * 60 + 45 to 79.0, 14 * 60 to 85.0, 14 * 60 + 15 to 63.0, 14 * 60 + 30 to 45.0,
        14 * 60 + 45 to 13.0, 15 * 60 to 6.0,
    ).map { (minute, sales) -> OccupancySlot(canteen, 1, minute, sales, 6) }

    private fun snapshot(at: String, sales: Double) = CanteenOccupancy(canteen, at, salesCurrent = sales)

    @Test
    fun theDayStartsAndEndsWithItsBusiness() {
        val curve = Occupancy.dayCurve(monday, 1)
        // 11:00–11:30 and 15:00 sell next to nothing (the cafeteria counter): left out.
        assertEquals(11 * 60 + 45, curve.first().slotMinute)
        assertEquals(14 * 60 + 45, curve.last().slotMinute)
        assertEquals(emptyList(), Occupancy.dayCurve(monday, 7))
    }

    @Test
    fun aMissingQuarterHourIsFilledSoTheBarsStayEven() {
        val gappy = monday.filterNot { it.slotMinute == 13 * 60 }
        val curve = Occupancy.dayCurve(gappy, 1)
        assertEquals(0.0, curve.single { it.slotMinute == 13 * 60 }.avgSales)
        assertEquals(curve.size, (curve.last().slotMinute - curve.first().slotMinute) / 15 + 1)
    }

    @Test
    fun busiestWindowAndWhenItGetsQuieter() {
        val curve = Occupancy.dayCurve(monday, 1)
        val peak = Occupancy.peakWindow(curve)!!
        assertEquals("12:15", Occupancy.clock(peak.first))
        assertEquals("13:00", Occupancy.clock(peak.last + 1))
        // First quarter hour after the rush under 55 % of the busiest (140): 14:15 with 63.
        assertEquals("14:15", Occupancy.clock(Occupancy.quieterFrom(curve)!!))
    }

    @Test
    fun liveComparesTheLastQuarterHourWithTheUsualOne() {
        val now = Instant.parse("2026-11-23T11:40:00Z") // 12:40 in Göttingen; usual 140 per quarter hour
        fun live(vararg sales: Double) = Occupancy.live(
            // As PostgREST sends timestamptz.
            recent = sales.mapIndexed { i, v -> snapshot("2026-11-23T11:${30 + i * 5}:01.551+00:00", v) },
            slots = monday, now = now, dayOfWeek = 1, minuteOfDay = 12 * 60 + 40,
        )
        assertEquals(Occupancy.Level.AsUsual, live(45.0, 50.0, 40.0)?.level)    // 135
        assertEquals(Occupancy.Level.Quieter, live(25.0, 30.0, 20.0)?.level)    // 75
        assertEquals(Occupancy.Level.Busier, live(70.0, 60.0, 65.0)?.level)     // 195
    }

    @Test
    fun noLiveValueFromOldSnapshots() {
        // The sync stopped: the newest snapshot is weeks old.
        val stale = listOf(snapshot("2026-11-27T11:50:00Z", 60.0), snapshot("2026-11-27T11:55:00Z", 60.0))
        assertNull(
            Occupancy.live(stale, monday, Instant.parse("2026-12-21T11:40:00Z"), 1, 12 * 60 + 40),
        )
    }

    @Test
    fun noLiveValueWhileTheUsualDayIsTooQuietToCompare() {
        val now = Instant.parse("2026-11-23T13:55:00Z") // 14:55, usual 13
        val recent = listOf(snapshot("2026-11-23T13:45:00Z", 3.0), snapshot("2026-11-23T13:50:00Z", 4.0))
        assertNull(Occupancy.live(recent, monday, now, 1, 14 * 60 + 55))
    }
}
