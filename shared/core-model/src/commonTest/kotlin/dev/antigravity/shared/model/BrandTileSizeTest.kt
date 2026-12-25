package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertTrue

class BrandTileSizeTest {
    /** The mark fills three quarters of its tile and is made to be read from 16 up. */
    @Test
    fun theMarkCanBeReadOnEveryTile() {
        val tiles = listOf(UeSpec.Tile.HOME, UeSpec.Tile.HOME_SMALL, UeSpec.Tile.SIDEBAR, UeSpec.Tile.WELCOME, UeSpec.Tile.ABOUT)
        assertTrue(tiles.all { it * 3 / 4 >= 16 }, "$tiles")
    }

    @Test
    fun homeMakesRoomForItsLists() {
        assertTrue(UeSpec.Tile.HOME_SMALL < UeSpec.Tile.HOME)
    }
}
