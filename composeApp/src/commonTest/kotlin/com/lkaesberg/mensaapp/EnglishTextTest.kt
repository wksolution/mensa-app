package com.lkaesberg.mensaapp

import com.lkaesberg.mensaapp.i18n.StringsDe
import com.lkaesberg.mensaapp.i18n.StringsEn
import com.lkaesberg.mensaapp.i18n.cleanEnglishTitle
import com.lkaesberg.mensaapp.ui.DietColors
import com.lkaesberg.mensaapp.ui.screens.relativeAgo
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

/** What English users see where the app used to show German or raw upstream text. */
class EnglishTextTest {
    private val today = LocalDate(2026, 12, 19)

    @Test
    fun englishScreensGetEnglishDates() {
        assertEquals("today", relativeAgo(today, today, StringsEn))
        assertEquals("yesterday", relativeAgo(today, LocalDate(2026, 12, 18), StringsEn))
        assertEquals("3 days ago", relativeAgo(today, LocalDate(2026, 12, 16), StringsEn))
        assertEquals("1 week ago", relativeAgo(today, LocalDate(2026, 12, 10), StringsEn))
        assertEquals("2 months ago", relativeAgo(today, LocalDate(2026, 10, 1), StringsEn))
        assertEquals("soon", relativeAgo(today, LocalDate(2027, 1, 11), StringsEn))
    }

    @Test
    fun germanStaysAsItWas() {
        assertEquals("heute", relativeAgo(today, today))
        assertEquals("vor 1 Woche", relativeAgo(today, LocalDate(2026, 12, 10), StringsDe))
        assertEquals("vor 3 Wochen", relativeAgo(today, LocalDate(2026, 11, 28)))
        assertEquals("vor 1 Monat", relativeAgo(today, LocalDate(2026, 11, 10)))
        assertEquals("demnächst", relativeAgo(today, LocalDate(2027, 1, 11)))
    }

    @Test
    fun oneFavouriteIsSingularInGerman() {
        assertEquals("1 Favorit kommt!", StringsDe.favsArrivingSoon(1))
        assertEquals("2 Favoriten kommen!", StringsDe.favsArrivingSoon(2))
    }

    @Test
    fun englishTitlesLoseTheirCodes() {
        // As upstream sent them for the Zentralmensa on 2026-12-19.
        assertEquals("Whole grain spaghetti", cleanEnglishTitle("whole grain spaghetti (a.1,a)"))
        assertEquals("Potato soup with root vegetables and cream", cleanEnglishTitle("potato soup with root vegetables and cream (3,5,g,i,l)"))
        assertEquals("CampusCurry fried sausage from pork", cleanEnglishTitle("CampusCurry fried sausage from pork"))
    }

    @Test
    fun dietLabelsFollowTheLanguage() {
        assertEquals("Vegetarian", DietColors.longLabel("vegetarisch", StringsEn))
        assertEquals("Meat", DietColors.longLabel("Fleisch", StringsEn))
        assertEquals("Vegetarisch", DietColors.longLabel("vegetarisch"))
        assertEquals("Leinetaler Rind", DietColors.longLabel("leinetalerrind"))
    }
}
