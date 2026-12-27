package com.lkaesberg.mensaapp

import com.lkaesberg.mensaapp.data.Locale
import com.lkaesberg.mensaapp.i18n.StringsDe
import com.lkaesberg.mensaapp.i18n.StringsEn
import com.lkaesberg.mensaapp.ui.DietColors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LegalTextTest {
    @Test
    fun allergenNoticeSaysWhatTheDataDoesNotPromise() {
        // The points a guest with an allergy must not miss, in both languages.
        val de = StringsDe.legal.allergenNotice
        listOf("Studierendenwerk", "ohne Gewähr", "kurzfristig", "Ausgabe", "Personal", "nicht, dass", "Spuren")
            .forEach { assertTrue(it in de, "German notice lacks \"$it\"") }
        val en = StringsEn.legal.allergenNotice
        listOf("Studierendenwerk", "without guarantee", "short notice", "counter", "staff", "does not mean", "Traces")
            .forEach { assertTrue(it in en, "English notice lacks \"$it\"") }
    }

    @Test
    fun halalAndLactoseFreeHaveNames() {
        // The menu sync passes these on as "halal" and "lakto".
        assertEquals("Halal", DietColors.longLabel("halal"))
        assertEquals("Laktosefrei", DietColors.longLabel("lakto"))
        assertEquals("Lactose-free", DietColors.longLabel("lakto", StringsEn))
    }

    @Test
    fun photoRulesNameRightsAgeAndAContact() {
        for (strings in listOf(StringsDe, StringsEn)) {
            assertEquals(5, strings.photoTerms.size)
            val rules = strings.photoTerms.joinToString(" ") { it.second }
            assertTrue("16" in rules)
            assertTrue(CONTACT_EMAIL in rules)
        }
        assertTrue("nicht ausschließliche Recht" in StringsDe.photoTerms.last().second)
        assertTrue("non-exclusive right" in StringsEn.photoTerms.last().second)
    }

    @Test
    fun privacyPolicyOpensInTheAppsLanguage() {
        assertEquals("https://mensa.larskaesberg.de/impressum.html#datenschutz", privacyPolicyUrl(Locale.De))
        assertEquals("https://mensa.larskaesberg.de/impressum.html#privacy", privacyPolicyUrl(Locale.En))
        assertEquals("https://mensa.larskaesberg.de/impressum.html#photos-ratings", privacyPolicyUrl(Locale.En, "photos-ratings"))
    }
}
