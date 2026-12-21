package com.lkaesberg.mensaapp

import com.lkaesberg.mensaapp.data.PhotoLevel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PhotoLevelTest {
    @Test
    fun levelsGoByTotalPhotos() {
        assertEquals(PhotoLevel.None, PhotoLevel.of(null))
        assertEquals(PhotoLevel.None, PhotoLevel.of(0))
        assertEquals(PhotoLevel.None, PhotoLevel.of(14))
        assertEquals(PhotoLevel.Bronze, PhotoLevel.of(15))
        assertEquals(PhotoLevel.Bronze, PhotoLevel.of(49))
        assertEquals(PhotoLevel.Silver, PhotoLevel.of(50))
        assertEquals(PhotoLevel.Gold, PhotoLevel.of(150))
        assertEquals(PhotoLevel.Gold, PhotoLevel.of(10_000))
    }

    @Test
    fun nextLevelEndsAtGold() {
        assertEquals(PhotoLevel.Bronze, PhotoLevel.None.next)
        assertEquals(PhotoLevel.Gold, PhotoLevel.Silver.next)
        assertNull(PhotoLevel.Gold.next)
    }
}
