package app.kilya.domain.stats

import app.kilya.domain.model.DailyStat
import app.kilya.domain.model.WeeklyStat
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** İş 10.1: aralık, boş günler, ağırlıklı ortalama. */
class StatsModelsTest {

    private val today = LocalDate.of(2026, 10, 31)
    private fun day(offset: Long, score: Int?, wear: Int, ratio: Double? = null, vib: Int = 0) =
        DailyStat(today.minusDays(offset), score, wear, ratio, vib)

    @Test
    fun rangeIncludesToday() {
        val r = StatsRange.WEEK.dates(today)
        assertEquals(LocalDate.of(2026, 10, 25), r.start)
        assertEquals(today, r.endInclusive)
        assertEquals(LocalDate.of(2026, 8, 3), StatsRange.QUARTER.dates(today).start)
    }

    @Test
    fun missingDaysBecomeGaps() {
        val points = dayPoints(StatsRange.WEEK.dates(today), listOf(day(0, 80, 100, 0.5), day(3, null, 0)))
        assertEquals(7, points.size)
        assertEquals(today, points.last().date)
        assertEquals(80, points.last().score)
        assertEquals(50, points.last().goodMinutes)
        assertNull(points[3].score) // sunucu null döndü
        assertNull(points[0].goodMinutes) // sunucu hiç dönmedi
    }

    @Test
    fun summaryWeightsByWearAndComparesWithPreviousPeriod() {
        val s = StatsSummary.of(
            listOf(day(0, 90, 300, vib = 2), day(1, 60, 100, vib = 1), day(2, null, 0)),
            previous = listOf(day(7, 70, 200)),
        )
        assertEquals(83, s.avgScore) // (90×300 + 60×100) / 400 = 82,5
        assertEquals(400, s.totalWearMinutes)
        assertEquals(3, s.totalVibrations)
        assertEquals(2, s.daysWithData)
        assertEquals(13, s.scoreChange)
        assertNull(StatsSummary.of(emptyList()).avgScore)
        assertNull(StatsSummary.of(listOf(day(0, 50, 10))).scoreChange)
    }

    @Test
    fun weeklyAverageSkipsEmptyWeeks() {
        val w = listOf(WeeklyStat(today, 80, 100, 0, 3), WeeklyStat(today.minusWeeks(1), null, 0, 0, 0), WeeklyStat(today.minusWeeks(2), 61, 50, 0, 1))
        assertEquals(71, weeklyAverage(w))
        assertNull(weeklyAverage(emptyList()))
    }
}
