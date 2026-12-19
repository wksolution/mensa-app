package com.lkaesberg.mensaapp

import com.lkaesberg.mensaapp.data.Locale
import com.lkaesberg.mensaapp.data.MealEnrichment
import com.lkaesberg.mensaapp.data.MenuStructure
import com.lkaesberg.mensaapp.data.UserRole
import com.lkaesberg.mensaapp.i18n.StringsDe
import com.lkaesberg.mensaapp.i18n.StringsEn
import com.lkaesberg.mensaapp.i18n.cleanEnglishTitle
import com.lkaesberg.mensaapp.i18n.roleLong
import com.lkaesberg.mensaapp.i18n.roleShort
import com.lkaesberg.mensaapp.ui.DietColors
import com.lkaesberg.mensaapp.ui.screens.relativeAgo
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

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

    @Test
    fun counterNamesInEnglish() {
        // Counter names as the Zentralmensa and Mensa am Turm sent them in December 2026.
        assertEquals("Vegetarian", MenuStructure.displayCategory("Vegetarisch Kombi Zentralmensa", Locale.En))
        assertEquals("Nds-Menu · Vegetarian", MenuStructure.displayCategory("Nds-Menü MaT Turm-Menü Vegetarisch Kombi", Locale.En))
        assertEquals("Nds-Menu · Natürlich Fit", MenuStructure.displayCategory("Nds-Menü Natürlich Fit HK ZM", Locale.En))
        assertEquals("Special Stew", MenuStructure.displayCategory("Spezial Eintopf", Locale.En))
        assertEquals("Green Special Sweet", MenuStructure.displayCategory("Green Spezial Süß", Locale.En))
        assertEquals("Starch side", MenuStructure.displayCategory("Stärkebeilage", Locale.En))
        assertEquals("Menu Pasture pork", MenuStructure.displayCategory("Menü ZM Strohschwein", Locale.En))
        assertEquals("Teppan Yaki", MenuStructure.displayCategory("Teppan Yaki Kombi", Locale.En))
        // German stays as it was.
        assertEquals("Nds-Menü · Vegetarisch", MenuStructure.displayCategory("Nds-Menü MaT Turm-Menü Vegetarisch Kombi"))
        assertEquals("Spezial Eintopf", MenuStructure.displayCategory("Spezial Eintopf", Locale.De))
    }

    @Test
    fun everyAllergenAndAdditiveHasAnEnglishName() {
        assertEquals(MealEnrichment.allergenLabels.keys, MealEnrichment.allergenLabelsEn.keys)
        assertEquals(MealEnrichment.additiveLabels.keys, MealEnrichment.additiveLabelsEn.keys)
        assertEquals("Wheat", MealEnrichment.allergenLabel("A.1", Locale.En))
        assertEquals("Weizen", MealEnrichment.allergenLabel("a.1", Locale.De))
        assertEquals("Sulfured", MealEnrichment.additiveLabel("5", Locale.En))
        assertEquals("99", MealEnrichment.additiveLabel("99", Locale.En))
    }

    @Test
    fun priceGroupsFollowTheLanguage() {
        assertEquals(listOf("Student", "Staff", "Guest"), UserRole.entries.map { StringsEn.roleShort(it) })
        assertEquals(listOf("Studi", "Bedi.", "Gast"), UserRole.entries.map { StringsDe.roleShort(it) })
        assertEquals("Studierend", StringsDe.roleLong(UserRole.Studierend))
        assertEquals(StringsDe.settingsLeadDayOptions.size, StringsEn.settingsLeadDayOptions.size)
    }

    @Test
    fun newInstallsStartInThePhonesLanguage() {
        assertEquals(Locale.De, Locale.forDevice("de"))
        assertEquals(Locale.De, Locale.forDevice("de-AT"))
        assertEquals(Locale.En, Locale.forDevice("en"))
        assertEquals(Locale.En, Locale.forDevice("fr"))
    }

    private fun meal(title: String, sides: List<String>, sidesEn: List<String>?, category: String = "Menü") = MealDate(
        id = title, mealId = title, canteenId = "zm", servedOn = "2026-12-10", category = category,
        meals = Meal(id = title, title = title, fullText = title, cleanTitle = title, sides = sides, sidesEn = sidesEn),
    )

    @Test
    fun sidesGetTheirEnglishNameByPosition() {
        // The Zentralmensa's breaded turkey breast on 10 December 2026.
        val day = listOf(
            meal(
                "Gebackenes Putenbrustschnitzel",
                listOf("Pfeffer Hollandaise", "Salzkartoffeln", "Sellerie-Möhrensalat oder Rucolasalat"),
                listOf("bellpepper cream sauce", "boiled potatoes", "celery carrot salad or rocket salad"),
            ),
            // Different lengths can't be lined up: these keep their German names.
            meal("Gemüsepfanne", listOf("knackiger Eisbergsalat mit Joghurtdressing"), listOf("iceberg lettuce", "yoghurt dressing")),
        )
        val names = MenuStructure.englishNames(day)
        assertEquals("boiled potatoes", names["salzkartoffeln"])
        assertEquals("celery carrot salad", names["sellerie-möhrensalat"])
        assertEquals("rocket salad", names["rucolasalat"])
        assertTrue("knackiger eisbergsalat mit joghurtdressing" !in names)
    }
}
