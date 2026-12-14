package app.kilya.domain.home

import app.kilya.domain.fuzzy.BodyRegion
import app.kilya.domain.fuzzy.Side
import app.kilya.domain.model.PostureMinute
import app.kilya.domain.model.TodayStats
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** İş 9.1–9.2: grup yükleri ve gönderilmemiş dakikalarla geçici değer. */
class HomeModelsTest {

    @Test
    fun groupLoadIsMaxOfSidesSortedWithHeavierSide() {
        val groups = GroupLoad.from(
            // Eski 22 bölgeli kimlik (es_lumb_R) ve bilinmeyenler yok sayılır
            mapOf("orta_bel_sag" to 0.72, "orta_bel_sol" to 0.41, "yan_bel_sag" to 0.5, "yan_bel_sol" to 0.45, "karin_on_sol" to 0.1, "es_lumb_R" to 0.9, "neck" to 0.9),
        )
        assertEquals(listOf(BodyRegion.MID_BACK, BodyRegion.SIDE_BACK, BodyRegion.FRONT_ABDOMEN), groups.map { it.group })
        assertEquals(0.72, groups[0].load, 0.0)
        assertEquals(LoadLevel.HIGH, groups[0].level)
        assertEquals(Side.RIGHT, groups[0].heavierSide)
        assertNull("fark küçük", groups[1].heavierSide)
        assertEquals(LoadLevel.MEDIUM, groups[1].level)
        assertNull("yalnızca sol var ama fark 0,1 < 0,2", groups[2].heavierSide)
        assertEquals(Side.LEFT, GroupLoad.from(mapOf("karin_yan_sol" to 0.5)).single().heavierSide)
    }

    @Test
    fun levelsMatchRecommendationThresholds() {
        assertEquals(LoadLevel.LOW, LoadLevel.of(0.39))
        assertEquals(LoadLevel.MEDIUM, LoadLevel.of(0.4))
        assertEquals(LoadLevel.MEDIUM, LoadLevel.of(0.59))
        assertEquals(LoadLevel.HIGH, LoadLevel.of(0.6))
    }

    private val t = Instant.parse("2026-10-29T09:00:00Z")
    private fun minute(i: Long, good: Int, bad: Int, score: Int) = PostureMinute(t.plusSeconds(60 * i), good, bad, 0.0, 0.0, score)

    @Test
    fun provisionalAddsLocalMinutesToServerDay() {
        val server = TodayStats(LocalDate.of(2026, 10, 29), score = 80, wearMinutes = 60, goodRatio = 0.8, vibrationCount = 0, goalProgress = null, regionLoads = emptyMap())
        val pending = (0L until 20L).map { minute(it, good = 0, bad = 60, score = 0) }

        val p = ProvisionalToday.combine(server, pending)!!
        assertEquals(60, p.score) // (80×60 + 0×20) / 80
        assertEquals(80, p.wearMinutes)
        assertEquals(0.6, p.goodRatio!!, 1e-9) // (2880 sn iyi) / 4800 sn
        assertEquals(20, p.unsyncedMinutes)
    }

    @Test
    fun provisionalWithoutServerDataUsesLocalOnly() {
        val p = ProvisionalToday.combine(null, listOf(minute(0, 30, 30, 50), minute(1, 60, 0, 100)))!!
        assertEquals(75, p.score)
        assertEquals(2, p.wearMinutes)
        assertNull(ProvisionalToday.combine(null, emptyList()))
    }
}
