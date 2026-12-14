package app.kilya.ui.home

import app.kilya.domain.fuzzy.BodyRegion
import app.kilya.domain.fuzzy.RegionSide
import app.kilya.domain.fuzzy.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Vücut haritası (Ek C #40): PC'deki `regions.py` ile aynı yerleşim. */
class BodyMapGeometryTest {

    private val g = BodyMapGeometry

    @Test
    fun everyRegionSideDrawnOnce() {
        assertEquals(RegionSide.ALL.toSet(), g.REGIONS.map { it.region }.toSet())
        assertEquals(8, g.REGIONS.size)
    }

    @Test
    fun abdomenInFrontBackRegionsBehind() {
        g.REGIONS.forEach { s ->
            val front = s.region.region == BodyRegion.FRONT_ABDOMEN || s.region.region == BodyRegion.SIDE_ABDOMEN
            assertEquals(s.region.id, if (front) BodyView.FRONT else BodyView.BACK, s.view)
        }
    }

    /** Önden kişinin sağı ekranın solunda; arkadan sağında. */
    @Test
    fun personsRightIsOnCorrectSideOfEachView() {
        g.REGIONS.forEach { s ->
            val xs = s.points.filterIndexed { i, _ -> i % 2 == 0 }
            val onCanvasLeft = xs.average() < g.WIDTH / 2
            val expectedLeft = (s.view == BodyView.FRONT) == (s.region.side == Side.RIGHT)
            assertEquals(s.region.id, expectedLeft, onCanvasLeft)
        }
    }

    @Test
    fun mirrorKeepsYAndFlipsX() {
        assertEquals(listOf(210f, 5f, 110f, 7f), g.mirror(listOf(10f, 5f, 110f, 7f)))
    }

    @Test
    fun fillGetsDarkerWithLoad() {
        val low = regionFill(0.1)
        val high = regionFill(0.9)
        assertTrue(low != high)
        assertEquals(regionFill(null), regionFill(null))
    }
}
