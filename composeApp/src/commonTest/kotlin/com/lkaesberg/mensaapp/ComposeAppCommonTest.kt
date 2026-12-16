package com.lkaesberg.mensaapp

import com.lkaesberg.mensaapp.data.CanteenInfo
import com.lkaesberg.mensaapp.data.FallbackPrice
import com.lkaesberg.mensaapp.data.Locale
import com.lkaesberg.mensaapp.data.MealEnrichment
import com.lkaesberg.mensaapp.data.PriceResolver
import com.lkaesberg.mensaapp.i18n.titleFor
import com.lkaesberg.mensaapp.i18n.sidesFor
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ComposeAppCommonTest {

    @Test
    fun mealEnrichment_usesCleanTitleWhenPresent() {
        val meal = Meal(
            id = "1",
            title = "Spätzlepfanne (a.1, c, g)",
            fullText = "Spätzlepfanne (a.1, c, g) mit Röstzwiebeln und Salat",
            cleanTitle = "Spätzlepfanne",
            sides = listOf("Röstzwiebeln", "Salat"),
        )
        val enriched = MealEnrichment.enrich(meal)
        assertEquals("Spätzlepfanne", enriched.cleanTitle)
        assertEquals(listOf("Röstzwiebeln", "Salat"), enriched.sides)
    }

    @Test
    fun mealEnrichment_stripsAllergenCodesWhenCleanTitleMissing() {
        val meal = Meal(
            id = "1",
            title = "Hähnchenbrust (a.1, g) mit Pommes",
            fullText = "Hähnchenbrust (a.1, g) mit Pommes und Salat (c)",
        )
        val enriched = MealEnrichment.enrich(meal)
        assertFalse(enriched.cleanTitle.contains("(a.1"))
        assertTrue(enriched.cleanTitle.contains("Hähnchenbrust"))
    }

    @Test
    fun mealEnrichment_dropsAllergenFragmentsLeakedIntoSides() {
        val meal = Meal(
            id = "1",
            title = "Gebratenes Strohschweinschnitzel",
            fullText = "Gebratenes Strohschweinschnitzel Champignonrahmsauce, Zitronenecke, Kräuterkartoffeln, Leipziger Allerlei (Fleisch, a, a.1, c, g, i, 3)",
            cleanTitle = "Gebratenes Strohschweinschnitzel",
            sides = listOf(
                "Champignonrahmsauce", "Zitronenecke", "Kräuterkartoffeln",
                "Leipziger Allerlei", "(Fleisch", "a", "a.1", "c", "g", "i", "3)",
            ),
        )
        val enriched = MealEnrichment.enrich(meal)
        assertEquals(
            listOf("Champignonrahmsauce", "Zitronenecke", "Kräuterkartoffeln", "Leipziger Allerlei"),
            enriched.sides,
        )
    }


    @Test
    fun example() {
        assertEquals(3, 1 + 2)
    }

    @Test
    fun shouldHideAfternoonMealsForCanteenOnDate_hidesForZentralmensaOnSaturday() {
        assertTrue(
            shouldHideAfternoonMealsForCanteenOnDate(
                canteen = Canteen(id = "1", name = "Zentralmensa"),
                meals = listOf(sampleMealDate(servedOn = "2026-04-18"))
            )
        )
    }

    @Test
    fun shouldHideAfternoonMealsForCanteenOnDate_doesNotHideForZentralmensaOnWeekday() {
        assertFalse(
            shouldHideAfternoonMealsForCanteenOnDate(
                canteen = Canteen(id = "1", name = "Zentralmensa"),
                meals = listOf(sampleMealDate(servedOn = "2026-04-20"))
            )
        )
    }

    @Test
    fun shouldHideAfternoonMealsForCanteenOnDate_hidesForNonZentralmensaCanteens() {
        // Only Zentralmensa has an afternoon menu — every other canteen
        // closes at 14:30, so the section is always hidden for them.
        assertTrue(
            shouldHideAfternoonMealsForCanteenOnDate(
                canteen = Canteen(id = "2", name = "CGiN"),
                meals = listOf(sampleMealDate(servedOn = "2026-04-22"))
            )
        )
        assertTrue(
            shouldHideAfternoonMealsForCanteenOnDate(
                canteen = Canteen(id = "3", name = "Mensa am Turm"),
                meals = listOf(sampleMealDate(servedOn = "2026-04-22"))
            )
        )
    }

    @Test
    fun shouldHideAfternoonMealsForCanteenOnDate_hidesWhenTheDayEndsAtTheLunchCutoff() {
        // Friday 2026-12-18: Zentralmensa closes at 14:30, but all-day dishes are
        // on the plan. They must not form an afternoon section "14:30 – 14:30".
        val zentralmensa = Canteen(id = "1", name = "Zentralmensa")
        val friday = listOf(sampleMealDate(servedOn = "2026-12-18"))
        assertTrue(shouldHideAfternoonMealsForCanteenOnDate(zentralmensa, friday, close = LocalTime(14, 30)))
        assertTrue(shouldHideAfternoonMealsForCanteenOnDate(zentralmensa, friday, close = LocalTime(14, 0)))
        // A weekday in the lecture-free weeks that ends at 14:30 as well.
        assertTrue(
            shouldHideAfternoonMealsForCanteenOnDate(
                zentralmensa, listOf(sampleMealDate(servedOn = "2026-04-20")), close = LocalTime(14, 30),
            )
        )
    }

    @Test
    fun shouldHideAfternoonMealsForCanteenOnDate_showsWhenOpenPastTheLunchCutoff() {
        val zentralmensa = Canteen(id = "1", name = "Zentralmensa")
        assertFalse(
            shouldHideAfternoonMealsForCanteenOnDate(
                zentralmensa, listOf(sampleMealDate(servedOn = "2026-12-17")), close = LocalTime(18, 0),
            )
        )
        // The closing time wins over the weekday guess, e.g. a Saturday with long hours.
        assertFalse(
            shouldHideAfternoonMealsForCanteenOnDate(
                zentralmensa, listOf(sampleMealDate(servedOn = "2026-04-18")), close = LocalTime(16, 0),
            )
        )
    }

    @Test
    fun shouldHideAfternoonMealsForCanteenOnDate_otherCanteensStayLunchOnlyEvenWhenOpenLate() {
        // Bistro HAWK runs until 14:45 as one long lunch slot.
        assertTrue(
            shouldHideAfternoonMealsForCanteenOnDate(
                Canteen(id = "4", name = "Bistro HAWK"),
                listOf(sampleMealDate(servedOn = "2026-04-22")),
                close = LocalTime(14, 45),
            )
        )
    }

    @Test
    fun periodHours_splitTheDayAtTheLunchCutoff() {
        val open = LocalTime(11, 30)
        assertEquals(open to LocalTime(14, 30), periodHours(MealPeriod.Lunch, open, LocalTime(18, 0), hasAfternoon = true))
        assertEquals(LocalTime(14, 30) to LocalTime(18, 0), periodHours(MealPeriod.Afternoon, open, LocalTime(18, 0), hasAfternoon = true))
        // Without an afternoon service the whole day is lunch.
        assertEquals(LocalTime(7, 45) to LocalTime(14, 45), periodHours(MealPeriod.Lunch, LocalTime(7, 45), LocalTime(14, 45), hasAfternoon = false))
        // A day that ends before the cutoff.
        assertEquals(open to LocalTime(14, 0), periodHours(MealPeriod.Lunch, open, LocalTime(14, 0), hasAfternoon = true))
    }

    @Test
    fun periodHours_neverGiveAnEmptyRange() {
        // The Friday that showed "Nachmittag · 14:30 – 14:30".
        assertEquals(null, periodHours(MealPeriod.Afternoon, LocalTime(11, 30), LocalTime(14, 30), hasAfternoon = true))
        assertEquals(null, periodHours(MealPeriod.Afternoon, LocalTime(11, 30), LocalTime(14, 0), hasAfternoon = true))
        // Opening only after the cutoff: the afternoon starts when the doors do.
        assertEquals(LocalTime(15, 0) to LocalTime(18, 0), periodHours(MealPeriod.Afternoon, LocalTime(15, 0), LocalTime(18, 0), hasAfternoon = true))
    }

    @Test
    fun defaultPeriod_isTheAfternoonOnceTodaysLunchIsOver() {
        assertEquals(MealPeriod.Lunch, defaultPeriod(isToday = true, now = LocalTime(12, 40)))
        assertEquals(MealPeriod.Lunch, defaultPeriod(isToday = true, now = LocalTime(14, 29)))
        assertEquals(MealPeriod.Afternoon, defaultPeriod(isToday = true, now = LocalTime(14, 30)))
        assertEquals(MealPeriod.Afternoon, defaultPeriod(isToday = true, now = LocalTime(17, 0)))
        // Another day always opens on lunch, whatever the time.
        assertEquals(MealPeriod.Lunch, defaultPeriod(isToday = false, now = LocalTime(17, 0)))
    }

    @Test
    fun feedDays_leaveOutDaysWithoutAPlan() {
        val today = LocalDate(2026, 12, 16) // Wednesday
        val plan = listOf("2026-12-11", "2026-12-14", "2026-12-15", "2026-12-16", "2026-12-17", "2026-12-18", "2026-12-21")
            .map(LocalDate::parse).toSet()
        // No Saturday, no Sunday; the days before the first one stay out too.
        assertEquals(
            listOf("2026-12-14", "2026-12-15", "2026-12-16", "2026-12-17", "2026-12-18", "2026-12-21"),
            feedDays(today, plan, first = LocalDate(2026, 12, 12)).map { it.toString() },
        )
    }

    @Test
    fun feedDays_keepTodayEvenWithoutAPlan() {
        val sunday = LocalDate(2026, 12, 20)
        val plan = setOf(LocalDate(2026, 12, 18), LocalDate(2026, 12, 21))
        assertEquals(
            listOf("2026-12-18", "2026-12-20", "2026-12-21"),
            feedDays(sunday, plan, first = LocalDate(2026, 12, 6)).map { it.toString() },
        )
    }

    @Test
    fun feedDays_standInUntilThePlanIsThere() {
        val today = LocalDate(2026, 12, 30)
        assertEquals(
            listOf("2026-12-30", "2026-12-31", "2027-01-01", "2027-01-02", "2027-01-03", "2027-01-04"),
            feedDays(today, emptySet(), first = LocalDate(2026, 12, 16)).map { it.toString() },
        )
    }

    @Test
    fun indexAtOrAfter_keepsTheDayOrMovesOnToTheNext() {
        val days = listOf("2026-12-17", "2026-12-18", "2026-12-21").map(LocalDate::parse)
        assertEquals(1, indexAtOrAfter(days, LocalDate(2026, 12, 18)))
        // Saturday isn't in the list: Monday is next.
        assertEquals(2, indexAtOrAfter(days, LocalDate(2026, 12, 19)))
        assertEquals(0, indexAtOrAfter(days, LocalDate(2026, 12, 1)))
        // Nothing after it: the last day.
        assertEquals(2, indexAtOrAfter(days, LocalDate(2026, 12, 24)))
        assertEquals(0, indexAtOrAfter(emptyList(), LocalDate(2026, 12, 24)))
    }

    @Test
    fun theStripNamesTheMonthAfterAClosedStretch() {
        // Christmas break: the Saturday before, then a Monday in January.
        assertTrue(monthNeedsSaying(LocalDate(2026, 12, 19), LocalDate(2027, 1, 11)))
        // An ordinary weekend over the turn of the month reads fine as it is.
        assertFalse(monthNeedsSaying(LocalDate(2026, 10, 30), LocalDate(2026, 11, 2)))
        // A closed week inside one month: the numbers still go up.
        assertFalse(monthNeedsSaying(LocalDate(2026, 12, 4), LocalDate(2026, 12, 14)))
        // The same month a year on is another month.
        assertTrue(monthNeedsSaying(LocalDate(2026, 12, 19), LocalDate(2027, 12, 1)))
        assertFalse(monthNeedsSaying(null, LocalDate(2027, 1, 11)))
    }

    // ─── 2026-05-05 API migration: per-dish prices, locale-aware text ───

    @Test
    fun forMealDate_prefersPerDishPricesOverFallback() {
        val md = MealDate(
            id = "x",
            mealId = "m",
            canteenId = "c",
            servedOn = "2026-05-05",
            category = "Menü",
            priceStudents = "3,95",
            priceEmployees = "5,70",
            priceGuests = "6,90",
        )
        val fallbackInfo = CanteenInfo(
            slug = "test", name = "Test", address = "",
            lat = 0.0, lng = 0.0, walkMinFromCenter = 0, distance = "",
            hours = emptyList(),
            fallbackPrices = listOf(FallbackPrice("Menü", "1,00", "2,00", "3,00")),
        )
        val resolved = PriceResolver.forMealDate(md, fallbackInfo)
        assertEquals("3,95", resolved?.students)
        assertEquals("5,70", resolved?.employees)
        assertEquals("6,90", resolved?.guests)
    }

    @Test
    fun forMealDate_fallsBackWhenPerDishPricesAreNull() {
        val md = MealDate(
            id = "x",
            mealId = "m",
            canteenId = "c",
            servedOn = "2026-05-05",
            category = "Menü",
        )
        val fallbackInfo = CanteenInfo(
            slug = "test", name = "Test", address = "",
            lat = 0.0, lng = 0.0, walkMinFromCenter = 0, distance = "",
            hours = emptyList(),
            fallbackPrices = listOf(FallbackPrice("Menü", "1,00", "2,00", "3,00")),
        )
        val resolved = PriceResolver.forMealDate(md, fallbackInfo)
        assertEquals("1,00", resolved?.students)
    }

    @Test
    fun forMealDate_stripsEuroSuffixFromLegacyData() {
        // Old rows scraped before the API migration have "Euro" baked into
        // the price text; sanitisation must remove it so the UI doesn't
        // double-stamp the unit.
        val md = MealDate(
            id = "x",
            mealId = "m",
            canteenId = "c",
            servedOn = "2026-05-05",
            category = "Menü",
            priceStudents = "3,95 Euro",
            priceEmployees = "---",
        )
        val resolved = PriceResolver.forMealDate(md, info = null)
        assertEquals("3,95", resolved?.students)
        assertEquals("", resolved?.employees)
    }

    @Test
    fun titleFor_returnsEnglishWhenAvailable() {
        val meal = Meal(
            id = "1",
            title = "Vegane Rote-Bete-Puffer",
            fullText = "Vegane Rote-Bete-Puffer",
            cleanTitle = "Vegane Rote-Bete-Puffer",
            titleEn = "Vegan beetroot patty",
        )
        assertEquals("Vegan beetroot patty", meal.titleFor(Locale.En))
        assertEquals("Vegane Rote-Bete-Puffer", meal.titleFor(Locale.De))
    }

    @Test
    fun titleFor_fallsBackToGermanWhenEnglishIsMissing() {
        val meal = Meal(
            id = "1",
            title = "Schnitzel",
            fullText = "Schnitzel",
            cleanTitle = "Schnitzel",
            titleEn = null,
        )
        assertEquals("Schnitzel", meal.titleFor(Locale.En))
    }

    @Test
    fun sidesFor_returnsEnglishWhenAvailableElseGerman() {
        val meal = Meal(
            id = "1",
            title = "Pasta",
            fullText = "Pasta",
            sides = listOf("Tomatensauce", "Salat"),
            sidesEn = listOf("tomato sauce", "salad"),
        )
        assertEquals(listOf("tomato sauce", "salad"), meal.sidesFor(Locale.En))
        assertEquals(listOf("Tomatensauce", "Salat"), meal.sidesFor(Locale.De))
        // English-empty rows fall back to German.
        val germanOnly = meal.copy(sidesEn = null)
        assertEquals(listOf("Tomatensauce", "Salat"), germanOnly.sidesFor(Locale.En))
    }

    @Test
    fun pastabuffetMealMatchesVegetarianFilterEvenWithMeatIcon() {
        val mealDate = createMealDate(
            title = "Pastabuffet",
            fullText = "mit Tomatensauce oder Bolognese",
            icons = listOf("fleisch")
        )

        assertTrue(mealMatchesDietaryFilters(mealDate, setOf("vegetarisch")))
    }

    @Test
    fun teppanYakiSubtitleMatchesVegetarianFilterEvenWithMeatIcon() {
        val mealDate = createMealDate(
            title = "Nudelteller",
            fullText = "Teppan Yaki mit zwei Saucen",
            icons = listOf("fleisch")
        )

        assertTrue(mealMatchesDietaryFilters(mealDate, setOf("vegetarisch")))
    }

    @Test
    fun regularMeatMealDoesNotMatchVegetarianFilter() {
        val mealDate = createMealDate(
            title = "Schnitzel",
            fullText = "mit Pommes",
            icons = listOf("fleisch")
        )

        assertFalse(mealMatchesDietaryFilters(mealDate, setOf("vegetarisch")))
    }

    private fun createMealDate(title: String, fullText: String, icons: List<String>): MealDate = MealDate(
        id = "meal-date-id",
        mealId = "meal-id",
        canteenId = "canteen-id",
        servedOn = "2026-04-20",
        category = "Hauptgericht",
        meals = Meal(
            id = "meal-id",
            title = title,
            fullText = fullText,
            icons = icons
        )
    )

    private fun sampleMealDate(servedOn: String): MealDate = MealDate(
        id = "meal-date-1",
        mealId = "meal-1",
        canteenId = "canteen-1",
        servedOn = servedOn,
        category = "Hauptgericht"
    )
}
