package app.vbplayer

import org.junit.Assert.assertEquals
import org.junit.Test

class WatchNextTest {
    private fun placed(row: Long, id: String, minute: Long) = Placed(row, Tile(id, minute))

    @Test fun `prepise se jen to, co se zmenilo`() = assertEquals(
        Changes(drop = listOf(2, 3), add = listOf("b", "d")),
        changes(listOf(Tile("a", 5), Tile("b", 9), Tile("d", 1)), listOf(placed(1, "a", 5), placed(2, "b", 8), placed(3, "c", 1))),
    )

    @Test fun `odebranou kartu vrati az dalsi sledovani`() {
        val removed = listOf(placed(1, "a", 5))
        assertEquals(Changes(emptyList(), emptyList()), changes(listOf(Tile("a", 5)), removed))
        assertEquals(Changes(listOf(1), listOf("a")), changes(listOf(Tile("a", 6)), removed))
    }
}
