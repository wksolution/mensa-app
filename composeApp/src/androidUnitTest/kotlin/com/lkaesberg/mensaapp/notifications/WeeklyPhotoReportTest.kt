package com.lkaesberg.mensaapp.notifications

import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlin.test.Test
import kotlin.test.assertEquals

class WeeklyPhotoReportTest {
    private val berlin = TimeZone.of("Europe/Berlin")
    private fun at(s: String) = LocalDateTime.parse(s).toInstant(berlin)

    @Test
    fun nextSundayEvening() {
        // Wednesday → the coming Sunday 18:00.
        assertEquals(at("2026-12-27T18:00").toEpochMilliseconds(), WeeklyPhotoReport.nextSundayAt(18, at("2026-12-23T10:00"), berlin))
        // Sunday before 18:00 → today; after → next week.
        assertEquals(at("2026-12-20T18:00").toEpochMilliseconds(), WeeklyPhotoReport.nextSundayAt(18, at("2026-12-20T12:00"), berlin))
        assertEquals(at("2026-12-27T18:00").toEpochMilliseconds(), WeeklyPhotoReport.nextSundayAt(18, at("2026-12-20T19:00"), berlin))
    }
}
