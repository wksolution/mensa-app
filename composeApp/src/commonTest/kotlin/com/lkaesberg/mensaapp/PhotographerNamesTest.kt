package com.lkaesberg.mensaapp

import com.lkaesberg.mensaapp.data.Locale
import com.lkaesberg.mensaapp.data.PhotographerNames
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PhotographerNamesTest {
    @Test
    fun listsLineUp() {
        assertTrue(PhotographerNames.listsLineUp())
        assertEquals(1024, PhotographerNames.count)
    }

    @Test
    fun sameNumberSameName() {
        assertEquals("Hungriger Knödel", PhotographerNames.name(0, Locale.De))
        assertEquals("Hungry Dumpling", PhotographerNames.name(0, Locale.En))
        // Next adjective, same noun; then the next noun.
        assertEquals("Flinker Knödel", PhotographerNames.name(1, Locale.De))
        assertEquals("Hungriger Pfannkuchen", PhotographerNames.name(32, Locale.De))
        assertEquals(PhotographerNames.name(123_456_789, Locale.De), PhotographerNames.name(123_456_789, Locale.De))
    }

    @Test
    fun anyNumberGivesAName() {
        listOf(Int.MAX_VALUE, Int.MIN_VALUE, -1, 1023, 1024).forEach { seed ->
            assertTrue(PhotographerNames.name(seed, Locale.De).contains(' '))
            assertTrue(PhotographerNames.name(seed, Locale.En).contains(' '))
        }
    }

    @Test
    fun avatarMatchesTheNameAndStaysInRange() {
        // Seed 0 is "Hungriger Knödel": a dumpling.
        assertEquals("🥟", PhotographerNames.emoji(0))
        // 32 adjectives later the noun moves on: "Hungriger Pfannkuchen".
        assertEquals("🥞", PhotographerNames.emoji(32))
        for (seed in listOf(0, 1, 1023, 1024, 5000, Int.MAX_VALUE, -1, Int.MIN_VALUE)) {
            assertTrue(PhotographerNames.avatarColor(seed) in 0 until PhotographerNames.AVATAR_COLORS)
        }
        // The colour comes from other bits than the name: the same owl in another colour.
        assertEquals(PhotographerNames.emoji(6 * 32), PhotographerNames.emoji(6 * 32 + 1024))
        assertTrue(PhotographerNames.avatarColor(6 * 32) != PhotographerNames.avatarColor(6 * 32 + 1024))
    }
}
