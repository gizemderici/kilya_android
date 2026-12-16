package app.kilya.ui.home

import app.kilya.domain.fuzzy.BodyRegion
import app.kilya.domain.fuzzy.RegionSide
import app.kilya.domain.fuzzy.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Karakterli kas yükü haritası: 8 bölgenin hepsi bir kez, boya katılımla koyulaşır. */
class CharacterLoadMapTest {

    @Test
    fun everyRegionShownExactlyOnce() {
        val all = BodyRegion.entries.flatMap { r -> Side.entries.map { RegionSide(r, it).id } }
        assertEquals(all.sorted(), LOAD_MAP_REGION_IDS.sorted())
    }

    @Test
    fun tintDarkensWithLoadAndNoDataIsFaint() {
        assertTrue(regionTint(0.9).alpha > regionTint(0.1).alpha)
        assertNotEquals(regionTint(0.1).copy(alpha = 1f), regionTint(0.9).copy(alpha = 1f)) // düzey rengi değişir
        assertTrue(regionTint(null).alpha < regionTint(0.0).alpha)
    }
}
