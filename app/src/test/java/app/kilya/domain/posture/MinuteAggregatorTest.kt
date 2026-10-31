package app.kilya.domain.posture

import app.kilya.domain.model.MinuteStartRules
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** İş 7.3 ve 7.4: dakika sınırı, kısmi dakika, ±180 roll, yuvarlama, skor. */
class MinuteAggregatorTest {

    private val t0: Instant = Instant.parse("2026-10-27T09:15:00Z")

    private fun good(seconds: Double, pitch: Double = 5.0, roll: Double = 0.0) =
        ClassifiedSample(PostureState.GOOD, seconds, Angles(pitch, roll))

    private fun bad(seconds: Double, pitch: Double = 30.0, roll: Double = 0.0) =
        ClassifiedSample(PostureState.BAD, seconds, Angles(pitch, roll))

    /** Bir dakikayı 0,4 sn'lik örneklerle doldurur (150 örnek = 60 sn). */
    private fun MinuteAggregator.fillMinute(start: Instant, goodCount: Int, badCount: Int) {
        var i = 0
        repeat(goodCount) { assertNull(add(good(0.4), start.plusMillis(400L * i++))) }
        repeat(badCount) { assertNull(add(bad(0.4), start.plusMillis(400L * i++))) }
    }

    @Test
    fun minuteBoundaryEmitsFinishedMinute() {
        val agg = MinuteAggregator()
        agg.fillMinute(t0, goodCount = 105, badCount = 45)

        val row = agg.add(good(0.4), t0.plusSeconds(60))!!
        assertEquals(t0, row.minuteStart)
        assertEquals(42, row.goodSeconds)
        assertEquals(18, row.badSeconds)
        assertEquals(70, row.score)
        assertEquals(12.5, row.avgPitch, 1e-9) // (105×5 + 45×30) / 150

        assertNull("0,4 sn yuvarlanınca 0: satır yazılmaz", agg.flush())
    }

    @Test
    fun partialMinuteFlushesWithRealSeconds() {
        val agg = MinuteAggregator()
        agg.fillMinute(t0.plusSeconds(60), goodCount = 25, badCount = 0) // 10 sn
        val row = agg.flush()!!
        assertEquals(10, row.goodSeconds)
        assertEquals(0, row.badSeconds)
        assertEquals(100, row.score)
        assertNull("ikinci flush boş", agg.flush())
    }

    @Test
    fun minuteWithoutCountedSamplesWritesNothing() {
        val agg = MinuteAggregator()
        agg.add(ClassifiedSample(PostureState.IGNORED, 0.4, Angles(40.0, 0.0), IgnoreReason.MOVING), t0)
        agg.add(good(0.0), t0.plusSeconds(1)) // bağlantı sonrası ilk örnek, süresiz
        assertNull(agg.add(good(0.4), t0.plusSeconds(61)))
    }

    @Test
    fun rollAverageIsCircularAround180() {
        val agg = MinuteAggregator()
        agg.add(good(1.0, roll = 179.0), t0)
        agg.add(good(1.0, roll = -179.0), t0.plusSeconds(1))
        val row = agg.flush()!!
        assertEquals(180.0, kotlin.math.abs(row.avgRoll), 1e-9) // düz ortalama 0 verirdi
    }

    @Test
    fun valuesAreRoundedToTwoDecimals() {
        val agg = MinuteAggregator()
        agg.add(good(1.0, pitch = 10.123, roll = 3.0), t0)
        agg.add(good(2.0, pitch = 10.0, roll = 3.0), t0.plusSeconds(1))
        val row = agg.flush()!!
        assertEquals(10.04, row.avgPitch, 0.0) // 10,041
        assertEquals("10.04", row.avgPitch.toString())
        assertEquals(3.0, row.avgRoll, 0.0)
    }

    @Test
    fun secondsNeverExceedSixty() {
        val agg = MinuteAggregator()
        // Sınıra denk gelen örnekler yüzünden toplam 60,8 sn
        repeat(76) { agg.add(good(0.8), t0.plusMillis(780L * it)) }
        agg.add(bad(0.0), t0)
        val row = agg.flush()!!
        assertTrue(row.goodSeconds + row.badSeconds <= 60)
        assertEquals(60, row.goodSeconds)
    }

    @Test
    fun roundingKeepsRatioAndServerRules() {
        assertEquals(30 to 30, MinuteAggregator.roundSeconds(30.4, 30.4))
        assertEquals(36 to 24, MinuteAggregator.roundSeconds(37.0, 24.6)) // 61,6 → 60
        assertEquals(0 to 0, MinuteAggregator.roundSeconds(0.2, 0.2))
        assertEquals(1 to 0, MinuteAggregator.roundSeconds(0.6, 0.0))
    }

    @Test
    fun rowsPassServerValidation() {
        val agg = MinuteAggregator()
        val rows = (0 until 5).mapNotNull { m ->
            val start = t0.plusSeconds(60L * m)
            (0 until 150).mapNotNull { i ->
                val angles = Angles(pitch = -100.0 + i * 1.3, roll = -200.0 + i * 2.7)
                agg.add(ClassifiedSample(if (i % 3 == 0) PostureState.BAD else PostureState.GOOD, 0.41, angles), start.plusMillis(400L * i))
            }.singleOrNull()
        } + listOfNotNull(agg.flush())
        assertEquals(5, rows.size)
        rows.forEach { r ->
            assertEquals(MinuteStartRules.Verdict.OK, MinuteStartRules.check(r.minuteStart, t0.plusSeconds(600)))
            assertTrue(r.goodSeconds in 0..60 && r.badSeconds in 0..60 && r.goodSeconds + r.badSeconds <= 60)
            assertTrue(r.avgPitch in -90.0..90.0 && r.avgRoll in -180.0..180.0)
            assertEquals(r.avgPitch, MinuteAggregator.round2(r.avgPitch), 0.0)
            assertEquals(r.avgRoll, MinuteAggregator.round2(r.avgRoll), 0.0)
            assertTrue(r.score in 0..100)
        }
    }

    @Test
    fun alertsAreCountedPerMinute() {
        val agg = MinuteAggregator()
        agg.add(bad(1.0), t0)
        agg.recordAlert()
        agg.recordAlert()
        val row = agg.add(bad(1.0), t0.plusSeconds(60))!!
        assertEquals(2, row.vibrationCount)
        assertNull("uyarısız dakikada boş", agg.flush()!!.vibrationCount)
    }

    @Test
    fun scoreIsDeterministic() {
        val s = ScoreCalculator.GOOD_RATIO
        assertEquals(70, s.score(42, 18))
        assertEquals(67, s.score(2, 1))
        assertEquals(s.score(13, 7), s.score(13, 7))
        assertEquals(0, s.score(0, 60))
        assertNull(s.score(0, 0))
    }
}
